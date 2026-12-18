package com.trio.customerreview.domain

/**
 * Data item riwayat prediksi.
 *
 * Pure domain model: tanpa dependensi Android atau JSON.
 * Serialisasi JSON berada di layer `data/`.
 */
data class HistoryItem(
    val review: String,
    val label: String,
    val confidence: Float,
    val timestamp: Long,
)
