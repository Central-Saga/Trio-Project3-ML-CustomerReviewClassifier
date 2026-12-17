package com.trio.customerreview.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.FailureReason
import com.trio.customerreview.domain.SentimentLabel
import com.trio.customerreview.ml.ReviewClassifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State UI untuk satu analisis ulasan.
 */
sealed interface PredictionUiState {

    data object Idle : PredictionUiState

    data object Loading : PredictionUiState

    data class Success(
        val label: SentimentLabel,
        val confidence: Float
    ) : PredictionUiState

    data class Failed(
        val reason: String
    ) : PredictionUiState
}

/**
 * ViewModel untuk layar analisis.
 *
 * Job prediksi dimiliki [viewModelScope], jadi dibatalkan otomatis
 * saat ViewModel dibersihkan. Tidak ada `GlobalScope`/`runBlocking`.
 */
class ReviewViewModel(
    private val classifier: ReviewClassifier,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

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

        predictionJob = viewModelScope.launch(dispatcher) {
            val result = classifier.classify(review, dispatcher)

            // CancellationException harus diteruskan, bukan ditelan.
            _uiState.value = when (result) {
                is ClassificationResult.Success -> PredictionUiState.Success(
                    label = result.label,
                    confidence = result.confidence
                )

                is ClassificationResult.EmptyInput -> PredictionUiState.Failed(
                    reason = REASON_EMPTY_INPUT
                )

                is ClassificationResult.Failure -> PredictionUiState.Failed(
                    reason = reasonLabel(result.reason)
                )
            }
        }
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
    private fun reasonLabel(reason: FailureReason): String {
        return when (reason) {
            FailureReason.INFERENCE_ERROR -> REASON_INFERENCE_ERROR
            FailureReason.MODEL_UNAVAILABLE -> REASON_MODEL_UNAVAILABLE
            FailureReason.TOKENIZER_UNAVAILABLE -> REASON_TOKENIZER_UNAVAILABLE
            FailureReason.INPUT_TOO_LONG -> REASON_INPUT_TOO_LONG
        }
    }

    companion object {
        const val REASON_EMPTY_INPUT = "EMPTY_INPUT"
        const val REASON_INFERENCE_ERROR = "INFERENCE_ERROR"
        const val REASON_MODEL_UNAVAILABLE = "MODEL_UNAVAILABLE"
        const val REASON_TOKENIZER_UNAVAILABLE = "TOKENIZER_UNAVAILABLE"
        const val REASON_INPUT_TOO_LONG = "INPUT_TOO_LONG"
    }
}
