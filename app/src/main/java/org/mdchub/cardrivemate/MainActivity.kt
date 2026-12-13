package org.mdchub.cardrivemate

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DevicePreferences
import org.mdchub.cardrivemate.feature.home.BridgeHomeScreen
import org.mdchub.cardrivemate.feature.onboarding.OnboardingScreen
import org.mdchub.cardrivemate.service.CarBridgeService
import org.mdchub.cardrivemate.ui.theme.CarDriveMateTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val preferences = remember { DevicePreferences(applicationContext) }
            val settings by preferences.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )
            val bridgeStatus by BridgeRuntimeHub.status.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()

            CarDriveMateTheme {
                val safeModifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()

                if (!settings.onboardingComplete) {
                    OnboardingScreen(
                        settings = settings,
                        onSelectRole = { role ->
                            scope.launch { preferences.setRole(role) }
                        },
                        onCompleteOnboarding = {
                            scope.launch { preferences.setOnboardingComplete(true) }
                        },
                        modifier = safeModifier
                    )
                } else {
                    BridgeHomeScreen(
                        settings = settings,
                        bridgeStatus = bridgeStatus,
                        onStartBridge = {
                            CarBridgeService.startBridge(applicationContext)
                        },
                        onStopBridge = {
                            CarBridgeService.stopBridge(applicationContext)
                        },
                        onSendTestPing = {
                            CarBridgeService.sendTestPing(applicationContext)
                        },
                        onTransportPrefSelected = { pref ->
                            scope.launch {
                                preferences.setTransportPreference(pref)
                                if (bridgeStatus.isServiceRunning) {
                                    CarBridgeService.startBridge(applicationContext)
                                }
                            }
                        },
                        onSelectPairedBluetooth = { device ->
                            scope.launch {
                                preferences.setPairedBluetoothDevice(device.name, device.address)
                                if (bridgeStatus.isServiceRunning) {
                                    CarBridgeService.startBridge(applicationContext)
                                }
                            }
                        },
                        onSaveManualHostIp = { ip ->
                            scope.launch {
                                preferences.setManualHostIp(ip)
                                if (bridgeStatus.isServiceRunning) {
                                    CarBridgeService.startBridge(applicationContext)
                                }
                            }
                        },
                        onNavAppSelected = { app ->
                            scope.launch { preferences.setPreferredNavApp(app) }
                        },
                        onToggleGsmCalls = { enabled ->
                            scope.launch { preferences.setMirrorGsmCalls(enabled) }
                        },
                        onToggleWhatsappCalls = { enabled ->
                            scope.launch { preferences.setMirrorWhatsappCalls(enabled) }
                        },
                        onToggleMockGps = { enabled ->
                            scope.launch { preferences.setMockGpsEnabled(enabled) }
                        },
                        onReopenWizard = {
                            if (bridgeStatus.isServiceRunning) {
                                CarBridgeService.stopBridge(applicationContext)
                            }
                            scope.launch { preferences.setOnboardingComplete(false) }
                        },
                        modifier = safeModifier
                    )
                }
            }
        }
    }
}
