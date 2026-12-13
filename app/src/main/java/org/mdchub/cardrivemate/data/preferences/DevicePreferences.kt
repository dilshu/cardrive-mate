package org.mdchub.cardrivemate.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.mdchub.cardrivemate.BuildConfig
import org.mdchub.cardrivemate.core.transport.TransportPreference

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "cardrive_settings")

enum class DeviceRole(val title: String, val deviceHint: String, val subtitle: String) {
    UNSET(
        title = "Not Configured",
        deviceHint = "",
        subtitle = "Select device role to configure permissions"
    ),
    HAND_PHONE(
        title = "Hand Phone (Source)",
        deviceHint = "Honor X7",
        subtitle = "Shares GPS, navigation destinations, and GSM + WhatsApp call alerts"
    ),
    CAR_DISPLAY(
        title = "Car Display Phone (Dash)",
        deviceHint = "ZmBIZI Z2",
        subtitle = "Fuses GPS, launches Maps/Waze/2GIS, and displays incoming caller banner"
    )
}

enum class PreferredNavApp(val label: String, val packageName: String) {
    GOOGLE_MAPS("Google Maps", "com.google.android.apps.maps"),
    TWOGIS("2GIS (Offline)", "ru.dublgis.dgismobile"),
    WAZE("Waze", "com.waze")
}

data class AppSettings(
    val role: DeviceRole = DeviceRole.UNSET,
    val preferredNavApp: PreferredNavApp = PreferredNavApp.GOOGLE_MAPS,
    val mirrorGsmCalls: Boolean = true,
    val mirrorWhatsappCalls: Boolean = true,
    val mockGpsEnabled: Boolean = BuildConfig.MOCK_LOCATION_ENABLED,
    val onboardingComplete: Boolean = false,
    val transportPreference: TransportPreference = TransportPreference.AUTO,
    val pairedBluetoothName: String = "",
    val pairedBluetoothAddress: String = "",
    val manualHostIp: String = "",
    val avoidTolls: Boolean = false
)

class DevicePreferences(private val context: Context) {

    private object Keys {
        val ROLE = stringPreferencesKey("device_role")
        val NAV_APP = stringPreferencesKey("preferred_nav_app")
        val MIRROR_GSM = booleanPreferencesKey("mirror_gsm_calls")
        val MIRROR_WHATSAPP = booleanPreferencesKey("mirror_whatsapp_calls")
        val MOCK_GPS = booleanPreferencesKey("mock_gps_enabled")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val TRANSPORT_PREF = stringPreferencesKey("transport_preference")
        val BT_NAME = stringPreferencesKey("paired_bt_name")
        val BT_ADDRESS = stringPreferencesKey("paired_bt_address")
        val MANUAL_HOST_IP = stringPreferencesKey("manual_host_ip")
        val AVOID_TOLLS = booleanPreferencesKey("avoid_tolls")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            role = prefs[Keys.ROLE]?.let { runCatching { DeviceRole.valueOf(it) }.getOrNull() }
                ?: DeviceRole.UNSET,
            preferredNavApp = prefs[Keys.NAV_APP]?.let {
                runCatching { PreferredNavApp.valueOf(it) }.getOrNull()
            } ?: PreferredNavApp.GOOGLE_MAPS,
            mirrorGsmCalls = prefs[Keys.MIRROR_GSM] ?: true,
            mirrorWhatsappCalls = prefs[Keys.MIRROR_WHATSAPP] ?: true,
            mockGpsEnabled = (prefs[Keys.MOCK_GPS] ?: BuildConfig.MOCK_LOCATION_ENABLED) &&
                BuildConfig.MOCK_LOCATION_ENABLED,
            onboardingComplete = prefs[Keys.ONBOARDING_DONE] ?: false,
            transportPreference = prefs[Keys.TRANSPORT_PREF]?.let {
                runCatching { TransportPreference.valueOf(it) }.getOrNull()
            } ?: TransportPreference.AUTO,
            pairedBluetoothName = prefs[Keys.BT_NAME] ?: "",
            pairedBluetoothAddress = prefs[Keys.BT_ADDRESS] ?: "",
            manualHostIp = prefs[Keys.MANUAL_HOST_IP] ?: "",
            avoidTolls = prefs[Keys.AVOID_TOLLS] ?: false
        )
    }

    suspend fun setRole(role: DeviceRole) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ROLE] = role.name
        }
    }

    suspend fun setPreferredNavApp(app: PreferredNavApp) {
        context.dataStore.edit { prefs ->
            prefs[Keys.NAV_APP] = app.name
        }
    }

    suspend fun setMirrorGsmCalls(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MIRROR_GSM] = enabled
        }
    }

    suspend fun setMirrorWhatsappCalls(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MIRROR_WHATSAPP] = enabled
        }
    }

    suspend fun setMockGpsEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MOCK_GPS] = enabled && BuildConfig.MOCK_LOCATION_ENABLED
        }
    }

    suspend fun setOnboardingComplete(complete: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_DONE] = complete
        }
    }

    suspend fun setTransportPreference(preference: TransportPreference) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TRANSPORT_PREF] = preference.name
        }
    }

    suspend fun setPairedBluetoothDevice(name: String, address: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BT_NAME] = name
            prefs[Keys.BT_ADDRESS] = address
        }
    }

    suspend fun setManualHostIp(ip: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MANUAL_HOST_IP] = ip.trim()
        }
    }

    suspend fun setAvoidTolls(avoidTolls: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AVOID_TOLLS] = avoidTolls
        }
    }
}
