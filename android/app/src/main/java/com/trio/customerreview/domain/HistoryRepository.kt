package com.trio.customerreview.domain

import kotlinx.coroutines.flow.Flow

/**
 * Kontrak domain untuk akses riwayat prediksi.
 *
 * Implementasi di `data/` dengan SharedPreferences (sinkron)
 * atau Room (future). `Flow` untuk reaktivitas UI.
 */
interface HistoryRepository {

    /** Dapatkan semua riwayat sebagai Flow live data. */
    fun getAll(): Flow<List<HistoryItem>>

    /** Simpan item baru ke riwayat. */
    suspend fun save(item: HistoryItem)

    /** Hapus seluruh riwayat. */
    suspend fun clear()
}
