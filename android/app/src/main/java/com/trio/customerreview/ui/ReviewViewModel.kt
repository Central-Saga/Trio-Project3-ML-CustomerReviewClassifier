package com.trio.customerreview.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trio.customerreview.di.DefaultDispatcher
import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.FailureReason
import com.trio.customerreview.domain.HistoryItem
import com.trio.customerreview.domain.HistoryRepository
import com.trio.customerreview.domain.ReviewClassifier
import com.trio.customerreview.domain.ReviewRepository
import com.trio.customerreview.domain.SentimentLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * State UI untuk satu analisis ulasan.
 */
sealed interface PredictionUiState {
    data object Idle : PredictionUiState

    data object Loading : PredictionUiState

    data class Success(
        val label: SentimentLabel,
        val confidence: Float,
    ) : PredictionUiState

    data class Failed(
        val reason: String,
    ) : PredictionUiState
}

/**
 * ViewModel untuk layar analisis.
 *
 * Job prediksi dimiliki [viewModelScope], jadi dibatalkan otomatis
 * saat ViewModel dibersihkan. Tidak ada `GlobalScope`/`runBlocking`.
 */
@HiltViewModel
class ReviewViewModel
@Inject
constructor(
    private val reviewRepository: ReviewRepository,
    private val historyRepository: HistoryRepository,
    @param:DefaultDispatcher private val dispatcher: CoroutineDispatcher,
) : ViewModel() {
    /**
     * Constructor khusus test: classifier palsu tanpa repository riwayat.
     */
    constructor(
        classifier: ReviewClassifier,
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(
        reviewRepository =
        object : ReviewRepository {
            override suspend fun classify(text: String): ClassificationResult = classifier.classify(text, dispatcher)
        },
        historyRepository = NoOpHistoryRepository(),
        dispatcher = dispatcher,
    )

    private val _uiState = MutableStateFlow<PredictionUiState>(PredictionUiState.Idle)

    val uiState: StateFlow<PredictionUiState> = _uiState.asStateFlow()

    /**
     * Job prediksi aktif. Job sebelumnya dibatalkan supaya tidak ada
     * kerja ganda dan hasil usang tidak diterbitkan.
     */
    private var predictionJob: Job? = null

    /**
     * Jalankan klasifikasi untuk [review].
     *
     * Memanggil ulang membatalkan job sebelumnya.
     */
    fun predict(review: String) {
        if (review.isBlank()) {
            _uiState.value = PredictionUiState.Failed(reason = REASON_EMPTY_INPUT)
            return
        }

        predictionJob?.cancel()

        _uiState.value = PredictionUiState.Loading

        predictionJob =
            viewModelScope.launch(dispatcher) {
                val result = reviewRepository.classify(review)

                // CancellationException harus diteruskan, bukan ditelan.
                _uiState.value =
                    when (result) {
                        is ClassificationResult.Success -> {
                            saveHistory(review, result.label, result.confidence)
                            PredictionUiState.Success(
                                label = result.label,
                                confidence = result.confidence,
                            )
                        }

                        is ClassificationResult.EmptyInput -> {
                            PredictionUiState.Failed(
                                reason = REASON_EMPTY_INPUT,
                            )
                        }

                        is ClassificationResult.Failure -> {
                            PredictionUiState.Failed(
                                reason = reasonLabel(result.reason),
                            )
                        }
                    }
            }
    }

    /**
     * Simpan hasil analisis ke riwayat lokal lewat repository.
     */
    private suspend fun saveHistory(
        review: String,
        label: SentimentLabel,
        confidence: Float,
    ) {
        historyRepository.save(
            HistoryItem(
                review = review,
                label = label.storageValue,
                confidence = confidence,
                timestamp = System.currentTimeMillis(),
            ),
        )
    }

    /**
     * Batalkan prediksi aktif dan kembalikan state ke idle.
     */
    fun cancelPrediction() {
        predictionJob?.cancel()
        predictionJob = null
        _uiState.value = PredictionUiState.Idle
    }

    override fun onCleared() {
        super.onCleared()
        predictionJob?.cancel()
    }

    /**
     * Terjemahkan [FailureReason] jadi label stabil untuk state UI.
     *
     * Nilai ini bukan pesan mentah error, jadi tidak pernah membocorkan
     * stack trace atau detail internal ke layar.
     */
    private fun reasonLabel(reason: FailureReason): String = when (reason) {
        FailureReason.INFERENCE_ERROR -> REASON_INFERENCE_ERROR
        FailureReason.MODEL_UNAVAILABLE -> REASON_MODEL_UNAVAILABLE
        FailureReason.TOKENIZER_UNAVAILABLE -> REASON_TOKENIZER_UNAVAILABLE
        FailureReason.INPUT_TOO_LONG -> REASON_INPUT_TOO_LONG
    }

    companion object {
        const val REASON_EMPTY_INPUT = "EMPTY_INPUT"
        const val REASON_INFERENCE_ERROR = "INFERENCE_ERROR"
        const val REASON_MODEL_UNAVAILABLE = "MODEL_UNAVAILABLE"
        const val REASON_TOKENIZER_UNAVAILABLE = "TOKENIZER_UNAVAILABLE"
        const val REASON_INPUT_TOO_LONG = "INPUT_TOO_LONG"
    }
}
