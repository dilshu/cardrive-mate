package org.mdchub.cardrivemate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import org.mdchub.cardrivemate.data.preferences.PreferredNavApp
import org.mdchub.cardrivemate.feature.onboarding.PermissionActionType
import org.mdchub.cardrivemate.feature.onboarding.PermissionChecker
import org.mdchub.cardrivemate.feature.onboarding.PermissionRequirement

class Phase1ConfigTest {

    @Test
    fun `default settings enable GSM and WhatsApp call mirroring`() {
        val defaults = AppSettings()
        assertEquals(DeviceRole.UNSET, defaults.role)
        assertEquals(PreferredNavApp.GOOGLE_MAPS, defaults.preferredNavApp)
        assertTrue(defaults.mirrorGsmCalls)
        assertTrue(defaults.mirrorWhatsappCalls)
    }

    @Test
    fun `hasAllRequired ignores optional permissions when required ones pass`() {
        val items = listOf(
            PermissionRequirement(
                id = "req_1",
                title = "Required",
                description = "Must be granted",
                isGranted = true,
                isRequired = true,
                actionType = PermissionActionType.RUNTIME_PERMISSIONS
            ),
            PermissionRequirement(
                id = "opt_1",
                title = "Optional",
                description = "Can stay pending",
                isGranted = false,
                isRequired = false,
                actionType = PermissionActionType.NOTIFICATION_LISTENER_SETTINGS
            )
        )
        assertTrue(PermissionChecker.hasAllRequired(items))

        val missingRequired = items + PermissionRequirement(
            id = "req_2",
            title = "Missing Required",
            description = "Not yet granted",
            isGranted = false,
            isRequired = true,
            actionType = PermissionActionType.OVERLAY_SETTINGS
        )
        assertFalse(PermissionChecker.hasAllRequired(missingRequired))
    }

    @Test
    fun `optional background location does not block wizard completion`() {
        val items = listOf(
            PermissionRequirement(
                id = "location_fine",
                title = "Precise GPS Location",
                description = "Granted",
                isGranted = true,
                isRequired = true,
                actionType = PermissionActionType.RUNTIME_PERMISSIONS
            ),
            PermissionRequirement(
                id = "location_background",
                title = "Allow Location All the Time",
                description = "Optional",
                isGranted = false,
                isRequired = false,
                actionType = PermissionActionType.BACKGROUND_LOCATION_SETTINGS
            )
        )
        assertTrue(PermissionChecker.hasAllRequired(items))
    }
}
