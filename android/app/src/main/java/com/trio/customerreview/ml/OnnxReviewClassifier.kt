package com.trio.customerreview.ml

import android.content.Context
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.trio.customerreview.core.AppLogger
import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.FailureReason
import com.trio.customerreview.domain.SentimentLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.File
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
 * - [close] menutup session dan environment.
 */
class OnnxReviewClassifier(
    private val context: Context,
    private val tokenizer: TextTokenizer,
    private val modelFileName: String = "model.onnx",
    private val modelManifestName: String = "model_manifest.json"
) : ReviewClassifier, Closeable {

    private val environment: OrtEnvironment = OrtEnvironment.getEnvironment()

    private val sessionOptions = OrtSession.SessionOptions()

    private val session: OrtSession

    /**
     * Panjang sekuens dari metadata model. Nilai default hanya fallback;
     * metadata model adalah sumber kebenaran.
     */
    private val sequenceLength: Int

    /**
     * Menjalankan akses session secara serial.
     */
    private val sessionMutex = Mutex()

    init {
        sessionOptions.setIntraOpNumThreads(2)
        sessionOptions.setInterOpNumThreads(1)

        val modelFile = copyModelToInternalStorage()

        session = environment.createSession(
            modelFile.absolutePath,
            sessionOptions
        )

        sequenceLength = resolveSequenceLength()
    }

    /**
     * Baca panjang sekuens dari metadata model.
     *
     * Fallback ke metadata tensor input session bila manifest tidak
     * menyediakan nilai.
     */
    private fun resolveSequenceLength(): Int {
        val fromManifest = readSequenceLengthFromManifest()
        if (fromManifest != null) return fromManifest

        return try {
            // ONNX Runtime 1.30+ API: session.getInputInfo() returns Map<String, NodeInfo>
            val inputInfoMap = session.inputInfo
            val nodeInfo = inputInfoMap[INPUT_IDS]
            val tensorInfo = nodeInfo?.info as? TensorInfo

            val shape = tensorInfo?.shape?.lastOrNull()?.toInt()

            shape ?: DEFAULT_SEQUENCE_LENGTH
        } catch (e: Exception) {
            AppLogger.error(TAG, "Gagal membaca shape tensor dari metadata model", e)
            DEFAULT_SEQUENCE_LENGTH
        }
    }

    private fun readSequenceLengthFromManifest(): Int? {
        return try {
            val raw = context.assets
                .open(modelManifestName)
                .bufferedReader(Charsets.UTF_8)
                .use { reader -> reader.readText() }

            val json = org.json.JSONObject(raw)
            json.optInt("max_length", 0).takeIf { it > 0 }
        } catch (e: Exception) {
            AppLogger.error(TAG, "Manifest model tidak terbaca, pakai fallback", e)
            null
        }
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
        dispatcher: CoroutineDispatcher
    ): ClassificationResult = withContext(dispatcher) {
        if (text.isBlank()) {
            return@withContext ClassificationResult.EmptyInput
        }

        val encoded = tokenizer.encode(text, sequenceLength)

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
        encoded: TextTokenizer.EncodedInput
    ): ClassificationResult = sessionMutex.withLock {
        val inputIdsTensor = OnnxTensor.createTensor(
            environment,
            arrayOf(encoded.inputIds)
        )

        val attentionMaskTensor = OnnxTensor.createTensor(
            environment,
            arrayOf(encoded.attentionMask)
        )

        val tokenTypeIdsTensor = OnnxTensor.createTensor(
            environment,
            arrayOf(encoded.tokenTypeIds)
        )

        try {
            val inputs = mapOf(
                INPUT_IDS to inputIdsTensor,
                ATTENTION_MASK to attentionMaskTensor,
                TOKEN_TYPE_IDS to tokenTypeIdsTensor
            )

            session.run(inputs).use { outputs ->
                val logits = outputs[0].value as? Array<FloatArray>

                if (logits == null || logits.isEmpty() || logits[0].size < 2) {
                    return@withLock ClassificationResult.Failure(
                        FailureReason.INFERENCE_ERROR
                    )
                }

                val negativeLogit = logits[0][0]
                val positiveLogit = logits[0][1]

                val maxLogit = maxOf(negativeLogit, positiveLogit)

                val negativeExp = exp((negativeLogit - maxLogit).toDouble())
                val positiveExp = exp((positiveLogit - maxLogit).toDouble())

                val total = negativeExp + positiveExp

                val negativeProbability = (negativeExp / total).toFloat()
                val positiveProbability = (positiveExp / total).toFloat()

                val label = if (positiveProbability >= negativeProbability) {
                    SentimentLabel.POSITIVE
                } else {
                    SentimentLabel.NEGATIVE
                }

                ClassificationResult.Success(
                    label = label,
                    confidence = maxOf(positiveProbability, negativeProbability)
                )
            }
        } finally {
            inputIdsTensor.close()
            attentionMaskTensor.close()
            tokenTypeIdsTensor.close()
        }
    }

    override fun close() {
        session.close()
        sessionOptions.close()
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
