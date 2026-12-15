package com.example.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibraryScanMetricsTest {

    @Test
    fun `record stores only a sanitised trigger, duration and count`() {
        val startedAtElapsedMs = LibraryScanMetrics.begin() - 5_000L
        val sample = LibraryScanMetrics.record(
            trigger = "/storage/emulated/0/Movies/secret.mkv",
            startedAtElapsedMs = startedAtElapsedMs,
            itemCount = -4
        )

        // Path separators and extensions must never survive into the recorded trigger.
        assertFalse(sample.trigger.contains('/'))
        assertFalse(sample.trigger.contains('.'))
        assertTrue(sample.trigger.isNotEmpty())
        assertTrue(sample.durationMs >= 5_000L)
        assertEquals(0, sample.itemCount)
        assertEquals(sample, LibraryScanMetrics.lastSample)
    }
}
