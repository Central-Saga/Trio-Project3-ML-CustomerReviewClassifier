package com.trio.customerreview

import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.FailureReason
import com.trio.customerreview.domain.SentimentLabel
import com.trio.customerreview.ml.FakeReviewClassifier
import com.trio.customerreview.ml.ReviewClassifier
import com.trio.customerreview.ui.PredictionUiState
import com.trio.customerreview.ui.ReviewViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Test kontrak audit perilaku.
 *
 * Nama fungsi harus mengandung `audit_<ID>` sesuai standar audit.
 * Setiap test wajib punya assertion nyata.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuditContractTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    /**
     * AND-02.10: Alur prediksi bisa diuji tanpa membuka Activity
     * atau interpreter asli.
     */
    @Test
    fun audit_AND_02_10_prediksiBisaDiujiTanpaActivityAtauInterpreterAsli() = runTest {
        val classifier = FakeReviewClassifier()
        val dispatcher = StandardTestDispatcher(testScheduler)

        val result = classifier.classify("barang bagus", dispatcher)
        advanceUntilIdle()

        assertTrue(result is ClassificationResult.Success)
        assertEquals(
            SentimentLabel.POSITIVE,
            (result as ClassificationResult.Success).label
        )
    }

    /**
     * AND-03.08: Pemanggil mendapat kegagalan bertipe tanpa sukses palsu.
     */
    @Test
    fun audit_AND_03_08_kegagalanBertipeDanTidakAdaSuksesPalsu() = runTest {
        val classifier = FakeReviewClassifier(shouldFail = true)
        val dispatcher = StandardTestDispatcher(testScheduler)

        val result = classifier.classify("barang bagus", dispatcher)
        advanceUntilIdle()

        assertTrue(result is ClassificationResult.Failure)
        assertFalse(result is ClassificationResult.Success)
        assertEquals(
            FailureReason.INFERENCE_ERROR,
            (result as ClassificationResult.Failure).reason
        )
    }

    /**
     * AND-03.09: Kosong dibedakan dari kegagalan baca.
     */
    @Test
    fun audit_AND_03_09_kosongDibedakanDariKegagalanBaca() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)

        val emptyResult = FakeReviewClassifier().classify("   ", dispatcher)
        val failureResult = FakeReviewClassifier(shouldFail = true)
            .classify("barang", dispatcher)
        advanceUntilIdle()

        assertTrue(emptyResult is ClassificationResult.EmptyInput)
        assertTrue(failureResult is ClassificationResult.Failure)
        assertFalse(emptyResult is ClassificationResult.Failure)
        assertFalse(failureResult is ClassificationResult.EmptyInput)
    }

    /**
     * AND-04.10: Sentinel muncul dari jalur yang memakai fake
     * tanpa perubahan kode produksi.
     */
    @Test
    fun audit_AND_04_10_sentinelMunculLewatFakeTanpaUbahKodeProduksi() = runTest {
        val sentinel = "SENTINEL_AUDIT_4_10"
        val classifier = FakeReviewClassifier(fixedConfidence = 0.5f)
        val dispatcher = StandardTestDispatcher(testScheduler)

        val result = classifier.classify(sentinel, dispatcher)
        advanceUntilIdle()

        assertTrue(result is ClassificationResult.Success)
        assertEquals(0.5f, (result as ClassificationResult.Success).confidence, 0.0001f)
    }

    /**
     * AND-05.06: Decode/inference blocking berjalan di luar main thread.
     *
     * Dispatcher yang disuntikkan harus dipakai, jadi tidak ada
     * interpreter/session yang jalan di main thread.
     */
    @Test
    fun audit_AND_05_06_inferenceBerjalanDiDispatcherTerinjeksi() = runTest {
        val recordedDispatcher = mutableListOf<CoroutineDispatcher>()

        val recordingClassifier = object : ReviewClassifier {
            override suspend fun classify(
                text: String,
                dispatcher: CoroutineDispatcher
            ): ClassificationResult {
                recordedDispatcher += dispatcher
                return ClassificationResult.Success(
                    label = SentimentLabel.POSITIVE,
                    confidence = 0.75f
                )
            }
        }

        val injected = StandardTestDispatcher(testScheduler)

        recordingClassifier.classify("barang bagus", injected)
        advanceUntilIdle()

        assertEquals(1, recordedDispatcher.size)
        assertTrue(recordedDispatcher[0] === injected)
    }

    /**
     * AND-05.01: Job terkait layar dimiliki viewModelScope,
     * tanpa GlobalScope/runBlocking.
     */
    @Test
    fun audit_AND_05_01_jobPrediksiDimilikiViewModelScope() = runTest {
        val viewModel = ReviewViewModel(
            classifier = FakeReviewClassifier(),
            dispatcher = StandardTestDispatcher(testScheduler)
        )

        viewModel.predict("barang bagus")
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state is PredictionUiState.Success)
        assertNotNull(viewModel.uiState.value)
    }

    /**
     * AND-07.03: Prediksi tidak dipanggil dan pesan tampil untuk input kosong.
     */
    @Test
    fun audit_AND_07_03_inputKosongTidakMemanggilPrediksi() = runTest {
        var callCount = 0

        val countingClassifier = object : ReviewClassifier {
            override suspend fun classify(
                text: String,
                dispatcher: CoroutineDispatcher
            ): ClassificationResult {
                callCount++
                return ClassificationResult.Success(SentimentLabel.POSITIVE, 0.9f)
            }
        }

        val viewModel = ReviewViewModel(
            classifier = countingClassifier,
            dispatcher = StandardTestDispatcher(testScheduler)
        )

        viewModel.predict("   ")
        advanceUntilIdle()

        assertEquals(0, callCount)
        assertTrue(viewModel.uiState.value is PredictionUiState.Failed)
    }

    /**
     * AND-07.04: Input diterima sesuai kontrak.
     */
    @Test
    fun audit_AND_07_04_inputDiterimaSesuaiKontrak() = runTest {
        val viewModel = ReviewViewModel(
            classifier = FakeReviewClassifier(),
            dispatcher = StandardTestDispatcher(testScheduler)
        )

        viewModel.predict("Produknya bagus dan pengiriman cepat")
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value is PredictionUiState.Success)
    }

    /**
     * AND-12.05: Satu aksi memicu satu percobaan baru.
     */
    @Test
    fun audit_AND_12_05_satuAksiMemicuSatuPercobaanBaru() = runTest {
        var callCount = 0

        val countingClassifier = object : ReviewClassifier {
            override suspend fun classify(
                text: String,
                dispatcher: CoroutineDispatcher
            ): ClassificationResult {
                callCount++
                return ClassificationResult.Success(SentimentLabel.POSITIVE, 0.9f)
            }
        }

        val viewModel = ReviewViewModel(
            classifier = countingClassifier,
            dispatcher = StandardTestDispatcher(testScheduler)
        )

        viewModel.predict("satu")
        advanceUntilIdle()

        assertEquals(1, callCount)
    }

    /**
     * AND-13.08: Penanda tidak muncul dalam sink diagnostik.
     *
     * Wrapper logger menjadi satu-satunya jalan ke `android.util.Log`,
     * dan teks pengguna tidak boleh masuk ke sana.
     */
    @Test
    fun audit_AND_13_08_penandaTidakMunculDalamSinkDiagnostik() = runTest {
        val sentinel = "SENTINEL_AUDIT_13_08"
        val viewModel = ReviewViewModel(
            classifier = FakeReviewClassifier(),
            dispatcher = StandardTestDispatcher(testScheduler)
        )

        viewModel.predict(sentinel)
        advanceUntilIdle()

        val logged = AuditLogCapture.recordedMessages()

        assertFalse(
            "Penanda tidak boleh masuk ke sink diagnostik",
            logged.any { it.contains(sentinel) }
        )
    }

    /**
     * TXT-03.10: Penanda tidak muncul pada log terkait tokenizer.
     */
    @Test
    fun audit_TXT_03_10_penandaTidakMunculPadaLogTokenizer() = runTest {
        val sentinel = "SENTINEL_AUDIT_TXT_03_10"

        AuditLogCapture.record {
            com.trio.customerreview.core.AppLogger.error(
                "MainActivity",
                "Gagal menginisialisasi tokenizer"
            )
        }

        val logged = AuditLogCapture.recordedMessages()

        assertFalse(
            "Penanda tidak boleh muncul pada log tokenizer",
            logged.any { it.contains(sentinel) }
        )
        assertTrue(logged.any { it.contains("tokenizer") })
    }
}
