package org.mdchub.cardrivemate.feature.onboarding

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import org.mdchub.cardrivemate.BuildConfig
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import org.mdchub.cardrivemate.feature.calls.CarDriveNotificationListener

enum class PermissionActionType {
    RUNTIME_PERMISSIONS,
    BACKGROUND_LOCATION_SETTINGS,
    BATTERY_OPTIMIZATION,
    NOTIFICATION_LISTENER_SETTINGS,
    OVERLAY_SETTINGS,
    DEVELOPER_MOCK_LOCATION_SETTINGS,
    HONOR_APP_LAUNCH_GUIDE
}

data class PermissionRequirement(
    val id: String,
    val title: String,
    val description: String,
    val isGranted: Boolean,
    val isRequired: Boolean = true,
    val actionType: PermissionActionType,
    val runtimePermissions: List<String> = emptyList()
)

object PermissionChecker {

    fun requirementsForRole(
        context: Context,
        role: DeviceRole,
        mockGpsEnabled: Boolean = BuildConfig.MOCK_LOCATION_ENABLED
    ): List<PermissionRequirement> {
        if (role == DeviceRole.UNSET) return emptyList()

        val items = mutableListOf<PermissionRequirement>()

        // 1. Fine & Coarse Location (both roles need GNSS)
        val fineGranted = hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        items += PermissionRequirement(
            id = "location_fine",
            title = "Precise GPS Location",
            description = if (role == DeviceRole.HAND_PHONE) {
                "Reads Snapdragon multi-GNSS coordinates from Honor X7."
            } else {
                "Samples local GNSS & IMU sensors on ZmBIZI Z2 for dual-GPS fusion."
            },
            isGranted = fineGranted,
            actionType = PermissionActionType.RUNTIME_PERMISSIONS,
            runtimePermissions = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )

        // 2. Background Location (two-step runtime flow on Android 10/11+; optional with Foreground Service)
        val bgGranted = hasPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        items += PermissionRequirement(
            id = "location_background",
            title = "Allow Location All the Time",
            description = "Optional: 'While using the app' already works while CarDrive service is running. Tap Grant to request 'Allow all the time' if supported.",
            isGranted = bgGranted,
            isRequired = false,
            actionType = PermissionActionType.BACKGROUND_LOCATION_SETTINGS,
            runtimePermissions = listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        )

        // 3. Bluetooth Runtime Permissions (API 31+; auto-granted at install on Android 11)
        val btPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            emptyList()
        }
        val btGranted = btPermissions.all { hasPermission(context, it) }
        items += PermissionRequirement(
            id = "bluetooth",
            title = "Bluetooth Fallback Link",
            description = "Maintains backup telemetry & call bridge if Wi-Fi hotspot disconnects.",
            isGranted = btGranted,
            actionType = PermissionActionType.RUNTIME_PERMISSIONS,
            runtimePermissions = btPermissions
        )

        // 4. Post Notifications (API 33+; auto-granted on Android 11)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            items += PermissionRequirement(
                id = "notifications_post",
                title = "Foreground Service Status Notification",
                description = "Required by Android 13+ to keep background sync service alive.",
                isGranted = hasPermission(context, Manifest.permission.POST_NOTIFICATIONS),
                actionType = PermissionActionType.RUNTIME_PERMISSIONS,
                runtimePermissions = listOf(Manifest.permission.POST_NOTIFICATIONS)
            )
        }

        // 5. Battery Optimization Exemption (Critical for Magic UI 4.2 & Helio P60)
        items += PermissionRequirement(
            id = "battery_ignore",
            title = "Unrestricted Battery Usage",
            description = "Prevents OS from killing the bridge during long drives.",
            isGranted = isIgnoringBatteryOptimizations(context),
            actionType = PermissionActionType.BATTERY_OPTIMIZATION
        )

        if (role == DeviceRole.HAND_PHONE) {
            val callPermissions = listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.READ_CONTACTS
            )
            items += PermissionRequirement(
                id = "gsm_calls_contacts",
                title = "GSM Calls & Contacts Lookup",
                description = "Resolves incoming caller names locally on Honor X7 (no contacts synced).",
                isGranted = callPermissions.all { hasPermission(context, it) },
                actionType = PermissionActionType.RUNTIME_PERMISSIONS,
                runtimePermissions = callPermissions
            )

            items += PermissionRequirement(
                id = "whatsapp_notif_listener",
                title = "WhatsApp Call Notification Access",
                description = "Detects incoming WhatsApp / Business calls to mirror caller name to Car Phone.",
                isGranted = isNotificationListenerEnabled(context),
                isRequired = false,
                actionType = PermissionActionType.NOTIFICATION_LISTENER_SETTINGS
            )

            items += PermissionRequirement(
                id = "honor_magic_ui_battery",
                title = "Honor Magic UI App Launch (Recommended)",
                description = "In Honor Settings -> Battery -> App launch, set CarDrive Mate to Manual (Allow all 3 toggles).",
                isGranted = true, // Advisory manual OEM step
                isRequired = false,
                actionType = PermissionActionType.HONOR_APP_LAUNCH_GUIDE
            )
        }

        if (role == DeviceRole.CAR_DISPLAY) {
            items += PermissionRequirement(
                id = "overlay_window",
                title = "Display Over Other Apps",
                description = "Shows non-blocking Caller Name banner above Google Maps / Waze / 2GIS.",
                isGranted = Settings.canDrawOverlays(context),
                actionType = PermissionActionType.OVERLAY_SETTINGS
            )

            items += PermissionRequirement(
                id = "car_notif_listener",
                title = "Notification Access (Remote Exit Maps)",
                description = "Optional: lets Honor X7's Stop Car Navigation button cleanly exit active Google Maps route.",
                isGranted = isNotificationListenerEnabled(context),
                isRequired = false,
                actionType = PermissionActionType.NOTIFICATION_LISTENER_SETTINGS
            )

            if (BuildConfig.MOCK_LOCATION_ENABLED && mockGpsEnabled) {
                items += PermissionRequirement(
                    id = "mock_location_app",
                    title = "Select Mock Location App (ZmBIZI Z2)",
                    description = "In Developer options -> Select mock location app -> pick CarDrive Mate so Maps/Waze receive Honor X7 GPS. Verify your banking apps afterwards.",
                    isGranted = isMockLocationAssigned(context),
                    isRequired = false,
                    actionType = PermissionActionType.DEVELOPER_MOCK_LOCATION_SETTINGS
                )
            }
        }

        return items
    }

    fun hasAllRequired(requirements: List<PermissionRequirement>): Boolean =
        requirements.filter { it.isRequired }.all { it.isGranted }

    fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasBluetoothConnect(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            hasPermission(context, Manifest.permission.BLUETOOTH_CONNECT)

    fun hasBluetoothScan(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            hasPermission(context, Manifest.permission.BLUETOOTH_SCAN)

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        val target = ComponentName(context, CarDriveNotificationListener::class.java).flattenToString()
        return flat.split(':').any { it.equals(target, ignoreCase = true) }
    }

    fun isMockLocationAssigned(context: Context): Boolean {
        if (!BuildConfig.MOCK_LOCATION_ENABLED) return false
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            val mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_MOCK_LOCATION,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Throwable) {
            false
        }
    }

    fun buildAppSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }

    @SuppressLint("BatteryLife")
    fun buildBatteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun buildOverlaySettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )

    fun buildNotificationListenerIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    fun buildDeveloperSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)

    fun buildHonorBatteryIntentCandidates(): List<Intent> = listOf(
        Intent().apply {
            component = ComponentName(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"
            )
        },
        Intent().apply {
            component = ComponentName(
                "com.hihonor.systemmanager",
                "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
        },
        Intent().apply {
            component = ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"
            )
        },
        Intent().apply {
            component = ComponentName(
                "com.huawei.systemmanager",
                "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
            )
        },
        Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
        Intent(Settings.ACTION_SETTINGS)
    )
}
