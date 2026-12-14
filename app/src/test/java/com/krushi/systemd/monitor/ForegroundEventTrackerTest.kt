package com.krushi.systemd.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundEventTrackerTest {

    @Test
    fun tracksForegroundTransitionsAndSkipsAttributionWhileOverlayCoversScreen() {
        val tracker = ForegroundEventTracker()

        // First poll discovers already-open Instagram without back-crediting duration before service start
        val initial = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.instagram.android",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 950L
                )
            ),
            nowMs = 1_000L,
            attributeElapsed = true
        )
        assertEquals("com.instagram.android", initial.currentPackage)
        assertTrue(initial.attributionDeltasMs.isEmpty())

        // Poll at 2_000L with switch from Instagram -> YouTube at 1_600L
        val step1 = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.google.android.youtube",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 1_600L
                )
            ),
            nowMs = 2_000L,
            attributeElapsed = true
        )
        assertEquals("com.google.android.youtube", step1.currentPackage)
        assertEquals(600L, step1.attributionDeltasMs["com.instagram.android"])
        assertEquals(400L, step1.attributionDeltasMs["com.google.android.youtube"])

        // When lock overlay is shown (attributeElapsed = false), tracker moves cursor forward cleanly with 0 usage added
        val overlayCovered = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.sec.launcher",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 2_800L
                )
            ),
            nowMs = 3_000L,
            attributeElapsed = false
        )
        assertEquals("com.sec.launcher", overlayCovered.currentPackage)
        assertTrue(overlayCovered.attributionDeltasMs.isEmpty())

        // Pausing launcher clears active foreground cleanly
        val paused = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.sec.launcher",
                    type = ForegroundEventType.ACTIVITY_PAUSED,
                    timestampMs = 3_200L
                )
            ),
            nowMs = 3_500L,
            attributeElapsed = true
        )
        assertNull(paused.currentPackage)
        assertEquals(200L, paused.attributionDeltasMs["com.sec.launcher"])

        // Overlapping query repeating old events plus catching a delayed new event deduplicates cleanly
        val overlap = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.sec.launcher",
                    type = ForegroundEventType.ACTIVITY_PAUSED,
                    timestampMs = 3_200L
                ),
                ForegroundEventRecord(
                    packageName = "com.instagram.android",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 3_490L
                )
            ),
            nowMs = 3_750L,
            attributeElapsed = true,
            overlapRetentionCutoffMs = 2_000L
        )
        assertEquals("com.instagram.android", overlap.currentPackage)
        assertEquals(250L, overlap.attributionDeltasMs["com.instagram.android"])
    }

    @Test
    fun quickResumeAndPauseInSamePollStillEmitsEntryTriggerWithClassName() {
        val tracker = ForegroundEventTracker()

        // Establish initial launcher foreground
        tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.bbk.launcher2",
                    className = "com.bbk.launcher2.Launcher",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 1_000L
                )
            ),
            nowMs = 1_050L,
            attributeElapsed = true
        )

        // Blocked app opens and closes inside a single 75ms poll window before returning to Launcher
        val fastPoll = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.instagram.android",
                    className = "com.instagram.mainactivity.InstagramMainActivity",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 1_070L
                ),
                ForegroundEventRecord(
                    packageName = "com.instagram.android",
                    className = "com.instagram.mainactivity.InstagramMainActivity",
                    type = ForegroundEventType.ACTIVITY_PAUSED,
                    timestampMs = 1_100L
                ),
                ForegroundEventRecord(
                    packageName = "com.bbk.launcher2",
                    className = "com.bbk.launcher2.Launcher",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 1_110L
                )
            ),
            nowMs = 1_125L,
            attributeElapsed = true
        )

        assertEquals("com.bbk.launcher2", fastPoll.currentPackage)
        assertEquals(
            listOf("com.instagram.android", "com.bbk.launcher2"),
            fastPoll.newlyResumedEntries.map { it.packageName }
        )
        assertEquals(
            "com.instagram.mainactivity.InstagramMainActivity",
            fastPoll.newlyResumedEntries.first().className
        )

        // Overlapping duplicate poll must NOT emit a duplicate entry event for Instagram
        val dupPoll = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord(
                    packageName = "com.instagram.android",
                    className = "com.instagram.mainactivity.InstagramMainActivity",
                    type = ForegroundEventType.ACTIVITY_RESUMED,
                    timestampMs = 1_070L
                )
            ),
            nowMs = 1_200L,
            attributeElapsed = true,
            overlapRetentionCutoffMs = 900L
        )
        assertTrue(dupPoll.newlyResumedEntries.isEmpty())
    }
}
