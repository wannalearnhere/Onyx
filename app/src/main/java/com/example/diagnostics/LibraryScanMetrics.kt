package com.example.diagnostics

import android.os.SystemClock
import android.util.Log

/**
 * Privacy-safe timings for local library scans.
 *
 * Only a caller-supplied trigger label, the elapsed time and the number of scanned items are
 * recorded. File names, folder names, URIs and full paths are never logged, stored or forwarded.
 *
 * The last sample is kept in memory so a future diagnostics screen can surface startup cost
 * without adding a persistence dependency.
 */
object LibraryScanMetrics {

    data class Sample(
        val trigger: String,
        val durationMs: Long,
        val itemCount: Int,
        val completedAtElapsedMs: Long
    )

    @Volatile
    var lastSample: Sample? = null
        private set

    /** Marks the start of a scan. Pass the returned value to [record]. */
    fun begin(): Long = SystemClock.elapsedRealtime()

    /**
     * Records a completed scan.
     *
     * @param trigger short static label such as `refresh` or `media_store`; sanitised so no
     *   caller can accidentally leak free-form text into logs.
     */
    fun record(trigger: String, startedAtElapsedMs: Long, itemCount: Int): Sample {
        val completedAt = SystemClock.elapsedRealtime()
        val sample = Sample(
            trigger = sanitizeTrigger(trigger),
            durationMs = (completedAt - startedAtElapsedMs).coerceAtLeast(0L),
            itemCount = itemCount.coerceAtLeast(0),
            completedAtElapsedMs = completedAt
        )
        lastSample = sample
        // Log.i (not Log.d) so the sample is visible in release logcat without log.tag tuning.
        Log.i(
            TAG,
            "scan trigger=${sample.trigger} durationMs=${sample.durationMs} " +
                "itemCount=${sample.itemCount}"
        )
        return sample
    }

    private fun sanitizeTrigger(trigger: String): String {
        val sanitized = trigger
            .filter { it.isLetterOrDigit() || it == '_' }
            .take(MAX_TRIGGER_LENGTH)
        return sanitized.ifEmpty { "unknown" }
    }

    private const val TAG = "OnyxScanMetrics"
    private const val MAX_TRIGGER_LENGTH = 32
}
