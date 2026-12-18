package com.trio.customerreview.data

import com.trio.customerreview.domain.HistoryItem
import com.trio.customerreview.data.HistoryStore
import com.trio.customerreview.domain.HistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementasi [HistoryRepository] berbasis SharedPreferences.
 *
 * State disimpan di dalam [MutableStateFlow] agar UI Compose bisa
 *eercollect perubahan secara reaktif.
 */
@Singleton
class HistoryRepositoryImpl @Inject constructor(
    private val store: HistoryStore
) : HistoryRepository {

    private val mutex = Mutex()
    private val items = MutableStateFlow<List<HistoryItem>>(emptyList())

    init {
        items.value = store.load()
    }

    override fun getAll(): Flow<List<HistoryItem>> = items.asStateFlow()

    override suspend fun save(item: HistoryItem) {
        mutex.withLock {
            store.add(item)
            items.value = store.load()
        }
    }

    override suspend fun clear() {
        mutex.withLock {
            store.clear()
            items.value = emptyList()
        }
    }
}
