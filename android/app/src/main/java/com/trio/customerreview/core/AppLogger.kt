package com.trio.customerreview.core

import android.util.Log
import com.trio.customerreview.BuildConfig

/**
 * Wrapper tunggal untuk seluruh logging aplikasi.
 *
 * Aturan:
 * - Semua log harus lewat wrapper ini, tidak ada panggilan `Log.*` langsung
 *   di luar paket `core/`.
 * - Di build release semua log dimatikan (`BuildConfig.DEBUG == false`).
 * - Teks/foto pengguna tidak boleh masuk log. Isi review tidak pernah
 *   diteruskan ke sini; hanya metadata non-pribadi seperti label,
 *   confidence, dan durasi.
 */
object AppLogger {
    private const val TAG_PREFIX = "ReviewBuddy"

    /**
     * Override status debug untuk keperluan test.
     *
     * Null = pakai nilai build (`BuildConfig.DEBUG`).
     */
    internal var debugOverride: Boolean? = null

    /**
     * Tujuan log. Default memakai `android.util.Log`.
     * Test bisa mengganti sink untuk memeriksa isi log tanpa Android runtime.
     */
    internal var sink: (tag: String, message: String, throwable: Throwable?) -> Unit =
        { tag, message, throwable ->
            if (throwable != null) {
                Log.e(tag, message, throwable)
            } else {
                Log.e(tag, message)
            }
        }

    private val isDebug: Boolean
        get() = debugOverride ?: BuildConfig.DEBUG

    /**
     * Log error dengan pesan generik.
     *
     * [throwable] tetap diteruskan agar stack trace berguna saat debug,
     * tetapi stack trace tidak pernah berisi isi review karena error
     * dibungkus di boundary inferensi.
     */
    fun error(
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        if (!isDebug) return

        sink("$TAG_PREFIX/$tag", message, throwable)
    }

    /**
     * Log debug. Hanya aktif di build debug.
     */
    fun debug(
        tag: String,
        message: String,
    ) {
        if (!isDebug) return

        sink("$TAG_PREFIX/$tag", message, null)
    }
}
