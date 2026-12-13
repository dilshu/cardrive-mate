package org.mdchub.cardrivemate.core.fusion

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class FusionMode(val label: String) {
    WAITING("Waiting for GPS"),
    FUSED_DUAL("Fused (Honor + Z2)"),
    HAND_PRIMARY("Honor X7 Primary"),
    CAR_PRIMARY("ZmBIZI Z2 Primary"),
    DEAD_RECKONING("Tunnel Hold")
}

enum class SourceHealth(val label: String) {
    UNAVAILABLE("No Fix"),
    ACTIVE("Active"),
    STALE("Stale"),
    QUARANTINED("Jump Filtered")
}

data class GpsSample(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val bearingDeg: Float,
    val altitudeMeters: Double,
    val epochMs: Long,
    val satellitesUsed: Int = 0,
    val avgSnr: Float = 0f
)

data class FusionResult(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val speedMps: Float = 0f,
    val bearingDeg: Float = 0f,
    val altitudeMeters: Double = 0.0,
    val epochMs: Long = 0L,
    val hasValidFix: Boolean = false,
    val mode: FusionMode = FusionMode.WAITING,
    val handStatus: SourceHealth = SourceHealth.UNAVAILABLE,
    val carStatus: SourceHealth = SourceHealth.UNAVAILABLE,
    val handAccuracyMeters: Float? = null,
    val carAccuracyMeters: Float? = null,
    val handSatellites: Int = 0,
    val carSatellites: Int = 0,
    val disagreementMeters: Float? = null
)

private data class SourceTracker(
    var latestSample: GpsSample? = null,
    var quarantined: Boolean = false,
    var recoveryStreak: Int = 0,
    var selfConsistentStreak: Int = 0,
    var lastRawForStreak: GpsSample? = null
)

/**
 * Pure-Kotlin accuracy-weighted dual-phone GPS fusion & outlier rejection engine.
 * Combines Honor X7 (Hand Phone) and ZmBIZI Z2 (Car Phone) fixes simultaneously while
 * isolating false GPS jumps and switching dynamically when accuracy changes.
 */
class DualGpsFusionEngine {

    private val handTracker = SourceTracker()
    private val carTracker = SourceTracker()
    private var lastTrusted: FusionResult? = null
    private var lastDrivingBearingDeg: Float = 0f

    fun reset() {
        handTracker.apply {
            latestSample = null
            quarantined = false
            recoveryStreak = 0
            selfConsistentStreak = 0
            lastRawForStreak = null
        }
        carTracker.apply {
            latestSample = null
            quarantined = false
            recoveryStreak = 0
            selfConsistentStreak = 0
            lastRawForStreak = null
        }
        lastTrusted = null
        lastDrivingBearingDeg = 0f
    }

    fun updateHandSample(raw: GpsSample, clockOffsetHandMinusCarMs: Long, nowLocalMs: Long): FusionResult {
        val aligned = raw.copy(epochMs = raw.epochMs - clockOffsetHandMinusCarMs)
        ingestSample(handTracker, aligned, nowLocalMs)
        return evaluate(nowLocalMs)
    }

    fun updateCarSample(raw: GpsSample, nowLocalMs: Long): FusionResult {
        ingestSample(carTracker, raw, nowLocalMs)
        return evaluate(nowLocalMs)
    }

    fun evaluate(nowLocalMs: Long): FusionResult {
        val hand = handTracker.latestSample
        val car = carTracker.latestSample

        val handFresh = isFresh(hand, nowLocalMs)
        val carFresh = isFresh(car, nowLocalMs)

        val handUsable = handFresh && !handTracker.quarantined
        val carUsable = carFresh && !carTracker.quarantined

        var disagreementM: Float? = null

        val result = when {
            handUsable && carUsable -> {
                val h = hand!!
                val c = car!!
                val dist = GeoMath.distanceMeters(h.latitude, h.longitude, c.latitude, c.longitude)
                disagreementM = dist.toFloat()

                if (dist > DISAGREEMENT_THRESHOLD_M) {
                    val preferHand = shouldPreferHandOnSplit(h, c, nowLocalMs)
                    if (preferHand) {
                        carTracker.quarantined = true
                        carTracker.recoveryStreak = 0
                        buildSingleResult(h, FusionMode.HAND_PRIMARY, SourceHealth.ACTIVE, SourceHealth.QUARANTINED, hand, car, disagreementM)
                    } else {
                        handTracker.quarantined = true
                        handTracker.recoveryStreak = 0
                        buildSingleResult(c, FusionMode.CAR_PRIMARY, SourceHealth.QUARANTINED, SourceHealth.ACTIVE, hand, car, disagreementM)
                    }
                } else {
                    val handEff = effectiveSigma(h, nowLocalMs)
                    val carEff = effectiveSigma(c, nowLocalMs)
                    when {
                        carEff > handEff * DOMINANCE_RATIO -> {
                            buildSingleResult(h, FusionMode.HAND_PRIMARY, SourceHealth.ACTIVE, SourceHealth.ACTIVE, hand, car, disagreementM)
                        }
                        handEff > carEff * DOMINANCE_RATIO -> {
                            buildSingleResult(c, FusionMode.CAR_PRIMARY, SourceHealth.ACTIVE, SourceHealth.ACTIVE, hand, car, disagreementM)
                        }
                        else -> {
                            buildBlendedResult(h, c, handEff, carEff, disagreementM)
                        }
                    }
                }
            }
            handUsable -> {
                val h = hand!!
                val carHealth = healthStatus(carTracker, carFresh)
                val dist = if (car != null && carFresh) {
                    GeoMath.distanceMeters(h.latitude, h.longitude, car.latitude, car.longitude).toFloat()
                } else null
                buildSingleResult(h, FusionMode.HAND_PRIMARY, SourceHealth.ACTIVE, carHealth, hand, car, dist)
            }
            carUsable -> {
                val c = car!!
                val handHealth = healthStatus(handTracker, handFresh)
                val dist = if (hand != null && handFresh) {
                    GeoMath.distanceMeters(hand.latitude, hand.longitude, c.latitude, c.longitude).toFloat()
                } else null
                buildSingleResult(c, FusionMode.CAR_PRIMARY, handHealth, SourceHealth.ACTIVE, hand, car, dist)
            }
            else -> {
                // Check if one quarantined phone has established a consistent new reality while the other is absent
                if (handFresh && handTracker.selfConsistentStreak >= RECOVERY_STREAK_REQUIRED && !carFresh) {
                    handTracker.quarantined = false
                    val h = hand!!
                    buildSingleResult(h, FusionMode.HAND_PRIMARY, SourceHealth.ACTIVE, healthStatus(carTracker, false), hand, car, null)
                } else if (carFresh && carTracker.selfConsistentStreak >= RECOVERY_STREAK_REQUIRED && !handFresh) {
                    carTracker.quarantined = false
                    val c = car!!
                    buildSingleResult(c, FusionMode.CAR_PRIMARY, healthStatus(handTracker, false), SourceHealth.ACTIVE, hand, car, null)
                } else {
                    tryDeadReckoningOrWaiting(nowLocalMs, hand, car, handFresh, carFresh)
                }
            }
        }

        if (result.hasValidFix && result.mode != FusionMode.DEAD_RECKONING) {
            lastTrusted = result
            if (result.speedMps > 1.5f) {
                lastDrivingBearingDeg = result.bearingDeg
            }
        }
        return result
    }

    private fun ingestSample(tracker: SourceTracker, sample: GpsSample, nowLocalMs: Long) {
        if (!isSanityValid(sample)) return

        val prevRaw = tracker.lastRawForStreak
        if (prevRaw != null) {
            val dtSec = max(0.5, (sample.epochMs - prevRaw.epochMs) / 1000.0)
            val step = GeoMath.distanceMeters(prevRaw.latitude, prevRaw.longitude, sample.latitude, sample.longitude)
            if (step <= max(30.0, 45.0 * dtSec)) {
                tracker.selfConsistentStreak = min(10, tracker.selfConsistentStreak + 1)
            } else {
                tracker.selfConsistentStreak = 1
            }
        } else {
            tracker.selfConsistentStreak = 1
        }
        tracker.lastRawForStreak = sample
        tracker.latestSample = sample

        val trusted = lastTrusted
        if (trusted != null && trusted.hasValidFix) {
            val dtSec = max(0.5, (nowLocalMs - trusted.epochMs) / 1000.0)
            val jump = GeoMath.distanceMeters(trusted.latitude, trusted.longitude, sample.latitude, sample.longitude)
            val maxAllowed = max(45.0, 55.0 * dtSec + 2.5 * sample.accuracyMeters)

            if (jump > maxAllowed) {
                tracker.quarantined = true
                tracker.recoveryStreak = 0
                return
            }

            if (tracker.quarantined) {
                if (jump <= max(20.0, 40.0 * dtSec)) {
                    tracker.recoveryStreak++
                    if (tracker.recoveryStreak >= RECOVERY_STREAK_REQUIRED) {
                        tracker.quarantined = false
                    }
                } else {
                    tracker.recoveryStreak = 0
                }
            }
        }
    }

    private fun shouldPreferHandOnSplit(hand: GpsSample, car: GpsSample, nowLocalMs: Long): Boolean {
        val trusted = lastTrusted
        if (trusted != null && trusted.hasValidFix) {
            val handDist = GeoMath.distanceMeters(trusted.latitude, trusted.longitude, hand.latitude, hand.longitude)
            val carDist = GeoMath.distanceMeters(trusted.latitude, trusted.longitude, car.latitude, car.longitude)
            if (handDist + 15.0 < carDist) return true
            if (carDist + 15.0 < handDist) return false
        }
        val handEff = effectiveSigma(hand, nowLocalMs)
        val carEff = effectiveSigma(car, nowLocalMs)
        // Slight Honor X7 tie-breaker on initial cold start when comparable
        return handEff <= carEff * 1.25
    }

    private fun buildBlendedResult(
        hand: GpsSample,
        car: GpsSample,
        handEff: Double,
        carEff: Double,
        disagreementM: Float
    ): FusionResult {
        val wHand = 1.0 / (handEff * handEff)
        val wCar = 1.0 / (carEff * carEff)
        val wTotal = wHand + wCar

        val lat = (wHand * hand.latitude + wCar * car.latitude) / wTotal
        val lng = (wHand * hand.longitude + wCar * car.longitude) / wTotal
        val alt = (wHand * hand.altitudeMeters + wCar * car.altitudeMeters) / wTotal
        val speed = ((wHand * hand.speedMps + wCar * car.speedMps) / wTotal).toFloat()
        val combinedAcc = sqrt(1.0 / wTotal).toFloat().coerceAtLeast(1.5f)
        val bearing = if (speed > 1.5f) {
            GeoMath.blendBearings(hand.bearingDeg, wHand, car.bearingDeg, wCar)
        } else {
            lastDrivingBearingDeg
        }

        return FusionResult(
            latitude = lat,
            longitude = lng,
            accuracyMeters = combinedAcc,
            speedMps = speed,
            bearingDeg = bearing,
            altitudeMeters = alt,
            epochMs = max(hand.epochMs, car.epochMs),
            hasValidFix = true,
            mode = FusionMode.FUSED_DUAL,
            handStatus = SourceHealth.ACTIVE,
            carStatus = SourceHealth.ACTIVE,
            handAccuracyMeters = hand.accuracyMeters,
            carAccuracyMeters = car.accuracyMeters,
            handSatellites = hand.satellitesUsed,
            carSatellites = car.satellitesUsed,
            disagreementMeters = disagreementM
        )
    }

    private fun buildSingleResult(
        primary: GpsSample,
        mode: FusionMode,
        handHealth: SourceHealth,
        carHealth: SourceHealth,
        hand: GpsSample?,
        car: GpsSample?,
        disagreementM: Float?
    ): FusionResult {
        val bearing = if (primary.speedMps > 1.5f) primary.bearingDeg else lastDrivingBearingDeg
        return FusionResult(
            latitude = primary.latitude,
            longitude = primary.longitude,
            accuracyMeters = primary.accuracyMeters.coerceAtLeast(1.5f),
            speedMps = primary.speedMps,
            bearingDeg = bearing,
            altitudeMeters = primary.altitudeMeters,
            epochMs = primary.epochMs,
            hasValidFix = true,
            mode = mode,
            handStatus = handHealth,
            carStatus = carHealth,
            handAccuracyMeters = hand?.accuracyMeters,
            carAccuracyMeters = car?.accuracyMeters,
            handSatellites = hand?.satellitesUsed ?: 0,
            carSatellites = car?.satellitesUsed ?: 0,
            disagreementMeters = disagreementM
        )
    }

    private fun tryDeadReckoningOrWaiting(
        nowLocalMs: Long,
        hand: GpsSample?,
        car: GpsSample?,
        handFresh: Boolean,
        carFresh: Boolean
    ): FusionResult {
        val trusted = lastTrusted
        val handHealth = healthStatus(handTracker, handFresh)
        val carHealth = healthStatus(carTracker, carFresh)
        if (trusted != null && trusted.hasValidFix && trusted.speedMps > 2.0f) {
            val ageMs = nowLocalMs - trusted.epochMs
            if (ageMs in 1..DEAD_RECKONING_WINDOW_MS) {
                val dtSec = ageMs / 1000.0
                val (newLat, newLng) = GeoMath.extrapolate(
                    trusted.latitude,
                    trusted.longitude,
                    trusted.speedMps.toDouble(),
                    trusted.bearingDeg.toDouble(),
                    dtSec
                )
                return trusted.copy(
                    latitude = newLat,
                    longitude = newLng,
                    accuracyMeters = (trusted.accuracyMeters + (dtSec * 2.5)).toFloat(),
                    mode = FusionMode.DEAD_RECKONING,
                    handStatus = handHealth,
                    carStatus = carHealth,
                    handAccuracyMeters = hand?.accuracyMeters,
                    carAccuracyMeters = car?.accuracyMeters
                )
            }
        }
        return FusionResult(
            hasValidFix = false,
            mode = FusionMode.WAITING,
            handStatus = handHealth,
            carStatus = carHealth,
            handAccuracyMeters = hand?.accuracyMeters,
            carAccuracyMeters = car?.accuracyMeters,
            handSatellites = hand?.satellitesUsed ?: 0,
            carSatellites = car?.satellitesUsed ?: 0
        )
    }

    private fun isSanityValid(sample: GpsSample): Boolean =
        sample.latitude in -90.0..90.0 &&
            sample.longitude in -180.0..180.0 &&
            !(sample.latitude == 0.0 && sample.longitude == 0.0) &&
            sample.accuracyMeters > 0f &&
            sample.accuracyMeters <= MAX_USABLE_ACCURACY_M

    private fun isFresh(sample: GpsSample?, nowLocalMs: Long): Boolean {
        if (sample == null) return false
        val age = nowLocalMs - sample.epochMs
        return age <= STALE_TIMEOUT_MS
    }

    private fun effectiveSigma(sample: GpsSample, nowLocalMs: Long): Double {
        val ageSec = max(0.0, (nowLocalMs - sample.epochMs) / 1000.0)
        val agePenalty = 1.0 + ageSec * 0.4
        var gnssFactor = 1.0
        if (sample.satellitesUsed >= 12) gnssFactor *= 0.88
        else if (sample.satellitesUsed in 1..5) gnssFactor *= 1.25
        if (sample.avgSnr >= 30f) gnssFactor *= 0.90
        else if (sample.avgSnr in 0.1f..18f) gnssFactor *= 1.20
        return max(2.0, sample.accuracyMeters.toDouble()) * agePenalty * gnssFactor
    }

    private fun healthStatus(tracker: SourceTracker, isFresh: Boolean): SourceHealth = when {
        tracker.latestSample == null -> SourceHealth.UNAVAILABLE
        tracker.quarantined -> SourceHealth.QUARANTINED
        !isFresh -> SourceHealth.STALE
        else -> SourceHealth.ACTIVE
    }

    companion object {
        const val STALE_TIMEOUT_MS = 6_000L
        const val DEAD_RECKONING_WINDOW_MS = 5_000L
        const val DISAGREEMENT_THRESHOLD_M = 30.0
        const val DOMINANCE_RATIO = 2.8
        const val MAX_USABLE_ACCURACY_M = 80f
        const val RECOVERY_STREAK_REQUIRED = 3
    }
}

object GeoMath {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
        return EARTH_RADIUS_M * c
    }

    fun extrapolate(
        lat: Double,
        lon: Double,
        speedMps: Double,
        bearingDeg: Double,
        dtSec: Double
    ): Pair<Double, Double> {
        val angularDist = (speedMps * dtSec) / EARTH_RADIUS_M
        val bearingRad = Math.toRadians(bearingDeg)
        val latRad = Math.toRadians(lat)
        val lonRad = Math.toRadians(lon)

        val newLat = asin(
            sin(latRad) * cos(angularDist) +
                cos(latRad) * sin(angularDist) * cos(bearingRad)
        )
        val newLon = lonRad + atan2(
            sin(bearingRad) * sin(angularDist) * cos(latRad),
            cos(angularDist) - sin(latRad) * sin(newLat)
        )
        return Math.toDegrees(newLat) to Math.toDegrees(newLon)
    }

    fun blendBearings(deg1: Float, weight1: Double, deg2: Float, weight2: Double): Float {
        val r1 = Math.toRadians(deg1.toDouble())
        val r2 = Math.toRadians(deg2.toDouble())
        val x = weight1 * cos(r1) + weight2 * cos(r2)
        val y = weight1 * sin(r1) + weight2 * sin(r2)
        var deg = (atan2(y, x) * 180.0 / PI).toFloat()
        if (deg < 0f) deg += 360f
        return deg
    }
}
