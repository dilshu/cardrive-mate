package org.mdchub.cardrivemate.core.fusion

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import org.mdchub.cardrivemate.feature.onboarding.PermissionChecker
import java.util.concurrent.atomic.AtomicBoolean

object MockGpsInjectorFactory {
    fun create(context: Context): MockGpsInjector = PlayServicesMockGpsInjector(context.applicationContext)
}

private class PlayServicesMockGpsInjector(
    private val context: Context
) : MockGpsInjector {

    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)
    private val mockModeActive = AtomicBoolean(false)
    private val mockModeEnabling = AtomicBoolean(false)
    private var desiredEnabled = false
    @Volatile
    private var pendingFirstResult: FusionResult? = null

    @Volatile
    override var statusText: String = "Standby"
        private set

    override fun setEnabled(enabled: Boolean) {
        desiredEnabled = enabled
        if (!enabled) {
            pendingFirstResult = null
            disableMockMode()
            statusText = "Mock GPS paused"
            return
        }
        ensureMockMode()
    }

    @SuppressLint("MissingPermission")
    override fun inject(result: FusionResult) {
        if (!desiredEnabled || !result.hasValidFix || result.mode == FusionMode.WAITING) return
        if (!ensureMockMode()) {
            pendingFirstResult = result
            return
        }

        val loc = Location(LocationManager.GPS_PROVIDER).apply {
            latitude = result.latitude
            longitude = result.longitude
            accuracy = result.accuracyMeters.coerceAtLeast(1.5f)
            speed = result.speedMps.coerceAtLeast(0f)
            bearing = result.bearingDeg
            altitude = result.altitudeMeters
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                bearingAccuracyDegrees = 5f
                speedAccuracyMetersPerSecond = 0.5f
                verticalAccuracyMeters = 5f
            }
        }

        fusedClient.setMockLocation(loc)
            .addOnSuccessListener {
                statusText = "Active -> Maps/Waze (±${result.accuracyMeters.toInt()}m)"
            }
            .addOnFailureListener { err ->
                mockModeActive.set(false)
                statusText = if (err is SecurityException) {
                    "Assign CarDrive Mate in Developer Options -> Mock location"
                } else {
                    "Mock error: ${err.message ?: "failed"}"
                }
            }
    }

    override fun release() {
        desiredEnabled = false
        pendingFirstResult = null
        disableMockMode()
        statusText = "Inactive"
    }

    @SuppressLint("MissingPermission")
    private fun ensureMockMode(): Boolean {
        if (mockModeActive.get()) return true
        if (!PermissionChecker.hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            statusText = "Missing Location permission"
            return false
        }
        if (!PermissionChecker.isMockLocationAssigned(context)) {
            statusText = "Select CarDrive Mate in Developer Options -> Mock location app"
            return false
        }
        if (!mockModeEnabling.compareAndSet(false, true)) return false

        try {
            fusedClient.setMockMode(true)
                .addOnSuccessListener {
                    mockModeActive.set(true)
                    mockModeEnabling.set(false)
                    statusText = "Mock mode ready — awaiting GPS lock"
                    pendingFirstResult?.let { pending ->
                        pendingFirstResult = null
                        inject(pending)
                    }
                }
                .addOnFailureListener { err ->
                    mockModeActive.set(false)
                    mockModeEnabling.set(false)
                    statusText = "Mock mode blocked: ${err.message ?: "check Developer Options"}"
                }
        } catch (se: SecurityException) {
            mockModeActive.set(false)
            mockModeEnabling.set(false)
            statusText = "Select CarDrive Mate in Developer Options -> Mock location app"
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private fun disableMockMode() {
        mockModeEnabling.set(false)
        if (!mockModeActive.getAndSet(false)) return
        runCatching { fusedClient.setMockMode(false) }
    }
}
