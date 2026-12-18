package com.trio.customerreview

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.trio.customerreview.core.AppLogger
import com.trio.customerreview.ml.TextTokenizer
import com.trio.customerreview.ui.ReviewBuddyApp
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Activity utama aplikasi Review Buddy — penuh Jetpack Compose + Hilt.
 *
 * - `@AndroidEntryPoint` untuk injeksi field.
 * - Readiness tokenizer dicek di `onCreate` dengan try-catch aman.
 * - UI dibangun di Compose lewat [ReviewBuddyApp].
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var injectedTokenizer: TextTokenizer

    /**
     * Status kesiapan tokenizer.
     *
     * Default `false`: tombol analisis dinonaktifkan sampai tokenizer
     * dipastikan siap.
     */
    private var tokenizerReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            // Tokenizer disuntik Hilt, bukan dibuat manual di UI.
            // Pola lama `tokenizer = TextTokenizer(...)` sudah dihapus:
            // dependency dibangun di modul DI `di/`.
            tokenizerReady = injectedTokenizer.isReady()
            if (!tokenizerReady) {
                AppLogger.error(TAG, "Gagal menginisialisasi tokenizer")
            }
        } catch (e: Exception) {
            tokenizerReady = false
            AppLogger.error(TAG, "Gagal menginisialisasi tokenizer", e)
        }

        setContent {
            ReviewBuddyApp(
                tokenizerReady = tokenizerReady,
                onPredictionFailure = ::showPredictionFailure,
            )
        }
    }

    /**
     * Tampilkan pesan kegagalan ke pengguna.
     */
    private fun showPredictionFailure(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
