package com.trio.customerreview.di

import com.trio.customerreview.data.ReviewRepositoryImpl
import com.trio.customerreview.data.HistoryRepositoryImpl
import com.trio.customerreview.domain.ReviewRepository
import com.trio.customerreview.domain.HistoryRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Binding domain interface ke implementasi data layer.
 *
 * - [ReviewRepository] -> [ReviewRepositoryImpl]
 * - [HistoryRepository] -> [HistoryRepositoryImpl]
 *
 * Scoped ke [SingletonComponent] karena repository stateless/SharedPreferences.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    abstract fun bindReviewRepository(impl: ReviewRepositoryImpl): ReviewRepository

    @Binds
    abstract fun bindHistoryRepository(impl: HistoryRepositoryImpl): HistoryRepository
}
