package com.trio.customerreview.ml

import com.trio.customerreview.domain.ClassificationResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Interface domain untuk klasifikasi sentimen.
 *
 * Implementasi asli memakai ONNX Runtime. Di test bisa disuntik
 * implementasi palsu (fake) tanpa mengubah kode produksi.
 */
interface ReviewClassifier {

    /**
     * Klasifikasi teks ulasan.
     *
     * Fungsi suspend ini dijalankan di dispatcher yang ditentukan
     * supaya tidak memblokir main thread.
     *
     * @param text Teks ulasan yang sudah divalidasi (tidak kosong).
     * @param dispatcher Dispatcher untuk menjalankan kerja berat.
     *   Default Dispatchers.Default. Di test bisa diganti
     *   Dispatchers.Unconfined agar deterministik.
     */
    suspend fun classify(
        text: String,
        dispatcher: CoroutineDispatcher = Dispatchers.Default
    ): ClassificationResult
}
