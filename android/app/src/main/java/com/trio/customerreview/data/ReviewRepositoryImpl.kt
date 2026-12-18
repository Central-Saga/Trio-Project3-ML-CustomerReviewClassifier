package com.trio.customerreview.data

import com.trio.customerreview.di.IoDispatcher
import com.trio.customerreview.domain.ClassificationResult
import com.trio.customerreview.domain.ReviewClassifier
import com.trio.customerreview.domain.ReviewRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementasi [ReviewRepository] yang mendelegasikan ke [ReviewClassifier].
 *
 * Layer data tidak boleh mengandung logika domain; hanya adaptor.
 */
@Singleton
class ReviewRepositoryImpl
@Inject
constructor(
    private val classifier: ReviewClassifier,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReviewRepository {
    override suspend fun classify(text: String): ClassificationResult = withContext(ioDispatcher) {
        classifier.classify(text, ioDispatcher)
    }
}
