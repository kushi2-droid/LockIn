package com.krushi.systemd.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class EightSegmentBarTest {

    @Test
    fun designSpecExample_0930LeftOf2500Shows5Filled() {
        val totalSeconds = 25 * 60L
        val remainingSeconds = 9 * 60L + 30L
        val elapsedSeconds = totalSeconds - remainingSeconds
        assertEquals(5, calculateFilledSegments(elapsed = elapsedSeconds, total = totalSeconds))
    }

    @Test
    fun boundaryValuesClampToZeroThroughEight() {
        assertEquals(0, calculateFilledSegments(elapsed = 0L, total = 100L))
        assertEquals(0, calculateFilledSegments(elapsed = -5L, total = 100L))
        assertEquals(0, calculateFilledSegments(elapsed = 50L, total = 0L))
        assertEquals(8, calculateFilledSegments(elapsed = 100L, total = 100L))
        assertEquals(8, calculateFilledSegments(elapsed = 150L, total = 100L))
    }

    @Test
    fun halfProgressRoundsToFourSegments() {
        assertEquals(4, calculateFilledSegments(elapsed = 50L, total = 100L))
    }
}
