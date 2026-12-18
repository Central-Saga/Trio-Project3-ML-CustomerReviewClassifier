package com.trio.customerreview.domain

/**
 * Label sentimen yang dikenali aplikasi.
 *
 * Nilai penyimpanan ([storageValue]) sengaja memakai label Indonesia
 * supaya format riwayat yang sudah tersimpan tetap kompatibel.
 */
enum class SentimentLabel(
    val storageValue: String,
) {
    POSITIVE("POSITIF"),
    NEGATIVE("NEGATIF"),
    ;

    val isNegative: Boolean
        get() = this == NEGATIVE

    companion object {
        /**
         * Baca label dari nilai penyimpanan lama.
         * Mengembalikan null kalau nilainya tidak dikenal.
         */
        fun fromStorageValue(value: String): SentimentLabel? {
            val normalized = value.trim().lowercase()
            return entries.firstOrNull { label ->
                label.storageValue.lowercase() == normalized ||
                    label.name.lowercase() == normalized
            }
        }
    }
}

/**
 * Hasil klasifikasi sentimen.
 *
 * Tipe hasil sealed supaya kondisi gagal dan kosong tidak tercampur
 * dengan sukses palsu.
 */
sealed interface ClassificationResult {
    /**
     * Klasifikasi berhasil.
     */
    data class Success(
        val label: SentimentLabel,
        val confidence: Float,
    ) : ClassificationResult

    /**
     * Input kosong atau tidak punya token yang bisa diproses.
     */
    data object EmptyInput : ClassificationResult

    /**
     * Gagal menjalankan inferensi.
     *
     * [reason] berisi kode mesin yang bisa dibaca (bukan pesan mentah
     * dari exception), supaya aman ditampilkan ke pengguna.
     */
    data class Failure(
        val reason: FailureReason,
    ) : ClassificationResult
}

/**
 * Penyebab kegagalan klasifikasi.
 */
enum class FailureReason {
    MODEL_UNAVAILABLE,
    TOKENIZER_UNAVAILABLE,
    INPUT_TOO_LONG,
    INFERENCE_ERROR,
}
