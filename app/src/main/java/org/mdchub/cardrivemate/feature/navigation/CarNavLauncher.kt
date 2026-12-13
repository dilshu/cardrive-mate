package org.mdchub.cardrivemate.feature.navigation

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.data.preferences.PreferredNavApp

object CarNavLauncher {

    fun launch(
        context: Context,
        destination: BridgePacket.NavDestination,
        preferredNavApp: PreferredNavApp
    ): Boolean {
        wakeScreenBriefly(context)

        val primaryIntent = buildIntent(destination, preferredNavApp)
        val launchedPrimary = runCatching {
            context.startActivity(primaryIntent)
        }.isSuccess

        if (launchedPrimary) {
            NavRuntimeHub.update {
                it.copy(
                    lastDestinationLabel = destination.label,
                    lastLatitude = destination.latitude,
                    lastLongitude = destination.longitude,
                    lastUpdatedEpochMs = System.currentTimeMillis(),
                    lastStatusText = "Opened ${preferredNavApp.label}: ${destination.label}"
                )
            }
            return true
        }

        // Generic geo: fallback if preferred app isn't installed
        val fallbackUri = if (destination.hasCoordinates()) {
            val encodedLabel = Uri.encode(destination.label)
            Uri.parse("geo:${destination.latitude},${destination.longitude}?q=${destination.latitude},${destination.longitude}($encodedLabel)")
        } else {
            Uri.parse("geo:0,0?q=${Uri.encode(destination.label)}")
        }
        val fallbackIntent = Intent(Intent.ACTION_VIEW, fallbackUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val launchedFallback = runCatching {
            context.startActivity(fallbackIntent)
        }.isSuccess

        NavRuntimeHub.update {
            it.copy(
                lastDestinationLabel = destination.label,
                lastLatitude = destination.latitude,
                lastLongitude = destination.longitude,
                lastUpdatedEpochMs = System.currentTimeMillis(),
                lastStatusText = if (launchedFallback) {
                    "Opened fallback map: ${destination.label}"
                } else {
                    "No compatible navigation app found for ${destination.label}"
                }
            )
        }
        return launchedFallback
    }

    fun buildUriString(
        destination: BridgePacket.NavDestination,
        preferredNavApp: PreferredNavApp,
        encodeQuery: (String) -> String = { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    ): String {
        val hasCoords = destination.hasCoordinates()
        val lat = destination.latitude
        val lng = destination.longitude
        val encodedLabel = encodeQuery(destination.label.ifBlank { "Destination" })

        return when (preferredNavApp) {
            PreferredNavApp.GOOGLE_MAPS -> {
                if (hasCoords) {
                    if (destination.autoStart) {
                        "google.navigation:q=$lat,$lng&mode=d"
                    } else {
                        "https://www.google.com/maps/dir/?api=1&destination=$lat,$lng&travelmode=driving"
                    }
                } else {
                    "google.navigation:q=$encodedLabel&mode=d"
                }
            }
            PreferredNavApp.TWOGIS -> {
                if (hasCoords) {
                    "dgis://2gis.ru/routeSearch/rsType/car/to/$lng,$lat"
                } else {
                    "geo:0,0?q=$encodedLabel"
                }
            }
            PreferredNavApp.WAZE -> {
                if (hasCoords) {
                    "https://waze.com/ul?ll=$lat,$lng&navigate=yes"
                } else {
                    "https://waze.com/ul?q=$encodedLabel&navigate=yes"
                }
            }
        }
    }

    private fun buildIntent(
        destination: BridgePacket.NavDestination,
        preferredNavApp: PreferredNavApp
    ): Intent {
        val uriString = buildUriString(destination, preferredNavApp) { Uri.encode(it) }
        return Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
            setPackage(preferredNavApp.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("WakelockTimeout")
    private fun wakeScreenBriefly(context: Context) {
        runCatching {
            val pm = context.getSystemService(PowerManager::class.java) ?: return
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "CarDriveMate:NavWakeLock"
            )
            wl.acquire(3_000L)
        }
    }

    private fun BridgePacket.NavDestination.hasCoordinates(): Boolean =
        !(latitude == 0.0 && longitude == 0.0)
}
