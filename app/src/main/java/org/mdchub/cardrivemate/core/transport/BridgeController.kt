package org.mdchub.cardrivemate.core.transport

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

class BridgeController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onStatusNotificationUpdate: (BridgeStatus) -> Unit
) {
    private val sessionLock = Mutex()
    private var activeSession: StreamTransportSession? = null
    private var lastRxElapsedMs: Long = 0L
    private var lastClockSyncSentMs: Long = 0L
    private val clockSeq = AtomicLong(0L)
    private var workerJob: Job? = null

    fun start(settings: AppSettings) {
        stopSync()
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

        BridgeRuntimeHub.updateStatus {
            BridgeStatus(
                isServiceRunning = true,
                connectionState = if (settings.role == DeviceRole.HAND_PHONE) {
                    BridgeConnectionState.LISTENING
                } else {
                    BridgeConnectionState.DISCOVERING
                },
                localIps = WifiHotspotDiscovery.getLocalIpv4Addresses(),
                detectedGatewayIp = WifiHotspotDiscovery.findWifiGatewayIp(context),
                statusMessage = if (settings.role == DeviceRole.HAND_PHONE) {
                    "Listening for Car Display Phone..."
                } else {
                    "Searching for Honor X7..."
                }
            )
        }
        onStatusNotificationUpdate(BridgeRuntimeHub.status.value)

        workerJob = scope.launch(Dispatchers.IO) {
            when (settings.role) {
                DeviceRole.HAND_PHONE -> runHandPhoneServer(settings, deviceName)
                DeviceRole.CAR_DISPLAY -> runCarDisplayClient(settings, deviceName)
                DeviceRole.UNSET -> {
                    BridgeRuntimeHub.updateStatus {
                        it.copy(
                            connectionState = BridgeConnectionState.ERROR,
                            statusMessage = "Device role is not configured"
                        )
                    }
                }
            }
        }
    }

    suspend fun stop() {
        workerJob?.cancel()
        workerJob = null
        val existing = sessionLock.withLock {
            val old = activeSession
            activeSession = null
            BridgeRuntimeHub.setActiveSession(null)
            old
        }
        BridgeRuntimeHub.updateStatus {
            BridgeStatus(
                isServiceRunning = false,
                connectionState = BridgeConnectionState.IDLE,
                statusMessage = "Bridge stopped"
            )
        }
        existing?.close()
    }

    private fun stopSync() {
        workerJob?.cancel()
        workerJob = null
    }

    fun sendTestPing(): Boolean {
        val id = UUID.randomUUID().toString().take(8)
        return BridgeRuntimeHub.sendPacket(
            BridgePacket.TestPing(
                id = id,
                sentEpochMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun runHandPhoneServer(settings: AppSettings, deviceName: String) {
        val jobs = mutableListOf<Job>()
        val allowWifi = settings.transportPreference != TransportPreference.BLUETOOTH_ONLY
        val allowBt = settings.transportPreference != TransportPreference.WIFI_ONLY

        if (allowWifi) {
            jobs += WifiHotspotDiscovery.startDiscoveryResponder(scope) { deviceName }
            jobs += WifiTcpTransport.startServer(
                scope = scope,
                onClientConnected = { session ->
                    promoteSession(session, settings.role, deviceName)
                },
                onPacket = { packet -> handleIncomingPacket(packet) },
                onDisconnected = { lostSession, cause ->
                    handleSessionLost(lostSession, cause?.javaClass?.simpleName ?: "EOF")
                }
            )
        }

        if (allowBt) {
            jobs += BluetoothSppTransport.startServer(
                context = context,
                scope = scope,
                onClientConnected = { session ->
                    promoteSession(session, settings.role, deviceName)
                },
                onPacket = { packet -> handleIncomingPacket(packet) },
                onDisconnected = { lostSession, cause ->
                    handleSessionLost(lostSession, cause?.javaClass?.simpleName ?: "BT closed")
                }
            )
        }

        try {
            runKeepAliveLoop(settings.role)
        } finally {
            jobs.forEach { it.cancel() }
        }
    }

    private suspend fun runCarDisplayClient(settings: AppSettings, deviceName: String) {
        val keepAliveJob = scope.launch(Dispatchers.IO) {
            runKeepAliveLoop(settings.role)
        }
        var lastWifiUpgradeAttemptMs = 0L

        try {
            while (scope.isActive) {
                val localIps = WifiHotspotDiscovery.getLocalIpv4Addresses()
                val gatewayIp = WifiHotspotDiscovery.findWifiGatewayIp(context)
                BridgeRuntimeHub.updateStatus {
                    it.copy(
                        localIps = localIps,
                        detectedGatewayIp = gatewayIp
                    )
                }

                val current = sessionLock.withLock { activeSession }
                if (current == null) {
                    val connected = tryConnectClient(settings, deviceName, gatewayIp)
                    if (!connected) {
                        delay(2000L)
                    }
                } else {
                    // Upgrade from Bluetooth SPP to Wi-Fi Hotspot if Hotspot returns in AUTO mode
                    val now = SystemClock.elapsedRealtime()
                    if (
                        current.transportType == TransportType.BLUETOOTH_SPP &&
                        settings.transportPreference == TransportPreference.AUTO &&
                        now - lastWifiUpgradeAttemptMs > 10_000L
                    ) {
                        lastWifiUpgradeAttemptMs = now
                        val wifiTarget = resolveWifiTargets(settings, gatewayIp).firstOrNull()
                        if (wifiTarget != null) {
                            val wifiSession = WifiTcpTransport.connectClient(
                                hostIp = wifiTarget,
                                scope = scope,
                                onPacket = { packet -> handleIncomingPacket(packet) },
                                onDisconnected = { lostSession, cause ->
                                    handleSessionLost(lostSession, cause?.javaClass?.simpleName ?: "Wi-Fi closed")
                                }
                            )
                            if (wifiSession != null) {
                                promoteSession(wifiSession, settings.role, deviceName)
                            }
                        }
                    }
                    delay(2000L)
                }
            }
        } finally {
            keepAliveJob.cancel()
        }
    }

    private suspend fun tryConnectClient(
        settings: AppSettings,
        deviceName: String,
        gatewayIp: String?
    ): Boolean {
        val allowWifi = settings.transportPreference != TransportPreference.BLUETOOTH_ONLY
        val allowBt = settings.transportPreference != TransportPreference.WIFI_ONLY

        if (allowWifi) {
            val candidates = resolveWifiTargets(settings, gatewayIp)
            for (host in candidates) {
                BridgeRuntimeHub.updateStatus {
                    it.copy(
                        connectionState = BridgeConnectionState.CONNECTING,
                        statusMessage = "Connecting over Wi-Fi ($host)..."
                    )
                }
                onStatusNotificationUpdate(BridgeRuntimeHub.status.value)

                val session = WifiTcpTransport.connectClient(
                    hostIp = host,
                    scope = scope,
                    onPacket = { packet -> handleIncomingPacket(packet) },
                    onDisconnected = { lostSession, cause ->
                        handleSessionLost(lostSession, cause?.javaClass?.simpleName ?: "Wi-Fi closed")
                    }
                )
                if (session != null) {
                    promoteSession(session, settings.role, deviceName)
                    return true
                }
            }
        }

        if (allowBt && settings.pairedBluetoothAddress.isNotBlank()) {
            BridgeRuntimeHub.updateStatus {
                it.copy(
                    connectionState = BridgeConnectionState.CONNECTING,
                    statusMessage = "Trying Bluetooth (${settings.pairedBluetoothName.ifBlank { settings.pairedBluetoothAddress }})..."
                )
            }
            onStatusNotificationUpdate(BridgeRuntimeHub.status.value)

            val session = BluetoothSppTransport.connectClient(
                context = context,
                deviceAddress = settings.pairedBluetoothAddress,
                scope = scope,
                onPacket = { packet -> handleIncomingPacket(packet) },
                onDisconnected = { lostSession, cause ->
                    handleSessionLost(lostSession, cause?.javaClass?.simpleName ?: "BT closed")
                }
            )
            if (session != null) {
                promoteSession(session, settings.role, deviceName)
                return true
            }
        }

        BridgeRuntimeHub.updateStatus {
            it.copy(
                connectionState = BridgeConnectionState.DISCOVERING,
                statusMessage = buildWaitingMessage(settings, gatewayIp)
            )
        }
        onStatusNotificationUpdate(BridgeRuntimeHub.status.value)
        return false
    }

    private suspend fun resolveWifiTargets(
        settings: AppSettings,
        gatewayIp: String?
    ): List<String> {
        val targets = linkedSetOf<String>()
        if (settings.manualHostIp.isNotBlank()) {
            targets.add(settings.manualHostIp.trim())
        }
        if (!gatewayIp.isNullOrBlank()) {
            targets.add(gatewayIp)
        }
        if (WifiHotspotDiscovery.isWifiConnected(context)) {
            WifiHotspotDiscovery.discoverHostViaUdp(context)?.let { targets.add(it) }
        }
        return targets.toList()
    }

    private suspend fun promoteSession(
        newSession: StreamTransportSession,
        localRole: DeviceRole,
        deviceName: String
    ) {
        val previous = sessionLock.withLock {
            val old = activeSession
            activeSession = newSession
            BridgeRuntimeHub.setActiveSession(newSession)
            lastRxElapsedMs = SystemClock.elapsedRealtime()
            lastClockSyncSentMs = 0L
            old
        }

        newSession.start()
        previous?.close()

        BridgeRuntimeHub.updateStatus {
            it.copy(
                connectionState = BridgeConnectionState.CONNECTED,
                activeTransport = newSession.transportType,
                peerEndpoint = newSession.peerEndpoint,
                statusMessage = "Connected via ${newSession.transportType.label}"
            )
        }
        onStatusNotificationUpdate(BridgeRuntimeHub.status.value)

        BridgeRuntimeHub.sendPacket(
            BridgePacket.Handshake(
                deviceName = deviceName,
                roleName = localRole.name,
                sentEpochMs = System.currentTimeMillis()
            )
        )
        sendClockPing()
    }

    private suspend fun handleSessionLost(lostSession: StreamTransportSession, reason: String) {
        var didReset = false
        sessionLock.withLock {
            if (activeSession === lostSession) {
                activeSession = null
                BridgeRuntimeHub.setActiveSession(null)
                didReset = true
            }
        }
        if (didReset) {
            BridgeRuntimeHub.updateStatus {
                it.copy(
                    connectionState = BridgeConnectionState.DISCOVERING,
                    activeTransport = null,
                    peerEndpoint = "",
                    rttMs = null,
                    statusMessage = "Link dropped ($reason) — reconnecting..."
                )
            }
            onStatusNotificationUpdate(BridgeRuntimeHub.status.value)
        }
    }

    private suspend fun runKeepAliveLoop(role: DeviceRole) {
        while (scope.isActive) {
            delay(BridgeConstants.HEARTBEAT_INTERVAL_MS)
            val current = sessionLock.withLock { activeSession } ?: continue
            val nowElapsed = SystemClock.elapsedRealtime()
            if (nowElapsed - lastRxElapsedMs > BridgeConstants.HEARTBEAT_TIMEOUT_MS) {
                handleSessionLost(current, "Heartbeat timeout")
                current.close()
                continue
            }

            val (pct, charging) = readBatteryInfo()
            BridgeRuntimeHub.sendPacket(
                BridgePacket.Heartbeat(
                    sentEpochMs = System.currentTimeMillis(),
                    batteryPct = pct,
                    isCharging = charging
                )
            )

            if (nowElapsed - lastClockSyncSentMs >= BridgeConstants.CLOCK_SYNC_INTERVAL_MS) {
                sendClockPing()
            }

            if (role == DeviceRole.HAND_PHONE) {
                BridgeRuntimeHub.updateStatus {
                    it.copy(localIps = WifiHotspotDiscovery.getLocalIpv4Addresses())
                }
            }
        }
    }

    private fun sendClockPing() {
        lastClockSyncSentMs = SystemClock.elapsedRealtime()
        BridgeRuntimeHub.sendPacket(
            BridgePacket.ClockPing(
                seq = clockSeq.incrementAndGet(),
                t1ClientMs = System.currentTimeMillis()
            )
        )
    }

    private suspend fun handleIncomingPacket(packet: BridgePacket) {
        lastRxElapsedMs = SystemClock.elapsedRealtime()
        BridgeRuntimeHub.updateStatus { it.copy(rxPackets = it.rxPackets + 1) }

        when (packet) {
            is BridgePacket.Handshake -> {
                BridgeRuntimeHub.updateStatus {
                    it.copy(peerDeviceName = packet.deviceName)
                }
                onStatusNotificationUpdate(BridgeRuntimeHub.status.value)
            }
            is BridgePacket.ClockPing -> {
                val rxTime = System.currentTimeMillis()
                BridgeRuntimeHub.sendPacket(
                    BridgePacket.ClockPong(
                        seq = packet.seq,
                        t1ClientMs = packet.t1ClientMs,
                        t2ServerRxMs = rxTime,
                        t3ServerTxMs = System.currentTimeMillis()
                    )
                )
            }
            is BridgePacket.ClockPong -> {
                val t4 = System.currentTimeMillis()
                val sample = ClockSyncMath.computeOffsetAndRtt(
                    t1 = packet.t1ClientMs,
                    t2 = packet.t2ServerRxMs,
                    t3 = packet.t3ServerTxMs,
                    t4 = t4
                )
                BridgeRuntimeHub.updateStatus {
                    it.copy(
                        rttMs = sample.rttMs,
                        clockOffsetMs = sample.clockOffsetMs
                    )
                }
            }
            is BridgePacket.TestPing -> {
                BridgeRuntimeHub.sendPacket(
                    BridgePacket.TestPong(
                        id = packet.id,
                        originalSentMs = packet.sentEpochMs,
                        responderEpochMs = System.currentTimeMillis()
                    )
                )
            }
            is BridgePacket.TestPong -> {
                val roundTrip = (System.currentTimeMillis() - packet.originalSentMs).coerceAtLeast(0L)
                BridgeRuntimeHub.updateStatus {
                    it.copy(lastTestPingRttMs = roundTrip)
                }
            }
            is BridgePacket.Heartbeat -> Unit
            is BridgePacket.LocationFix,
            is BridgePacket.NavDestination,
            is BridgePacket.NavControl,
            is BridgePacket.CallEvent -> {
                BridgeRuntimeHub.emitIncoming(packet)
            }
        }
    }

    private fun readBatteryInfo(): Pair<Int, Boolean> {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    private fun buildWaitingMessage(settings: AppSettings, gatewayIp: String?): String = when {
        settings.transportPreference == TransportPreference.WIFI_ONLY && gatewayIp.isNullOrBlank() ->
            "Waiting for Honor X7 Wi-Fi Hotspot..."
        settings.transportPreference == TransportPreference.BLUETOOTH_ONLY &&
            settings.pairedBluetoothAddress.isBlank() ->
            "Select paired Honor X7 Bluetooth device below"
        else -> "Searching for Honor X7 (Wi-Fi / Bluetooth)..."
    }
}
