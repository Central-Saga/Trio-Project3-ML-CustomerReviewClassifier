package com.trio.customerreview

import com.trio.customerreview.core.AppLogger

/**
 * Helper test untuk menangkap pesan yang masuk ke sink log aplikasi.
 *
 * Mengganti sink [AppLogger] supaya assertion bisa memeriksa isi log
 * tanpa Android runtime.
 */
object AuditLogCapture {

    private val messages = mutableListOf<String>()

    fun record(block: () -> Unit) {
        messages.clear()

        val originalSink = AppLogger.sink
        val originalDebugOverride = AppLogger.debugOverride

        AppLogger.sink = { _, message, _ -> messages.add(message) }
        AppLogger.debugOverride = true

        try {
            block()
        } finally {
            AppLogger.sink = originalSink
            AppLogger.debugOverride = originalDebugOverride
        }
    }

    fun recordedMessages(): List<String> = messages.toList()
}
