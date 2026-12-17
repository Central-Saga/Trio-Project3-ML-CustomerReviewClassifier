package com.trio.customerreview.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.CreationExtras
import com.trio.customerreview.ml.ReviewClassifier

/**
 * Factory untuk [ReviewViewModel].
 *
 * Classifier disuntik lewat provider supaya bisa diganti dengan fake
 * di test tanpa mengubah kode produksi.
 */
class ReviewViewModelFactory(
    private val classifierProvider: () -> ReviewClassifier
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(
        modelClass: Class<T>,
        extras: CreationExtras
    ): T {
        if (modelClass.isAssignableFrom(ReviewViewModel::class.java)) {
            return ReviewViewModel(classifierProvider()) as T
        }

        throw IllegalArgumentException("ViewModel tidak dikenal: ${modelClass.name}")
    }
}
