package com.trio.customerreview.ml

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import com.trio.customerreview.core.AppLogger
import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.FailureReason
import com.trio.customerreview.domain.ReviewClassifier
import com.trio.customerreview.domain.SentimentLabel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.exp

/**
 * Adapter tunggal untuk akses ONNX Runtime.
 *
 * Semua pemakaian SDK model terkonsentrasi di kelas ini
 * (tidak ada `ai.onnxruntime` di luar paket `ml/`).
 *
 * - Akses engine diserialisasi dengan [Mutex].
 * - Panjang input diambil dari metadata tensor model,
 *   bukan angka hardcode di UI.
 * - Session dibuat lazily supaya kegagalan model tidak membuat
 *   aplikasi crash saat dependency graph dibuat.
 * - [close] menutup session dan environment.
 */
@Singleton
class OnnxReviewClassifier
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val tokenizer: TextTokenizer,
) : ReviewClassifier,
    Closeable {
    private val modelFileName = "model.onnx"
    private val modelManifestName = "model_manifest.json"

    // Lazy inisialisasi ONNX Runtime untuk menghindari memuat native library
    // di JVM unit test (Robolectric) atau saat aplikasi belum butuh inferensi.
    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    private val sessionOptions: OrtSession.SessionOptions by lazy {
        OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setInterOpNumThreads(1)
        }
    }

    /**
     * Session ONNX. Dibuat saat inferensi pertama agar kegagalan
     * model dilaporkan sebagai [FailureReason.MODEL_UNAVAILABLE],
     * bukan exception saat startup aplikasi.
     */
    private var session: OrtSession? = null

    /**
     * Panjang sekuens dari metadata model. Nilai default hanya fallback;
     * metadata model adalah sumber kebenaran.
     */
    private var sequenceLength: Int = DEFAULT_SEQUENCE_LENGTH

    /**
     * Menjalankan akses session secara serial.
     */
    private val sessionMutex = Mutex()

    /**
     * Baca panjang sekuens dari metadata model.
     *
     * Fallback ke metadata tensor input session bila manifest tidak
     * menyediakan nilai.
     */
    private fun resolveSequenceLength(activeSession: OrtSession): Int {
        val fromManifest = readSequenceLengthFromManifest()
        if (fromManifest != null) return fromManifest

        return try {
            // ONNX Runtime 1.30+ API: session.inputInfo returns Map<String, NodeInfo>
            val inputInfoMap = activeSession.inputInfo
            val nodeInfo = inputInfoMap[INPUT_IDS]
            val tensorInfo = nodeInfo?.info as? TensorInfo

            val shape = tensorInfo?.shape?.lastOrNull()?.toInt()

            shape ?: DEFAULT_SEQUENCE_LENGTH
        } catch (e: Exception) {
            AppLogger.error(TAG, "Gagal membaca shape tensor dari metadata model", e)
            DEFAULT_SEQUENCE_LENGTH
        }
    }

    private fun readSequenceLengthFromManifest(): Int? = try {
        val raw =
            context.assets
                .open(modelManifestName)
                .bufferedReader(Charsets.UTF_8)
                .use { reader -> reader.readText() }

        val json = org.json.JSONObject(raw)
        json.optInt("max_length", 0).takeIf { it > 0 }
    } catch (e: Exception) {
        AppLogger.error(TAG, "Manifest model tidak terbaca, pakai fallback", e)
        null
    }

    /**
     * Salin model dari assets ke internal storage hanya jika belum pernah disalin.
     */
    private fun copyModelToInternalStorage(): File {
        val targetFile = File(context.filesDir, modelFileName)

        if (targetFile.exists() && targetFile.length() > 0L) {
            return targetFile
        }

        if (targetFile.exists()) {
            targetFile.delete()
        }

        context.assets.open(modelFileName).use { inputStream ->
            targetFile.outputStream().use { outputStream ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                var bytesRead: Int

                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    outputStream.write(buffer, 0, bytesRead)
                }

                outputStream.flush()
            }
        }

        require(targetFile.exists() && targetFile.length() > 0L) {
            "Model ONNX gagal disalin ke internal storage"
        }

        return targetFile
    }

    override suspend fun classify(
        text: String,
        dispatcher: CoroutineDispatcher,
    ): ClassificationResult = withContext(dispatcher) {
        if (text.isBlank()) {
            return@withContext ClassificationResult.EmptyInput
        }

        val encoded =
            try {
                tokenizer.encode(text, sequenceLength)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.error(TAG, "Tokenizer tidak tersedia untuk inferensi", e)
                return@withContext ClassificationResult.Failure(
                    FailureReason.TOKENIZER_UNAVAILABLE,
                )
            }

        if (encoded.inputIds.isEmpty()) {
            return@withContext ClassificationResult.EmptyInput
        }

        try {
            runInference(encoded)
        } catch (e: CancellationException) {
            // CancellationException harus diteruskan, bukan ditelan.
            throw e
        } catch (e: Exception) {
            AppLogger.error(TAG, "Inference ONNX gagal", e)
            ClassificationResult.Failure(FailureReason.INFERENCE_ERROR)
        }
    }

    /**
     * Jalankan session ONNX. Dipanggil dari dalam [sessionMutex].
     */
    private suspend fun runInference(
        encoded: TextTokenizer.EncodedInput,
    ): ClassificationResult = sessionMutex.withLock {
        val activeSession = ensureSession()

        val inputIdsTensor =
            OnnxTensor.createTensor(
                environment,
                arrayOf(encoded.inputIds),
            )

        val attentionMaskTensor =
            OnnxTensor.createTensor(
                environment,
                arrayOf(encoded.attentionMask),
            )

        val tokenTypeIdsTensor =
            OnnxTensor.createTensor(
                environment,
                arrayOf(encoded.tokenTypeIds),
            )

        try {
            val inputs =
                mapOf(
                    INPUT_IDS to inputIdsTensor,
                    ATTENTION_MASK to attentionMaskTensor,
                    TOKEN_TYPE_IDS to tokenTypeIdsTensor,
                )

            activeSession.run(inputs).use { outputs ->
                val rawValue = outputs[0].value
                val logits =
                    (rawValue as? Array<*>)
                        ?.firstOrNull() as? FloatArray

                if (logits == null || logits.size < 2) {
                    return@withLock ClassificationResult.Failure(
                        FailureReason.INFERENCE_ERROR,
                    )
                }

                val negativeLogit = logits[0]
                val positiveLogit = logits[1]

                val maxLogit = maxOf(negativeLogit, positiveLogit)

                val negativeExp = exp((negativeLogit - maxLogit).toDouble())
                val positiveExp = exp((positiveLogit - maxLogit).toDouble())

                val total = negativeExp + positiveExp

                val negativeProbability = (negativeExp / total).toFloat()
                val positiveProbability = (positiveExp / total).toFloat()

                val label =
                    if (positiveProbability >= negativeProbability) {
                        SentimentLabel.POSITIVE
                    } else {
                        SentimentLabel.NEGATIVE
                    }

                ClassificationResult.Success(
                    label = label,
                    confidence = maxOf(positiveProbability, negativeProbability),
                )
            }
        } finally {
            inputIdsTensor.close()
            attentionMaskTensor.close()
            tokenTypeIdsTensor.close()
        }
    }

    /**
     * Buat session ONNX saat pertama dipakai.
     */
    private fun ensureSession(): OrtSession {
        val existing = session
        if (existing != null) return existing

        val modelFile = copyModelToInternalStorage()

        val created =
            environment.createSession(
                modelFile.absolutePath,
                sessionOptions,
            )

        sequenceLength = resolveSequenceLength(created)
        session = created
        return created
    }

    override fun close() {
        val activeSession = session
        session = null
        activeSession?.close()
        // sessionOptions hanya di-close kalau session pernah dibuat.
        if (activeSession != null) {
            sessionOptions.close()
        }
    }

    private companion object {
        const val TAG = "OnnxClassifier"
        const val INPUT_IDS = "input_ids"
        const val ATTENTION_MASK = "attention_mask"
        const val TOKEN_TYPE_IDS = "token_type_ids"
        const val DEFAULT_SEQUENCE_LENGTH = 128
        const val COPY_BUFFER_SIZE = 1024 * 1024
    }
}
