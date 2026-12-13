package com.krushi.systemd.monitor

enum class ForegroundEventType {
    ACTIVITY_RESUMED,
    ACTIVITY_PAUSED
}

data class ForegroundEventRecord(
    val packageName: String,
    val type: ForegroundEventType,
    val timestampMs: Long
)

data class ForegroundPollResult(
    val currentPackage: String?,
    val attributionDeltasMs: Map<String, Long>
)

/**
 * Pure timestamp-ordered state machine that tracks the active foreground package and attributes
 * elapsed foreground durations from [ACTIVITY_RESUMED] and [ACTIVITY_PAUSED] usage events.
 */
class ForegroundEventTracker {
    var currentForegroundPackage: String? = null
        private set

    var lastTickEpochMs: Long = 0L
        private set

    private val seenRecentEvents = LinkedHashSet<ForegroundEventRecord>()

    fun reset() {
        currentForegroundPackage = null
        lastTickEpochMs = 0L
        seenRecentEvents.clear()
    }

    /**
     * Advances the tracker to [nowMs], deduplicating overlapping event queries so delayed
     * [UsageStatsManager] event flushes are still caught once without double counting.
     */
    fun processEvents(
        events: List<ForegroundEventRecord>,
        nowMs: Long,
        attributeElapsed: Boolean,
        overlapRetentionCutoffMs: Long = (lastTickEpochMs - 5_000L).coerceAtLeast(0L)
    ): ForegroundPollResult {
        seenRecentEvents.removeAll { it.timestampMs < overlapRetentionCutoffMs }

        val unseen = events.filter { seenRecentEvents.add(it) }
        val sorted = if (unseen.size > 1) unseen.sortedBy { it.timestampMs } else unseen

        if (lastTickEpochMs <= 0L) {
            for (event in sorted) {
                applyTransition(event)
            }
            lastTickEpochMs = nowMs
            return ForegroundPollResult(
                currentPackage = currentForegroundPackage,
                attributionDeltasMs = emptyMap()
            )
        }

        if (nowMs < lastTickEpochMs) {
            lastTickEpochMs = nowMs
            for (event in sorted) {
                applyTransition(event)
            }
            return ForegroundPollResult(
                currentPackage = currentForegroundPackage,
                attributionDeltasMs = emptyMap()
            )
        }

        var cursor = lastTickEpochMs
        val deltas = LinkedHashMap<String, Long>()

        for (event in sorted) {
            val eventTime = event.timestampMs.coerceIn(cursor, nowMs)
            val prevPkg = currentForegroundPackage
            if (attributeElapsed && prevPkg != null && eventTime > cursor) {
                deltas[prevPkg] = (deltas[prevPkg] ?: 0L) + (eventTime - cursor)
            }
            cursor = eventTime
            applyTransition(event)
        }

        val trailingPkg = currentForegroundPackage
        if (attributeElapsed && trailingPkg != null && nowMs > cursor) {
            deltas[trailingPkg] = (deltas[trailingPkg] ?: 0L) + (nowMs - cursor)
        }

        lastTickEpochMs = nowMs
        return ForegroundPollResult(
            currentPackage = currentForegroundPackage,
            attributionDeltasMs = deltas
        )
    }

    private fun applyTransition(event: ForegroundEventRecord) {
        when (event.type) {
            ForegroundEventType.ACTIVITY_RESUMED -> {
                currentForegroundPackage = event.packageName
            }

            ForegroundEventType.ACTIVITY_PAUSED -> {
                if (currentForegroundPackage == event.packageName) {
                    currentForegroundPackage = null
                }
            }
        }
    }
}
