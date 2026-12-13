package org.mdchub.cardrivemate.core.fusion

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub
import org.mdchub.cardrivemate.data.preferences.AppSettings
import org.mdchub.cardrivemate.data.preferences.DeviceRole
import java.util.concurrent.atomic.AtomicLong

class FusionCoordinator(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val engineLock = Any()
    private val fusionEngine = DualGpsFusionEngine()
    private val mockInjector: MockGpsInjector = MockGpsInjectorFactory.create(context)

    private var sampler: LocationSampler? = null
    private var incomingJob: Job? = null
    private var tickerJob: Job? = null

    private val localSentCounter = AtomicLong(0L)
    private val remoteReceivedCounter = AtomicLong(0L)
    private var currentRole: DeviceRole = DeviceRole.UNSET

    fun start(settings: AppSettings) {
        stop()
        currentRole = settings.role
        localSentCounter.set(0L)
        remoteReceivedCounter.set(0L)

        synchronized(engineLock) {
            fusionEngine.reset()
        }

        if (settings.role == DeviceRole.UNSET) return

        val isHandPhone = settings.role == DeviceRole.HAND_PHONE
        if (!isHandPhone) {
            mockInjector.setEnabled(settings.mockGpsEnabled)
        }

        val activeSampler = LocationSampler(
            context = context,
            useFusedProvider = isHandPhone,
            onSample = { sample ->
                if (isHandPhone) {
                    handleHandLocalSample(sample)
                } else {
                    handleCarLocalSample(sample)
                }
            }
        )
        sampler = activeSampler
        val started = activeSampler.start()

        FusionRuntimeHub.update {
            FusionUiState(
                isSamplingActive = started,
                mockBridgeStatus = if (isHandPhone) "Streaming Honor X7 GPS" else mockInjector.statusText
            )
        }

        if (!isHandPhone) {
            incomingJob = scope.launch(Dispatchers.IO) {
                BridgeRuntimeHub.incomingPackets
                    .filterIsInstance<BridgePacket.LocationFix>()
                    .collect { fix ->
                        handleRemoteHandFix(fix)
                    }
            }

            tickerJob = scope.launch(Dispatchers.Default) {
                while (isActive) {
                    delay(1000L)
                    val evaluated = synchronized(engineLock) {
                        fusionEngine.evaluate(System.currentTimeMillis())
                    }
                    publishCarResult(evaluated)
                }
            }
        }
    }

    fun setMockGpsEnabled(enabled: Boolean) {
        if (currentRole == DeviceRole.CAR_DISPLAY) {
            mockInjector.setEnabled(enabled)
            FusionRuntimeHub.update {
                it.copy(mockBridgeStatus = mockInjector.statusText)
            }
        }
    }

    fun stop() {
        incomingJob?.cancel()
        incomingJob = null
        tickerJob?.cancel()
        tickerJob = null
        sampler?.stop()
        sampler = null
        mockInjector.release()
        currentRole = DeviceRole.UNSET
        FusionRuntimeHub.update { FusionUiState() }
    }

    private fun handleHandLocalSample(sample: GpsSample) {
        val sent = BridgeRuntimeHub.sendPacket(
            BridgePacket.LocationFix(
                latitude = sample.latitude,
                longitude = sample.longitude,
                accuracyMeters = sample.accuracyMeters,
                speedMps = sample.speedMps,
                bearingDeg = sample.bearingDeg,
                altitudeMeters = sample.altitudeMeters,
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos(),
                epochMs = sample.epochMs,
                satellitesUsed = sample.satellitesUsed,
                avgSnr = sample.avgSnr
            )
        )
        val count = if (sent) localSentCounter.incrementAndGet() else localSentCounter.get()
        FusionRuntimeHub.update {
            it.copy(
                isSamplingActive = true,
                localFixesSent = count,
                mockBridgeStatus = if (sent) "Streaming Honor X7 GPS" else "Waiting for ZmBIZI Z2 link",
                result = FusionResult(
                    latitude = sample.latitude,
                    longitude = sample.longitude,
                    accuracyMeters = sample.accuracyMeters,
                    speedMps = sample.speedMps,
                    bearingDeg = sample.bearingDeg,
                    altitudeMeters = sample.altitudeMeters,
                    epochMs = sample.epochMs,
                    hasValidFix = true,
                    mode = FusionMode.HAND_PRIMARY,
                    handStatus = SourceHealth.ACTIVE,
                    carStatus = SourceHealth.UNAVAILABLE,
                    handAccuracyMeters = sample.accuracyMeters,
                    handSatellites = sample.satellitesUsed
                )
            )
        }
    }

    private fun handleCarLocalSample(sample: GpsSample) {
        val result = synchronized(engineLock) {
            fusionEngine.updateCarSample(sample, System.currentTimeMillis())
        }
        publishCarResult(result)
    }

    private fun handleRemoteHandFix(fix: BridgePacket.LocationFix) {
        val rxCount = remoteReceivedCounter.incrementAndGet()
        val offsetMs = BridgeRuntimeHub.status.value.clockOffsetMs ?: 0L
        val sample = GpsSample(
            latitude = fix.latitude,
            longitude = fix.longitude,
            accuracyMeters = fix.accuracyMeters,
            speedMps = fix.speedMps,
            bearingDeg = fix.bearingDeg,
            altitudeMeters = fix.altitudeMeters,
            epochMs = fix.epochMs,
            satellitesUsed = fix.satellitesUsed,
            avgSnr = fix.avgSnr
        )
        val result = synchronized(engineLock) {
            fusionEngine.updateHandSample(sample, offsetMs, System.currentTimeMillis())
        }
        publishCarResult(result, remoteFixes = rxCount)
    }

    private fun publishCarResult(
        result: FusionResult,
        remoteFixes: Long = remoteReceivedCounter.get()
    ) {
        mockInjector.inject(result)
        FusionRuntimeHub.update {
            it.copy(
                isSamplingActive = true,
                result = result,
                mockBridgeStatus = mockInjector.statusText,
                remoteFixesReceived = remoteFixes
            )
        }
    }
}
