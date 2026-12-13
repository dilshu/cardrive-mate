package org.mdchub.cardrivemate.core.fusion

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import org.mdchub.cardrivemate.feature.onboarding.PermissionChecker
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Samples GNSS location and satellite quality metrics.
 * - Hand Phone (useFusedProvider = true): uses Google FusedLocationProviderClient for multi-GNSS + sensor lock.
 * - Car Display Phone (useFusedProvider = false): uses raw hardware LocationManager.GPS_PROVIDER and
 *   discards mock locations so MockGpsInjector never feeds back into the fusion engine.
 */
class LocationSampler(
    private val context: Context,
    private val useFusedProvider: Boolean,
    private val onSample: (GpsSample) -> Unit
) {
    private val locationManager = context.getSystemService(LocationManager::class.java)
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    private val satellitesUsed = AtomicInteger(0)
    private val avgSnrRef = AtomicReference(0f)
    private var isStarted = false

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            var snrSum = 0f
            val total = status.satelliteCount
            for (i in 0 until total) {
                if (status.usedInFix(i)) {
                    used++
                    snrSum += status.getCn0DbHz(i)
                }
            }
            satellitesUsed.set(used)
            avgSnrRef.set(if (used > 0) snrSum / used else 0f)
        }
    }

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val loc = result.lastLocation ?: return
            emitIfValid(loc, rejectMock = false)
        }
    }

    private val rawGpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            emitIfValid(location, rejectMock = true)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) = Unit

        override fun onProviderDisabled(provider: String) = Unit
    }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (isStarted) return true
        if (!PermissionChecker.hasPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)) {
            return false
        }

        isStarted = true
        registerGnssStatus()

        if (useFusedProvider) {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateIntervalMillis(500L)
                .build()
            fusedClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
        } else {
            val lm = locationManager
            if (lm != null && lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    0f,
                    rawGpsListener,
                    Looper.getMainLooper()
                )
            }
        }
        return true
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        runCatching { locationManager?.unregisterGnssStatusCallback(gnssCallback) }
        runCatching { fusedClient.removeLocationUpdates(fusedCallback) }
        runCatching { locationManager?.removeUpdates(rawGpsListener) }
    }

    @SuppressLint("MissingPermission")
    private fun registerGnssStatus() {
        val lm = locationManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lm.registerGnssStatusCallback(ContextCompat.getMainExecutor(context), gnssCallback)
            } else {
                @Suppress("DEPRECATION")
                lm.registerGnssStatusCallback(gnssCallback, Handler(Looper.getMainLooper()))
            }
        }
    }

    private fun emitIfValid(location: Location, rejectMock: Boolean) {
        if (rejectMock && isMockLocation(location)) return
        val accuracy = if (location.hasAccuracy() && location.accuracy > 0f) location.accuracy else 25f
        val sample = GpsSample(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = accuracy,
            speedMps = if (location.hasSpeed()) location.speed else 0f,
            bearingDeg = if (location.hasBearing()) location.bearing else 0f,
            altitudeMeters = if (location.hasAltitude()) location.altitude else 0.0,
            epochMs = System.currentTimeMillis(),
            satellitesUsed = satellitesUsed.get(),
            avgSnr = avgSnrRef.get()
        )
        onSample(sample)
    }

    private fun isMockLocation(location: Location): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }
}
