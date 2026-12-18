package com.trio.customerreview.ui

import com.trio.customerreview.domain.HistoryItem
import com.trio.customerreview.domain.HistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Implementasi no-op [HistoryRepository] untuk keperluan test.
 *
 * Tidak menyimpan ke penyimpanan nyata; hanya mempertahankan state
 * di memori selama instance hidup.
 */
internal class NoOpHistoryRepository : HistoryRepository {
    private val mutex = Mutex()
    private val items = MutableStateFlow<List<HistoryItem>>(emptyList())

    override fun getAll() = items.asStateFlow()

    override suspend fun save(item: HistoryItem) {
        mutex.withLock {
            items.value = items.value + item
        }
    }

    override suspend fun clear() {
        mutex.withLock {
            items.value = emptyList()
        }
    }
}
