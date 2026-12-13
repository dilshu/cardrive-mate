package org.mdchub.cardrivemate

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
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
import org.mdchub.cardrivemate.core.fusion.FusionRuntimeHub
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DevicePreferences
import org.mdchub.cardrivemate.data.preferences.PreferredNavApp
import org.mdchub.cardrivemate.feature.home.BridgeHomeScreen
import org.mdchub.cardrivemate.feature.navigation.CarNavLauncher
import org.mdchub.cardrivemate.feature.navigation.NavHandoffDispatcher
import org.mdchub.cardrivemate.feature.navigation.NavRuntimeHub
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
            val fusionState by FusionRuntimeHub.state.collectAsStateWithLifecycle()
            val navState by NavRuntimeHub.state.collectAsStateWithLifecycle()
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
                        fusionState = fusionState,
                        navState = navState,
                        onStartBridge = {
                            CarBridgeService.startBridge(applicationContext)
                        },
                        onStopBridge = {
                            CarBridgeService.stopBridge(applicationContext)
                        },
                        onSendTestPing = {
                            CarBridgeService.sendTestPing(applicationContext)
                        },
                        onSendDestination = { rawQuery ->
                            scope.launch {
                                sendDestinationToCar(rawQuery)
                            }
                        },
                        onRelaunchLastNav = {
                            val currentNav = NavRuntimeHub.state.value
                            if (currentNav.lastDestinationLabel.isNotBlank()) {
                                CarNavLauncher.launch(
                                    applicationContext,
                                    BridgePacket.NavDestination(
                                        latitude = currentNav.lastLatitude,
                                        longitude = currentNav.lastLongitude,
                                        label = currentNav.lastDestinationLabel,
                                        autoStart = true
                                    ),
                                    settings.preferredNavApp
                                )
                            }
                        },
                        onLaunchPreferredNav = {
                            launchPreferredNavApp(settings.preferredNavApp)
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
                            scope.launch {
                                preferences.setMockGpsEnabled(enabled)
                                if (bridgeStatus.isServiceRunning) {
                                    CarBridgeService.syncMockGps(applicationContext, enabled)
                                }
                            }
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

    private suspend fun sendDestinationToCar(rawQuery: String) {
        val outcome = NavHandoffDispatcher.resolveAndSend(rawQuery) ?: return
        Toast.makeText(
            this,
            if (outcome.sentImmediately) {
                "Sent to ZmBIZI Z2: ${outcome.label}"
            } else {
                "Bridge offline — queued ${outcome.label}"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun launchPreferredNavApp(navApp: PreferredNavApp) {
        val launchIntent = packageManager.getLaunchIntentForPackage(navApp.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(launchIntent) }
        } else {
            val storeIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=${navApp.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(storeIntent) }
        }
    }
}
