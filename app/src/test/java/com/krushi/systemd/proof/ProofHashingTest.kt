package com.krushi.systemd.proof

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ProofHashingTest {

    @Test
    fun sha256HexProducesDeterministicDigest() {
        val a = ProofHashing.sha256Hex("lockin-notes-page-1".toByteArray())
        val b = ProofHashing.sha256Hex("lockin-notes-page-1".toByteArray())
        val c = ProofHashing.sha256Hex("lockin-notes-page-2".toByteArray())

        assertEquals(64, a.length)
        assertEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun dHashDetectsNearIdenticalAndRejectsDistinctPatterns() {
        val gradient = IntArray(9 * 8) { idx ->
            val x = idx % 9
            val y = idx / 9
            220 - x * 20 - y * 4
        }
        val baseHash = ProofHashing.computeDHashFromLuma(gradient)

        val slightlyShifted = gradient.clone().apply {
            this[0] = this[0] - 2
            this[10] = this[10] + 1
        }
        val similarHash = ProofHashing.computeDHashFromLuma(slightlyShifted)
        assertTrue(ProofHashing.hammingDistance(baseHash, similarHash) <= 8)
        assertTrue(ProofHashing.isNearDuplicatePhoto(similarHash, listOf(baseHash)))

        val reversed = IntArray(9 * 8) { idx ->
            val x = idx % 9
            x * 25
        }
        val distinctHash = ProofHashing.computeDHashFromLuma(reversed)
        assertTrue(ProofHashing.hammingDistance(baseHash, distinctHash) > 8)
        assertFalse(ProofHashing.isNearDuplicatePhoto(distinctHash, listOf(baseHash)))
    }

    @Test
    fun pdfTimestampRuleEnforcesSessionWindowAndTodayFallback() {
        val zone = ZoneId.of("UTC")
        val nowMs = 1_765_620_000_000L // 2025-12-13T10:00:00Z
        val sessionStart = nowMs - 600_000L // 10 min ago

        assertNotNull(
            ProofTimestampRules.validatePdfModifiedEpochMs(
                lastModifiedEpochMs = null,
                activeSessionStartEpochMs = sessionStart,
                nowEpochMs = nowMs,
                zoneId = zone
            )
        )
        assertNotNull(
            ProofTimestampRules.validatePdfModifiedEpochMs(
                lastModifiedEpochMs = sessionStart - 5_000L,
                activeSessionStartEpochMs = sessionStart,
                nowEpochMs = nowMs,
                zoneId = zone
            )
        )
        assertNull(
            ProofTimestampRules.validatePdfModifiedEpochMs(
                lastModifiedEpochMs = sessionStart + 120_000L,
                activeSessionStartEpochMs = sessionStart,
                nowEpochMs = nowMs,
                zoneId = zone
            )
        )

        // Standalone outside session: yesterday rejected, earlier today accepted
        val yesterdayMs = nowMs - 24 * 60 * 60_000L
        assertNotNull(
            ProofTimestampRules.validatePdfModifiedEpochMs(
                lastModifiedEpochMs = yesterdayMs,
                activeSessionStartEpochMs = null,
                nowEpochMs = nowMs,
                zoneId = zone
            )
        )
        assertNull(
            ProofTimestampRules.validatePdfModifiedEpochMs(
                lastModifiedEpochMs = nowMs - 30 * 60_000L,
                activeSessionStartEpochMs = null,
                nowEpochMs = nowMs,
                zoneId = zone
            )
        )
    }
}
