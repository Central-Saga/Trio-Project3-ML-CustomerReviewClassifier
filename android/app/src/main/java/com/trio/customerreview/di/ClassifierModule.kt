package com.trio.customerreview.di

import com.trio.customerreview.domain.ReviewClassifier
import com.trio.customerreview.ml.OnnxReviewClassifier
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Binding interface ML ke adapter ONNX.
 *
 * [ReviewClassifier] -> [OnnxReviewClassifier]
 *
 * DI module terpisah dari `RepositoryModule` supaya batas
 * domain/data dan adapter ML jelas.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ClassifierModule {
    @Binds
    abstract fun bindReviewClassifier(impl: OnnxReviewClassifier): ReviewClassifier
}
