package com.trio.customerreview.domain

import com.trio.customerreview.domain.ClassificationResult

/**
 * Domain interface untuk akses klasifikasi ulasan.
 *
 * Implementasi di package `data/` dengan @Inject constructor
 * agar bisa diganti untuk test tanpa mengubah kode produksi.
 */
interface ReviewRepository {

    /**
     * Klasifikasikan teks ulasan.
     *
     * Fungsi suspend supaya implementasi bisa menjalankan kerja berat
     * di dispatcher I/O tanpa memblokir main thread.
     */
    suspend fun classify(text: String): ClassificationResult
}
