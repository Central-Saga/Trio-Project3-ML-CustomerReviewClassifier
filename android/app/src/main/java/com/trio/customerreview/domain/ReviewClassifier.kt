package com.trio.customerreview.domain

import kotlinx.coroutines.CoroutineDispatcher

/**
 * Domain interface untuk akses klasifikasi ulasan.
 *
 * Implementasi di package `ml/` dengan @Inject constructor
 * agar bisa diganti untuk test tanpa mengubah kode produksi.
 */
interface ReviewClassifier {
    /**
     * Klasifikasikan teks ulasan.
     *
     * Fungsi suspend supaya implementasi bisa menjalankan kerja berat
     * di dispatcher I/O tanpa memblokir main thread.
     */
    suspend fun classify(
        text: String,
        dispatcher: CoroutineDispatcher,
    ): ClassificationResult
}
