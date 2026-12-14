package org.mdchub.cardrivemate.feature.home

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.mdchub.cardrivemate.BuildConfig
import org.mdchub.cardrivemate.core.fusion.FusionMode
import org.mdchub.cardrivemate.core.fusion.FusionUiState
import org.mdchub.cardrivemate.core.fusion.SourceHealth
import org.mdchub.cardrivemate.core.transport.BluetoothSppTransport
import org.mdchub.cardrivemate.core.transport.BridgeConnectionState
import org.mdchub.cardrivemate.core.transport.BridgeStatus
import org.mdchub.cardrivemate.core.transport.PairedBluetoothDevice
import org.mdchub.cardrivemate.core.transport.TransportPreference
import org.mdchub.cardrivemate.core.transport.TransportType
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import org.mdchub.cardrivemate.data.preferences.PreferredNavApp
import org.mdchub.cardrivemate.feature.calls.CallUiState
import org.mdchub.cardrivemate.feature.navigation.NavUiState
import org.mdchub.cardrivemate.feature.onboarding.PermissionChecker
import org.mdchub.cardrivemate.ui.theme.BrandColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BridgeHomeScreen(
    settings: AppSettings,
    bridgeStatus: BridgeStatus,
    fusionState: FusionUiState,
    navState: NavUiState,
    callState: CallUiState,
    onStartBridge: () -> Unit,
    onStopBridge: () -> Unit,
    onSendTestPing: () -> Unit,
    onTestCallBanner: () -> Unit,
    onSendDestination: (String) -> Unit,
    onStopCarNav: () -> Unit,
    onToggleAvoidTolls: (Boolean) -> Unit,
    onRelaunchLastNav: () -> Unit,
    onLaunchPreferredNav: () -> Unit,
    onTransportPrefSelected: (TransportPreference) -> Unit,
    onSelectPairedBluetooth: (PairedBluetoothDevice) -> Unit,
    onSaveManualHostIp: (String) -> Unit,
    onNavAppSelected: (PreferredNavApp) -> Unit,
    onToggleGsmCalls: (Boolean) -> Unit,
    onToggleWhatsappCalls: (Boolean) -> Unit,
    onToggleMockGps: (Boolean) -> Unit,
    onReopenWizard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val hasNotifAccess = remember(resumeTick) {
        PermissionChecker.isNotificationListenerEnabled(context)
    }
    val hasOverlayPerm = remember(resumeTick) {
        Settings.canDrawOverlays(context)
    }
    val hasGsmPerms = remember(resumeTick) {
        PermissionChecker.hasPermission(context, Manifest.permission.READ_PHONE_STATE) &&
            PermissionChecker.hasPermission(context, Manifest.permission.READ_CONTACTS)
    }
    var showBtDialog by remember { mutableStateOf(false) }
    var bondedDevices by remember { mutableStateOf<List<PairedBluetoothDevice>>(emptyList()) }
    var manualIpDraft by remember(settings.manualHostIp) { mutableStateOf(settings.manualHostIp) }
    var destinationInput by remember { mutableStateOf("") }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = BrandColors.Obsidian
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CARDRIVE MATE • PHASE 5 CALLS + NAV",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "${settings.role.deviceHint} — ${settings.role.title}",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = BuildConfig.FLAVOR_LABEL,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    OutlinedButton(
                        onClick = onReopenWizard,
                        border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = "Setup Wizard",
                            tint = BrandColors.Mint
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Wizard", color = BrandColors.TextPrimary)
                    }
                }
            }

            if (settings.role == DeviceRole.CAR_DISPLAY && !hasNotifAccess) {
                item {
                    PermissionReminderCard(
                        title = "Enable Auto-Exit Maps",
                        body = "Allow Notification Access on ZmBIZI Z2 so Stop Nav & Avoid Tolls work without the Google Maps Cancel countdown.",
                        onEnableClick = {
                            runCatching {
                                context.startActivity(
                                    PermissionChecker.buildNotificationListenerIntent()
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }
            }

            if (settings.role == DeviceRole.CAR_DISPLAY && !hasOverlayPerm) {
                item {
                    PermissionReminderCard(
                        title = "Allow Display Over Other Apps",
                        body = "Enable Overlay permission on ZmBIZI Z2 so incoming GSM & WhatsApp caller banners float above active Maps.",
                        onEnableClick = {
                            runCatching {
                                context.startActivity(
                                    PermissionChecker.buildOverlaySettingsIntent(context)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }
            }

            if (settings.role == DeviceRole.HAND_PHONE && settings.mirrorWhatsappCalls && !hasNotifAccess) {
                item {
                    PermissionReminderCard(
                        title = "Enable WhatsApp Call Mirroring",
                        body = "Allow Notification Access on Honor X7 so incoming WhatsApp & Business caller names appear on ZmBIZI Z2.",
                        onEnableClick = {
                            runCatching {
                                context.startActivity(
                                    PermissionChecker.buildNotificationListenerIntent()
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }
            }

            if (settings.role == DeviceRole.HAND_PHONE && settings.mirrorGsmCalls && !hasGsmPerms) {
                item {
                    PermissionReminderCard(
                        title = "Allow Phone & Contacts Access",
                        body = "Grant Phone and Contacts permissions on Honor X7 so SIM caller names show on ZmBIZI Z2.",
                        onEnableClick = {
                            runCatching {
                                context.startActivity(
                                    PermissionChecker.buildAppSettingsIntent(context)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }
            }

            // Live Bridge Connection Card
            item {
                val isConnected = bridgeStatus.connectionState == BridgeConnectionState.CONNECTED
                val accent = when (bridgeStatus.connectionState) {
                    BridgeConnectionState.CONNECTED -> BrandColors.Mint
                    BridgeConnectionState.ERROR -> BrandColors.CoralRed
                    BridgeConnectionState.IDLE -> BrandColors.BorderSubtle
                    else -> BrandColors.Amber
                }

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BrandColors.SlateElevated),
                    border = BorderStroke(1.5.dp, accent)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = if (isConnected) Icons.Rounded.Link else Icons.Rounded.LinkOff,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = bridgeStatus.connectionState.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = accent
                                    )
                                    Text(
                                        text = bridgeStatus.statusMessage,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                            }
                            if (bridgeStatus.activeTransport != null) {
                                Icon(
                                    imageVector = if (bridgeStatus.activeTransport == TransportType.WIFI_HOTSPOT) {
                                        Icons.Rounded.Wifi
                                    } else {
                                        Icons.Rounded.Bluetooth
                                    },
                                    contentDescription = null,
                                    tint = BrandColors.Mint
                                )
                            }
                        }

                        if (isConnected) {
                            val peerText = bridgeStatus.peerDeviceName.ifBlank { bridgeStatus.peerEndpoint }
                            val rttText = bridgeStatus.rttMs?.let { "${it} ms" } ?: "--"
                            val offsetText = bridgeStatus.clockOffsetMs?.let { "${it} ms" } ?: "--"
                            Text(
                                text = "Peer: $peerText  |  RTT: $rttText  |  Clock Δ: $offsetText",
                                style = MaterialTheme.typography.labelMedium,
                                color = BrandColors.TextPrimary
                            )
                            Text(
                                text = "Packets TX: ${bridgeStatus.txPackets}  •  RX: ${bridgeStatus.rxPackets}" +
                                    (bridgeStatus.lastTestPingRttMs?.let { "  •  Last Ping: ${it} ms" } ?: ""),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (bridgeStatus.isServiceRunning) onStopBridge() else onStartBridge()
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (bridgeStatus.isServiceRunning) BrandColors.CoralRed else BrandColors.Mint,
                                    contentColor = if (bridgeStatus.isServiceRunning) BrandColors.TextPrimary else BrandColors.Obsidian
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (bridgeStatus.isServiceRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (bridgeStatus.isServiceRunning) "Stop Bridge" else "Start Bridge",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = onSendTestPing,
                                enabled = isConnected,
                                border = BorderStroke(
                                    1.dp,
                                    if (isConnected) BrandColors.Mint else BrandColors.BorderSubtle
                                ),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "Test Ping",
                                    color = if (isConnected) BrandColors.Mint else BrandColors.TextMuted
                                )
                            }
                        }
                    }
                }
            }

            // Hand Phone Quick Destination Handoff Card (Honor X7 -> ZmBIZI Z2)
            if (settings.role == DeviceRole.HAND_PHONE) {
                val bridgeConnected = bridgeStatus.connectionState == BridgeConnectionState.CONNECTED
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
                        border = BorderStroke(1.dp, BrandColors.Mint)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Navigation,
                                    contentDescription = null,
                                    tint = BrandColors.Mint
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Car Navigation Control (ZmBIZI Z2)",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "In Google Maps / WhatsApp tap Share -> Send to CarDrive, or enter a place/link below:",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            OutlinedTextField(
                                value = destinationInput,
                                onValueChange = { destinationInput = it },
                                label = { Text("Place name, address, or Maps link") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            ToggleRow(
                                title = "Avoid Tolls (No FASTag / Salik)",
                                subtitle = "Toggle mid-trip to re-route Google Maps without toll roads",
                                checked = settings.avoidTolls,
                                onCheckedChange = onToggleAvoidTolls
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val query = destinationInput.trim()
                                        if (query.isNotEmpty()) {
                                            onSendDestination(query)
                                        }
                                    },
                                    enabled = destinationInput.isNotBlank(),
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = BrandColors.Mint,
                                        contentColor = BrandColors.Obsidian
                                    ),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Start Nav", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = onStopCarNav,
                                    enabled = bridgeConnected,
                                    border = BorderStroke(
                                        1.dp,
                                        if (bridgeConnected) BrandColors.CoralRed else BrandColors.BorderSubtle
                                    ),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "Stop Car Nav",
                                        color = if (bridgeConnected) BrandColors.CoralRed else BrandColors.TextMuted
                                    )
                                }
                            }
                            Text(
                                text = navState.lastStatusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = BrandColors.TextMuted
                            )
                        }
                    }
                }
            }

            // Dual-Phone GPS Accuracy & Fusion Telemetry Card
            item {
                val res = fusionState.result
                val fusionAccent = when (res.mode) {
                    FusionMode.FUSED_DUAL, FusionMode.HAND_PRIMARY, FusionMode.CAR_PRIMARY -> BrandColors.Mint
                    FusionMode.DEAD_RECKONING -> BrandColors.Amber
                    FusionMode.WAITING -> BrandColors.BorderSubtle
                }

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
                    border = BorderStroke(1.dp, fusionAccent)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "DUAL-GPS ACCURACY ENGINE",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                text = res.mode.label.uppercase(),
                                style = MaterialTheme.typography.labelMedium,
                                color = fusionAccent
                            )
                        }

                        if (res.hasValidFix) {
                            val speedKmh = (res.speedMps * 3.6f).toInt()
                            val coordText = String.format(java.util.Locale.US, "%.5f, %.5f", res.latitude, res.longitude)
                            val deltaText = res.disagreementMeters?.let { "Delta: ${it.toInt()}m" } ?: "Single lock"
                            Text(
                                text = "Output: ±${res.accuracyMeters.toInt()}m  |  $speedKmh km/h  |  $deltaText",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Coords: $coordText",
                                style = MaterialTheme.typography.labelMedium,
                                color = BrandColors.TextMuted
                            )
                        } else {
                            Text(
                                text = if (fusionState.isSamplingActive) {
                                    "Acquiring GNSS satellites..."
                                } else {
                                    "Tap Start Bridge above to begin GPS fusion"
                                },
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        val handAcc = res.handAccuracyMeters?.let { "±${it.toInt()}m" } ?: "--"
                        val carAcc = res.carAccuracyMeters?.let { "±${it.toInt()}m" } ?: "--"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SourceBadgeCard(
                                title = "Honor X7 (Hand)",
                                detail = "$handAcc • ${res.handSatellites} sats • ${res.handStatus.label}",
                                health = res.handStatus,
                                modifier = Modifier.weight(1f)
                            )
                            if (settings.role == DeviceRole.CAR_DISPLAY) {
                                SourceBadgeCard(
                                    title = "ZmBIZI Z2 (Car)",
                                    detail = "$carAcc • ${res.carSatellites} sats • ${res.carStatus.label}",
                                    health = res.carStatus,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Text(
                            text = if (settings.role == DeviceRole.HAND_PHONE) {
                                "${fusionState.mockBridgeStatus}  •  Fixes sent: ${fusionState.localFixesSent}"
                            } else {
                                "Mock GPS: ${fusionState.mockBridgeStatus}  •  Honor fixes RX: ${fusionState.remoteFixesReceived}"
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )

                        if (settings.role == DeviceRole.CAR_DISPLAY) {
                            OutlinedButton(
                                onClick = onLaunchPreferredNav,
                                modifier = Modifier.fillMaxWidth(),
                                border = BorderStroke(1.dp, BrandColors.Mint),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GpsFixed,
                                    contentDescription = null,
                                    tint = BrandColors.Mint
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Open ${settings.preferredNavApp.label} Now",
                                    color = BrandColors.Mint
                                )
                            }
                        }
                    }
                }
            }

            // Wireless Transport Configuration Card
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
                    border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Wireless Transport Mode",
                            style = MaterialTheme.typography.titleMedium
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TransportPreference.entries.forEach { pref ->
                                FilterChip(
                                    selected = settings.transportPreference == pref,
                                    onClick = { onTransportPrefSelected(pref) },
                                    label = { Text(pref.label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = BrandColors.Mint,
                                        selectedLabelColor = BrandColors.Obsidian
                                    )
                                )
                            }
                        }

                        if (settings.role == DeviceRole.HAND_PHONE) {
                            val ipList = bridgeStatus.localIps.joinToString(", ").ifBlank { "Turn ON Wi-Fi Hotspot (or connect Wi-Fi)" }
                            Text(
                                text = "Local IP(s): $ipList  •  TCP :49153  •  BT SPP Ready",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                text = "Step: Keep Honor X7 Wi-Fi Hotspot ON (or pair Bluetooth with ZmBIZI Z2) and tap Start Bridge.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else if (settings.role == DeviceRole.CAR_DISPLAY) {
                            Text(
                                text = "Hotspot Gateway IP: ${bridgeStatus.detectedGatewayIp ?: "Not on Wi-Fi yet"}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Bluetooth Fallback Device",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = if (settings.pairedBluetoothAddress.isNotBlank()) {
                                            "${settings.pairedBluetoothName} (${settings.pairedBluetoothAddress})"
                                        } else {
                                            "Not selected (pair Honor X7 in Android Bluetooth settings first)"
                                        },
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        bondedDevices = BluetoothSppTransport.listBondedDevices(context)
                                        showBtDialog = true
                                    },
                                    border = BorderStroke(1.dp, BrandColors.Mint)
                                ) {
                                    Text("Select", color = BrandColors.Mint)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = manualIpDraft,
                                    onValueChange = { manualIpDraft = it },
                                    label = { Text("Optional Manual Host IP") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { onSaveManualHostIp(manualIpDraft) },
                                    border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                                ) {
                                    Text("Save", color = BrandColors.TextPrimary)
                                }
                            }
                        }
                    }
                }
            }

            if (settings.role == DeviceRole.CAR_DISPLAY) {
                item {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
                        border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.GpsFixed,
                                    contentDescription = null,
                                    tint = BrandColors.Mint
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Car Navigation Preferences",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PreferredNavApp.entries.forEach { navApp ->
                                    FilterChip(
                                        selected = settings.preferredNavApp == navApp,
                                        onClick = { onNavAppSelected(navApp) },
                                        label = { Text(navApp.label) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = BrandColors.Mint,
                                            selectedLabelColor = BrandColors.Obsidian
                                        )
                                    )
                                }
                            }
                            if (BuildConfig.MOCK_LOCATION_ENABLED) {
                                ToggleRow(
                                    title = "Mock GPS Bridge (Google Maps / Waze)",
                                    subtitle = "Injects fused Honor X7 + Z2 GPS directly into Maps / Waze / 2GIS",
                                    checked = settings.mockGpsEnabled,
                                    onCheckedChange = onToggleMockGps
                                )
                            }
                            Text(
                                text = navState.lastStatusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = BrandColors.TextMuted
                            )
                            if (navState.lastDestinationLabel.isNotBlank()) {
                                OutlinedButton(
                                    onClick = onRelaunchLastNav,
                                    modifier = Modifier.fillMaxWidth(),
                                    border = BorderStroke(1.dp, BrandColors.BorderSubtle),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = "Re-launch: ${navState.lastDestinationLabel}",
                                        color = BrandColors.TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
                    border = BorderStroke(1.dp, BrandColors.BorderSubtle)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.PhoneInTalk,
                                contentDescription = null,
                                tint = BrandColors.Mint
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Incoming Call Mirroring (GSM + WhatsApp)",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        ToggleRow(
                            title = "GSM SIM Calls",
                            subtitle = "Resolves Honor X7 contact name locally -> shows banner on ZmBIZI Z2",
                            checked = settings.mirrorGsmCalls,
                            onCheckedChange = onToggleGsmCalls
                        )
                        ToggleRow(
                            title = "WhatsApp / Business Calls",
                            subtitle = "Detects incoming WhatsApp call alerts -> shows banner on ZmBIZI Z2",
                            checked = settings.mirrorWhatsappCalls,
                            onCheckedChange = onToggleWhatsappCalls
                        )
                        Text(
                            text = callState.lastStatusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = BrandColors.TextMuted
                        )
                        val canTestCall = (settings.role == DeviceRole.CAR_DISPLAY && bridgeStatus.isServiceRunning) ||
                            (settings.role == DeviceRole.HAND_PHONE && bridgeStatus.connectionState == BridgeConnectionState.CONNECTED)
                        OutlinedButton(
                            onClick = onTestCallBanner,
                            enabled = canTestCall,
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(
                                1.dp,
                                if (canTestCall) BrandColors.Mint else BrandColors.BorderSubtle
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = if (settings.role == DeviceRole.HAND_PHONE) {
                                    "Send Test Call to ZmBIZI Z2"
                                } else {
                                    "Preview Floating Caller Banner"
                                },
                                color = if (canTestCall) BrandColors.Mint else BrandColors.TextMuted
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBtDialog) {
        AlertDialog(
            onDismissRequest = { showBtDialog = false },
            containerColor = BrandColors.Slate,
            title = {
                Text(
                    text = "Select Paired Honor X7",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                if (bondedDevices.isEmpty()) {
                    Text(
                        text = "No paired Bluetooth devices found. Pair Honor X7 and ZmBIZI Z2 in Android Bluetooth Settings first.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        bondedDevices.forEach { device ->
                            OutlinedButton(
                                onClick = {
                                    onSelectPairedBluetooth(device)
                                    showBtDialog = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                                border = BorderStroke(
                                    1.dp,
                                    if (device.address == settings.pairedBluetoothAddress) {
                                        BrandColors.Mint
                                    } else {
                                        BrandColors.BorderSubtle
                                    }
                                )
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(device.name, color = BrandColors.TextPrimary)
                                    Text(device.address, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                ) {
                    Text("BT Settings", color = BrandColors.Mint)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBtDialog = false }) {
                    Text("Close", color = BrandColors.TextMuted)
                }
            }
        )
    }
}

@Composable
private fun PermissionReminderCard(
    title: String,
    body: String,
    onEnableClick: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.Slate),
        border = BorderStroke(1.5.dp, BrandColors.Amber)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = BrandColors.Amber
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onEnableClick,
                border = BorderStroke(1.dp, BrandColors.Amber)
            ) {
                Text("Enable", color = BrandColors.Amber)
            }
        }
    }
}

@Composable
private fun SourceBadgeCard(
    title: String,
    detail: String,
    health: SourceHealth,
    modifier: Modifier = Modifier
) {
    val border = when (health) {
        SourceHealth.ACTIVE -> BrandColors.Mint
        SourceHealth.QUARANTINED -> BrandColors.CoralRed
        SourceHealth.STALE -> BrandColors.Amber
        SourceHealth.UNAVAILABLE -> BrandColors.BorderSubtle
    }
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = BrandColors.SlateElevated),
        border = BorderStroke(1.dp, border)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(text = detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = BrandColors.Obsidian,
                checkedTrackColor = BrandColors.Mint
            )
        )
    }
}
