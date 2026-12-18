package com.trio.customerreview.data

import android.content.Context
import androidx.core.content.edit
import com.trio.customerreview.domain.HistoryItem
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sumber data riwayat prediksi (SharedPreferences).
 *
 * Hanya kelas di layer `data/` yang boleh menyentuh penyimpanan.
 * UI memakai [com.trio.customerreview.domain.HistoryRepository].
 *
 * Fungsi murni seperti [trimToLimit] dan [mergeAndTrim] bisa diuji
 * tanpa Android runtime.
 */
@Singleton
class HistoryStore @Inject constructor(
    @ApplicationContext private val context: Context
) {

    companion object {
        const val PREFS_NAME = "review_buddy_preferences"
        const val MAX_HISTORY = 100

        private const val KEY_HISTORY = "prediction_history"
    }

    private fun preferences() =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Pure function: trim to max history, newest first. */
    fun trimToLimit(items: List<HistoryItem>): List<HistoryItem> {
        return items
            .sortedByDescending { it.timestamp }
            .take(MAX_HISTORY)
    }

    /** Pure function: merge new items with existing, keep max, newest first. */
    fun mergeAndTrim(
        newItems: List<HistoryItem>,
        existing: List<HistoryItem>
    ): List<HistoryItem> {
        return trimToLimit(newItems + existing)
    }

    fun load(): List<HistoryItem> {
        val raw = preferences().getString(KEY_HISTORY, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            val items = ArrayList<HistoryItem>()
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                items.add(itemFromJson(obj))
            }
            trimToLimit(items)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun add(item: HistoryItem) {
        save(mergeAndTrim(listOf(item), load()))
    }

    fun remove(item: HistoryItem) {
        val updated = load().filterNot {
            it.timestamp == item.timestamp && it.review == item.review && it.label == item.label
        }
        save(updated)
    }

    private fun save(items: List<HistoryItem>) {
        val array = JSONArray()
        trimToLimit(items).forEach { item ->
            array.put(itemToJson(item))
        }
        preferences().edit { putString(KEY_HISTORY, array.toString()) }
    }

    fun clear() {
        preferences().edit { remove(KEY_HISTORY) }
    }

    private fun itemToJson(item: HistoryItem): JSONObject = JSONObject().apply {
        put("review", item.review)
        put("label", item.label)
        put("confidence", item.confidence.toDouble())
        put("timestamp", item.timestamp)
    }

    private fun itemFromJson(obj: JSONObject): HistoryItem = HistoryItem(
        review = obj.optString("review", ""),
        label = obj.optString("label", ""),
        confidence = obj.optDouble("confidence", 0.0).toFloat(),
        timestamp = obj.optLong("timestamp", 0L)
    )
}
