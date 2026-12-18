package com.trio.customerreview.di

import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Qualifier

/**
 * Qualifier untuk dispatcher default (CPU-bound work).
 */
@Qualifier
annotation class DefaultDispatcher

/**
 * Qualifier untuk I/O dispatcher (disk, network).
 */
@Qualifier
annotation class IoDispatcher
