package org.mdchub.cardrivemate.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.mdchub.cardrivemate.MainActivity
import org.mdchub.cardrivemate.R
import org.mdchub.cardrivemate.core.fusion.FusionCoordinator
import org.mdchub.cardrivemate.core.transport.BridgeConnectionState
import org.mdchub.cardrivemate.core.transport.BridgeController
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub
import org.mdchub.cardrivemate.core.transport.BridgeStatus
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DevicePreferences
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import org.mdchub.cardrivemate.feature.calls.CallEventDispatcher
import org.mdchub.cardrivemate.feature.calls.CallOverlayManager
import org.mdchub.cardrivemate.feature.calls.CallRuntimeHub
import org.mdchub.cardrivemate.feature.calls.GsmCallReceiver
import org.mdchub.cardrivemate.feature.calls.WhatsappCallMonitor
import org.mdchub.cardrivemate.feature.navigation.CarNavLauncher
import org.mdchub.cardrivemate.feature.navigation.NavRuntimeHub
import org.mdchub.cardrivemate.feature.onboarding.PermissionChecker

class CarBridgeService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var preferences: DevicePreferences
    private lateinit var controller: BridgeController
    private lateinit var fusionCoordinator: FusionCoordinator
    private lateinit var callOverlayManager: CallOverlayManager
    private var navJobs: MutableList<Job> = mutableListOf()
    private var callFeatureJobs: MutableList<Job> = mutableListOf()
    private var testCallJob: Job? = null
    private var gsmCallReceiver: GsmCallReceiver? = null
    @Volatile
    private var currentSettingsSnapshot: AppSettings = AppSettings()
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        preferences = DevicePreferences(applicationContext)
        controller = BridgeController(
            context = applicationContext,
            scope = serviceScope,
            onStatusNotificationUpdate = { status ->
                updateNotification(status)
            }
        )
        fusionCoordinator = FusionCoordinator(
            context = applicationContext,
            scope = serviceScope
        )
        callOverlayManager = CallOverlayManager(
            context = applicationContext,
            scope = serviceScope
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseLocks()
                stopNavJobs()
                stopCallListeners()
                fusionCoordinator.stop()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                serviceScope.launch {
                    withTimeoutOrNull(800L) {
                        controller.stop()
                    }
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_TEST_PING -> {
                controller.sendTestPing()
                return START_STICKY
            }
            ACTION_TEST_CALL -> {
                runTestCallSimulation()
                return START_STICKY
            }
            ACTION_SYNC_MOCK_GPS -> {
                val enabled = intent.getBooleanExtra(EXTRA_MOCK_GPS_ENABLED, false)
                fusionCoordinator.setMockGpsEnabled(enabled)
                return START_STICKY
            }
            else -> {
                startInForeground()
                acquireLocks()
                serviceScope.launch {
                    val settings = preferences.settingsFlow.first()
                    controller.start(settings)
                    fusionCoordinator.start(settings)
                    startNavHandoffListeners(settings.role)
                    startCallListeners(settings)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseLocks()
        stopNavJobs()
        stopCallListeners()
        fusionCoordinator.stop()
        kotlinx.coroutines.runBlocking {
            withTimeoutOrNull(800L) {
                controller.stop()
            }
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startNavHandoffListeners(role: DeviceRole) {
        stopNavJobs()
        if (role == DeviceRole.CAR_DISPLAY) {
            navJobs += serviceScope.launch {
                BridgeRuntimeHub.incomingPackets
                    .filterIsInstance<BridgePacket.NavDestination>()
                    .collect { dest ->
                        val navApp = preferences.settingsFlow.first().preferredNavApp
                        CarNavLauncher.launch(applicationContext, dest, navApp)
                    }
            }
            navJobs += serviceScope.launch {
                BridgeRuntimeHub.incomingPackets
                    .filterIsInstance<BridgePacket.NavControl>()
                    .collect { ctrl ->
                        if (ctrl.action == "STOP") {
                            CarNavLauncher.stopNavigation(applicationContext)
                        }
                    }
            }
        } else if (role == DeviceRole.HAND_PHONE) {
            navJobs += serviceScope.launch {
                BridgeRuntimeHub.status.collect { status ->
                    if (status.connectionState == BridgeConnectionState.CONNECTED) {
                        val pending = NavRuntimeHub.state.value.pendingPacket
                        if (pending != null && BridgeRuntimeHub.sendPacket(pending)) {
                            NavRuntimeHub.update {
                                it.copy(
                                    lastStatusText = "Sent queued destination: ${pending.label}",
                                    pendingPacket = null
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun stopNavJobs() {
        navJobs.forEach { it.cancel() }
        navJobs.clear()
    }

    private fun startCallListeners(initialSettings: AppSettings) {
        stopCallListeners()
        currentSettingsSnapshot = initialSettings

        callFeatureJobs += serviceScope.launch {
            preferences.settingsFlow.collect { latest ->
                currentSettingsSnapshot = latest
                WhatsappCallMonitor.setEnabled(
                    latest.role == DeviceRole.HAND_PHONE && latest.mirrorWhatsappCalls
                )
                if (latest.role == DeviceRole.HAND_PHONE &&
                    !latest.mirrorGsmCalls &&
                    !latest.mirrorWhatsappCalls
                ) {
                    CallEventDispatcher.reset()
                }
            }
        }

        if (initialSettings.role == DeviceRole.HAND_PHONE) {
            WhatsappCallMonitor.setEnabled(initialSettings.mirrorWhatsappCalls)
            val receiver = GsmCallReceiver {
                currentSettingsSnapshot.role == DeviceRole.HAND_PHONE &&
                    currentSettingsSnapshot.mirrorGsmCalls
            }
            receiver.register(applicationContext)
            gsmCallReceiver = receiver
        } else if (initialSettings.role == DeviceRole.CAR_DISPLAY) {
            WhatsappCallMonitor.setEnabled(false)
            callFeatureJobs += serviceScope.launch {
                BridgeRuntimeHub.incomingPackets
                    .filterIsInstance<BridgePacket.CallEvent>()
                    .collect { event ->
                        val settings = currentSettingsSnapshot
                        val isGsm = event.source.startsWith("GSM", ignoreCase = true)
                        val allowed = if (isGsm) {
                            settings.mirrorGsmCalls
                        } else {
                            settings.mirrorWhatsappCalls
                        }
                        if (allowed || event.state == "ENDED") {
                            callOverlayManager.handleCallEvent(event)
                        }
                    }
            }
        }
    }

    private fun stopCallListeners() {
        testCallJob?.cancel()
        testCallJob = null
        callFeatureJobs.forEach { it.cancel() }
        callFeatureJobs.clear()
        gsmCallReceiver?.unregister(applicationContext)
        gsmCallReceiver = null
        WhatsappCallMonitor.setEnabled(false)
        CallEventDispatcher.reset()
        callOverlayManager.dismiss()
        CallRuntimeHub.update { it.copy(activeCall = null) }
    }

    private fun runTestCallSimulation() {
        testCallJob?.cancel()
        testCallJob = serviceScope.launch {
            val prefs = preferences.settingsFlow.first()
            val callId = "test-${System.currentTimeMillis()}"
            val ringing = BridgePacket.CallEvent(
                callId = callId,
                state = "RINGING",
                callerName = "Test Caller (Honor X7)",
                phoneNumber = "+971 55 161 8462",
                source = "GSM",
                epochMs = System.currentTimeMillis()
            )
            val active = ringing.copy(state = "ACTIVE", epochMs = System.currentTimeMillis())
            val ended = ringing.copy(state = "ENDED", epochMs = System.currentTimeMillis())

            fun emitTestEvent(event: BridgePacket.CallEvent) {
                if (prefs.role == DeviceRole.CAR_DISPLAY) {
                    callOverlayManager.handleCallEvent(event)
                } else {
                    val sent = BridgeRuntimeHub.sendPacket(event)
                    CallRuntimeHub.update {
                        it.copy(
                            activeCall = if (event.state == "ENDED") null else event,
                            lastStatusText = when (event.state) {
                                "RINGING" -> "Test Call -> ZmBIZI Z2" +
                                    if (sent) " (sent)" else " (Bridge offline)"
                                "ACTIVE" -> "Test Call Active -> ZmBIZI Z2"
                                else -> "Test Call Ended"
                            }
                        )
                    }
                }
            }

            emitTestEvent(ringing)
            delay(2500L)
            emitTestEvent(active)
            delay(3500L)
            emitTestEvent(ended)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground() {
        val notification = buildNotification(
            BridgeStatus(
                isServiceRunning = true,
                connectionState = BridgeConnectionState.DISCOVERING,
                statusMessage = "Starting CarDrive Bridge..."
            )
        )
        var serviceTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (PermissionChecker.hasPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)) {
            serviceTypes = serviceTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceTypes)
    }

    private fun updateNotification(status: BridgeStatus) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(status))
    }

    private fun buildNotification(status: BridgeStatus): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CarBridgeService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (status.connectionState) {
            BridgeConnectionState.CONNECTED -> {
                val rttPart = status.rttMs?.let { " • ${it}ms" } ?: ""
                "Connected (${status.activeTransport?.label ?: "Link"}$rttPart)"
            }
            else -> "CarDrive Bridge Active"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_bridge)
            .setContentTitle(title)
            .setContentText(status.statusMessage)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "CarDrive Bridge Service",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Maintains wireless connection between Honor X7 and ZmBIZI Z2"
        }
        manager.createNotificationChannel(channel)
    }

    private fun acquireLocks() {
        if (wifiLock?.isHeld != true) {
            val wifiManager = applicationContext.getSystemService(WifiManager::class.java)
            wifiLock = wifiManager?.createWifiLock(
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY,
                "CarDriveMate:BridgeWifiLock"
            )?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }
        }
        if (wakeLock?.isHeld != true) {
            val powerManager = applicationContext.getSystemService(PowerManager::class.java)
            wakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "CarDriveMate:BridgeCpuLock"
            )?.apply {
                setReferenceCounted(false)
                runCatching { acquire(12 * 60 * 60 * 1000L) }
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wifiLock = null
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    companion object {
        private const val CHANNEL_ID = "cardrive_bridge_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "org.mdchub.cardrivemate.action.START_BRIDGE"
        const val ACTION_STOP = "org.mdchub.cardrivemate.action.STOP_BRIDGE"
        const val ACTION_TEST_PING = "org.mdchub.cardrivemate.action.TEST_PING"
        const val ACTION_TEST_CALL = "org.mdchub.cardrivemate.action.TEST_CALL"
        const val ACTION_SYNC_MOCK_GPS = "org.mdchub.cardrivemate.action.SYNC_MOCK_GPS"
        const val EXTRA_MOCK_GPS_ENABLED = "extra_mock_gps_enabled"

        fun startBridge(context: Context) {
            val intent = Intent(context, CarBridgeService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopBridge(context: Context) {
            val intent = Intent(context, CarBridgeService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun sendTestPing(context: Context) {
            val intent = Intent(context, CarBridgeService::class.java).apply {
                action = ACTION_TEST_PING
            }
            context.startService(intent)
        }

        fun sendTestCall(context: Context) {
            val intent = Intent(context, CarBridgeService::class.java).apply {
                action = ACTION_TEST_CALL
            }
            context.startService(intent)
        }

        fun syncMockGps(context: Context, enabled: Boolean) {
            val intent = Intent(context, CarBridgeService::class.java).apply {
                action = ACTION_SYNC_MOCK_GPS
                putExtra(EXTRA_MOCK_GPS_ENABLED, enabled)
            }
            context.startService(intent)
        }
    }
}
