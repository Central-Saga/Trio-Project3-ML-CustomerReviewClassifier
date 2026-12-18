package com.trio.customerreview

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trio.customerreview.data.HistoryStore
import com.trio.customerreview.domain.HistoryItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryStoreInstrumentedTest {

    private lateinit var context: Context
    private lateinit var store: HistoryStore
    private var originalHistory: List<HistoryItem> = emptyList()

    @Before
    fun setUp() {
        context = InstrumentationRegistry
            .getInstrumentation()
            .targetContext

        store = HistoryStore(context)

        // Simpan riwayat asli agar bisa dipulihkan.
        originalHistory = store.load()
        store.clear()
    }

    @After
    fun tearDown() {
        // Pulihkan riwayat asli setelah tes selesai.
        store.clear()
        originalHistory.asReversed().forEach { item ->
            store.add(item)
        }
    }

    @Test
    fun addAndLoad_preservesAllPredictionFields() {
        val expected = HistoryItem(
            review = "Produk bagus dan pengiriman cepat",
            label = "POSITIF",
            confidence = 0.998f,
            timestamp = 1_700_000_000_000L
        )

        store.add(expected)

        val actual = store.load().firstOrNull()

        assertTrue("Riwayat harus berisi satu item", actual != null)
        val stored = requireNotNull(actual) { "Riwayat harus berisi satu item" }
        assertEquals(expected.review, stored.review)
        assertEquals(expected.label, stored.label)
        assertEquals(expected.confidence, stored.confidence, 0.0001f)
        assertEquals(expected.timestamp, stored.timestamp)
    }

    @Test
    fun load_returnsNewestEntriesFirst() {
        val oldest = HistoryItem(
            review = "Ulasan lama",
            label = "NEGATIF",
            confidence = 0.80f,
            timestamp = 100L
        )

        val newest = HistoryItem(
            review = "Ulasan terbaru",
            label = "POSITIF",
            confidence = 0.95f,
            timestamp = 300L
        )

        val middle = HistoryItem(
            review = "Ulasan tengah",
            label = "POSITIF",
            confidence = 0.90f,
            timestamp = 200L
        )

        store.add(oldest)
        store.add(newest)
        store.add(middle)

        val result = store.load()

        assertEquals(3, result.size)
        assertEquals(300L, result[0].timestamp)
        assertEquals(200L, result[1].timestamp)
        assertEquals(100L, result[2].timestamp)
    }

    @Test
    fun remove_deletesOnlyMatchingEntry() {
        val first = HistoryItem(
            review = "Produk bagus",
            label = "POSITIF",
            confidence = 0.95f,
            timestamp = 100L
        )

        val second = HistoryItem(
            review = "Produk rusak",
            label = "NEGATIF",
            confidence = 0.98f,
            timestamp = 200L
        )

        store.add(first)
        store.add(second)
        store.remove(second)

        val result = store.load()

        assertEquals(1, result.size)
        assertEquals(first.review, result[0].review)
        assertEquals(first.label, result[0].label)
        assertEquals(first.timestamp, result[0].timestamp)
    }

    @Test
    fun clear_removesAllEntries() {
        store.add(
            HistoryItem(
                review = "Ulasan positif",
                label = "POSITIF",
                confidence = 0.95f,
                timestamp = 100L
            )
        )

        store.add(
            HistoryItem(
                review = "Ulasan negatif",
                label = "NEGATIF",
                confidence = 0.97f,
                timestamp = 200L
            )
        )

        store.clear()

        assertTrue(store.load().isEmpty())
    }

    @Test
    fun add_keepsAtMost100NewestEntries() {
        for (index in 1..110) {
            store.add(
                HistoryItem(
                    review = "Ulasan ke-$index",
                    label = if (index % 2 == 0) {
                        "POSITIF"
                    } else {
                        "NEGATIF"
                    },
                    confidence = 0.90f,
                    timestamp = index.toLong()
                )
            )
        }

        val result = store.load()

        assertEquals(100, result.size)
        assertEquals(110L, result.first().timestamp)
        assertEquals(11L, result.last().timestamp)
    }
}
