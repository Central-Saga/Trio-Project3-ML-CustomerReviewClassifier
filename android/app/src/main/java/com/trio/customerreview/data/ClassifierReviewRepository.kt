package com.trio.customerreview.data

import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.ReviewRepository
import com.trio.customerreview.ml.ReviewClassifier
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Adapter [ReviewRepository] di atas [ReviewClassifier].
 *
 * Dipakai oleh ViewModel pada jalur non-Hilt (unit test), agar
 * ViewModel tetap hanya bergantung pada kontrak domain.
 */
class ClassifierReviewRepository(
    private val classifier: ReviewClassifier,
    private val dispatcher: CoroutineDispatcher
) : ReviewRepository {

    override suspend fun classify(text: String): ClassificationResult {
        return classifier.classify(text, dispatcher)
    }
}
