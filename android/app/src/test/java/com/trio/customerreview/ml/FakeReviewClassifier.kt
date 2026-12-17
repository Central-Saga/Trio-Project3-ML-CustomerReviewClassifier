package com.trio.customerreview.ml

import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.FailureReason
import com.trio.customerreview.domain.SentimentLabel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Implementasi palsu untuk keperluan test kontrak audit.
 *
 * Tidak memakai ONNX Runtime atau tokenizer asli.
 * Bisa dikonfigurasi untuk return sukses/gagal/kosong.
 */
class FakeReviewClassifier(
    private val shouldFail: Boolean = false,
    private val shouldReturnEmpty: Boolean = false,
    private val fixedLabel: SentimentLabel = SentimentLabel.POSITIVE,
    private val fixedConfidence: Float = 0.9f
) : ReviewClassifier {

    override suspend fun classify(
        text: String,
        dispatcher: CoroutineDispatcher
    ): ClassificationResult = withContext(dispatcher) {
        if (text.isBlank()) {
            return@withContext ClassificationResult.EmptyInput
        }

        if (shouldFail) {
            return@withContext ClassificationResult.Failure(FailureReason.INFERENCE_ERROR)
        }

        if (shouldReturnEmpty) {
            return@withContext ClassificationResult.EmptyInput
        }

        ClassificationResult.Success(
            label = fixedLabel,
            confidence = fixedConfidence
        )
    }
}
