package com.trio.customerreview.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sumber data pengaturan (SharedPreferences).
 *
 * Hanya kelas di layer `data/` yang boleh menyentuh penyimpanan.
 */
@Singleton
class SettingsStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    companion object {
        const val PREFS_NAME = "review_buddy_settings"
        const val KEY_LANGUAGE = "language"
    }

    private fun preferences(): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Baca bahasa saat ini (default "id"). */
    fun getLanguage(): String = preferences().getString(KEY_LANGUAGE, "id") ?: "id"

    /** Simpan bahasa. */
    fun setLanguage(language: String) {
        val selectedLanguage = if (language == "en") "en" else "id"
        preferences().edit { putString(KEY_LANGUAGE, selectedLanguage) }
    }
}