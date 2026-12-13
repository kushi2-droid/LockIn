package com.krushi.systemd.permissions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionChecklistStateTest {

    @Test
    fun onlyUsageAccessAndOverlayAreRequiredToContinue() {
        val requiredOnly = PermissionChecklistState(
            usageAccessGranted = true,
            overlayGranted = true,
            notificationsGranted = false,
            batteryExemptionGranted = false
        )
        assertTrue(requiredOnly.canContinue)
        assertFalse(requiredOnly.allRecommendedGranted)
        assertEquals(2, requiredOnly.requiredGrantedCount)
        assertEquals(0, requiredOnly.optionalGrantedCount)
    }

    @Test
    fun optionalPermissionsAloneDoNotAllowContinue() {
        val missingOverlay = PermissionChecklistState(
            usageAccessGranted = true,
            overlayGranted = false,
            notificationsGranted = true,
            batteryExemptionGranted = true
        )
        assertFalse(missingOverlay.canContinue)
        assertEquals(1, missingOverlay.requiredGrantedCount)
        assertEquals(2, missingOverlay.optionalGrantedCount)

        val missingUsage = PermissionChecklistState(
            usageAccessGranted = false,
            overlayGranted = true,
            notificationsGranted = true,
            batteryExemptionGranted = true
        )
        assertFalse(missingUsage.canContinue)
    }

    @Test
    fun allFourGrantedSetsAllRecommendedFlag() {
        val all = PermissionChecklistState(
            usageAccessGranted = true,
            overlayGranted = true,
            notificationsGranted = true,
            batteryExemptionGranted = true
        )
        assertTrue(all.canContinue)
        assertTrue(all.allRecommendedGranted)
    }
}
