package com.trio.customerreview

import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AND-01.10: Activity utama mencapai RESUMED dan layar awal ter-render tanpa exception.
 *
 * Menggunakan Robolectric untuk meluncurkan MainActivity nyata dan memverifikasi
 * lifecycle serta rendering awal.
 */
@RunWith(RobolectricTestRunner::class)
// SDK 34 aman untuk Robolectric 4.18; MainActivity target 36 tetap kompatibel.
@Config(sdk = [34])
class MainActivityLaunchTest {

    @Test
    fun audit_AND_01_10_activityUtamaCapaiResumedDanLayarAwalRender() {
        // Luncurkan Activity via ActivityScenario (Robolectric backend).
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        scenario.onActivity { activity ->
            // Verifikasi lifecycle mencapai RESUMED.
            assertEquals(
                "MainActivity harus mencapai state RESUMED",
                Lifecycle.State.RESUMED,
                activity.lifecycle.currentState
            )

            // Verifikasi layar awal ter-render: root content memiliki child (ComposeView).
            val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content)
            assertTrue(
                "Root content harus punya child view (Compose rendering berhasil)",
                contentRoot.childCount > 0
            )
        }

        scenario.close()
    }
}
