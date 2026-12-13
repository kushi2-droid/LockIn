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
            events = listOf(ForegroundEventRecord("com.instagram.android", ForegroundEventType.ACTIVITY_RESUMED, 950L)),
            nowMs = 1_000L,
            attributeElapsed = true
        )
        assertEquals("com.instagram.android", initial.currentPackage)
        assertTrue(initial.attributionDeltasMs.isEmpty())

        // Poll at 2_000L with switch from Instagram -> YouTube at 1_600L
        val step1 = tracker.processEvents(
            events = listOf(ForegroundEventRecord("com.google.android.youtube", ForegroundEventType.ACTIVITY_RESUMED, 1_600L)),
            nowMs = 2_000L,
            attributeElapsed = true
        )
        assertEquals("com.google.android.youtube", step1.currentPackage)
        assertEquals(600L, step1.attributionDeltasMs["com.instagram.android"])
        assertEquals(400L, step1.attributionDeltasMs["com.google.android.youtube"])

        // When lock overlay is shown (attributeElapsed = false), tracker moves cursor forward cleanly with 0 usage added
        val overlayCovered = tracker.processEvents(
            events = listOf(ForegroundEventRecord("com.sec.launcher", ForegroundEventType.ACTIVITY_RESUMED, 2_800L)),
            nowMs = 3_000L,
            attributeElapsed = false
        )
        assertEquals("com.sec.launcher", overlayCovered.currentPackage)
        assertTrue(overlayCovered.attributionDeltasMs.isEmpty())

        // Pausing launcher clears active foreground cleanly
        val paused = tracker.processEvents(
            events = listOf(ForegroundEventRecord("com.sec.launcher", ForegroundEventType.ACTIVITY_PAUSED, 3_200L)),
            nowMs = 3_500L,
            attributeElapsed = true
        )
        assertNull(paused.currentPackage)
        assertEquals(200L, paused.attributionDeltasMs["com.sec.launcher"])

        // Overlapping query repeating old events plus catching a delayed new event deduplicates cleanly
        val overlap = tracker.processEvents(
            events = listOf(
                ForegroundEventRecord("com.sec.launcher", ForegroundEventType.ACTIVITY_PAUSED, 3_200L),
                ForegroundEventRecord("com.instagram.android", ForegroundEventType.ACTIVITY_RESUMED, 3_490L)
            ),
            nowMs = 3_750L,
            attributeElapsed = true,
            overlapRetentionCutoffMs = 2_000L
        )
        assertEquals("com.instagram.android", overlap.currentPackage)
        assertEquals(250L, overlap.attributionDeltasMs["com.instagram.android"])
    }
}
