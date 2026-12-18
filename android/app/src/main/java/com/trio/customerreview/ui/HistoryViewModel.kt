package com.trio.customerreview.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trio.customerreview.domain.HistoryItem
import com.trio.customerreview.domain.HistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * ViewModel untuk layar riwayat.
 *
 * Semua akses penyimpanan lewat [HistoryRepository] (layer data).
 */
@HiltViewModel
class HistoryViewModel
@Inject
constructor(
    private val historyRepository: HistoryRepository,
) : ViewModel() {
    val history: StateFlow<List<HistoryItem>> =
        historyRepository
            .getAll()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList(),
            )

    fun clearHistory() {
        viewModelScope.launch {
            historyRepository.clear()
        }
    }
}
