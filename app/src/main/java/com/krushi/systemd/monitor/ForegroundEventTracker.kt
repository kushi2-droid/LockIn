package com.krushi.systemd.monitor

enum class ForegroundEventType {
    ACTIVITY_RESUMED,
    ACTIVITY_PAUSED
}

data class ForegroundEventRecord(
    val packageName: String,
    val className: String? = null,
    val type: ForegroundEventType,
    val timestampMs: Long
)

data class ForegroundEntryEvent(
    val packageName: String,
    val className: String?,
    val timestampMs: Long
)

data class ForegroundPollResult(
    val currentPackage: String?,
    val currentClassName: String? = null,
    val attributionDeltasMs: Map<String, Long>,
    val newlyResumedEntries: List<ForegroundEntryEvent> = emptyList()
)

/**
 * Pure timestamp-ordered state machine that tracks every [ACTIVITY_RESUMED] and [ACTIVITY_PAUSED]
 * usage event so even rapid open-and-close transitions trigger entry checks alongside duration attribution.
 */
class ForegroundEventTracker {
    var currentForegroundPackage: String? = null
        private set

    var currentForegroundClass: String? = null
        private set

    var lastTickEpochMs: Long = 0L
        private set

    private val seenRecentEvents = LinkedHashSet<ForegroundEventRecord>()
    private val activeClasses = LinkedHashSet<String>()

    fun reset() {
        currentForegroundPackage = null
        currentForegroundClass = null
        lastTickEpochMs = 0L
        seenRecentEvents.clear()
        activeClasses.clear()
    }

    /**
     * Advances the tracker to [nowMs], deduplicating overlapping event queries so delayed
     * [UsageStatsManager] event flushes are caught once without double counting.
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
        val entries = ArrayList<ForegroundEntryEvent>()

        if (lastTickEpochMs <= 0L) {
            for (event in sorted) {
                if (event.type == ForegroundEventType.ACTIVITY_RESUMED) {
                    entries.add(ForegroundEntryEvent(event.packageName, event.className, event.timestampMs))
                }
                applyTransition(event)
            }
            lastTickEpochMs = nowMs
            return ForegroundPollResult(
                currentPackage = currentForegroundPackage,
                currentClassName = currentForegroundClass,
                attributionDeltasMs = emptyMap(),
                newlyResumedEntries = entries
            )
        }

        if (nowMs < lastTickEpochMs) {
            lastTickEpochMs = nowMs
            for (event in sorted) {
                if (event.type == ForegroundEventType.ACTIVITY_RESUMED) {
                    entries.add(ForegroundEntryEvent(event.packageName, event.className, event.timestampMs))
                }
                applyTransition(event)
            }
            return ForegroundPollResult(
                currentPackage = currentForegroundPackage,
                currentClassName = currentForegroundClass,
                attributionDeltasMs = emptyMap(),
                newlyResumedEntries = entries
            )
        }

        var cursor = lastTickEpochMs
        val deltas = LinkedHashMap<String, Long>()

        for (event in sorted) {
            if (event.type == ForegroundEventType.ACTIVITY_RESUMED) {
                entries.add(ForegroundEntryEvent(event.packageName, event.className, event.timestampMs))
            }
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
            currentClassName = currentForegroundClass,
            attributionDeltasMs = deltas,
            newlyResumedEntries = entries
        )
    }

    private fun applyTransition(event: ForegroundEventRecord) {
        when (event.type) {
            ForegroundEventType.ACTIVITY_RESUMED -> {
                if (currentForegroundPackage != event.packageName) {
                    activeClasses.clear()
                    currentForegroundPackage = event.packageName
                }
                activeClasses.add(event.className ?: "")
                currentForegroundClass = event.className
            }

            ForegroundEventType.ACTIVITY_PAUSED -> {
                if (currentForegroundPackage == event.packageName) {
                    if (event.className == null) {
                        activeClasses.clear()
                        currentForegroundPackage = null
                        currentForegroundClass = null
                    } else {
                        activeClasses.remove(event.className)
                        if (activeClasses.isEmpty()) {
                            currentForegroundPackage = null
                            currentForegroundClass = null
                        }
                    }
                }
            }
        }
    }
}
