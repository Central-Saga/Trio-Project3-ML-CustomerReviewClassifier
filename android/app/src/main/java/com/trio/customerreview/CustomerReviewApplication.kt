package com.trio.customerreview

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application class untuk Hilt dependency injection.
 *
 * Menyediakan entry point untuk dependency graph Hilt.
 */
@HiltAndroidApp
class CustomerReviewApplication : Application()
