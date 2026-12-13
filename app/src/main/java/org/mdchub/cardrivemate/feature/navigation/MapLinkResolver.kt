package org.mdchub.cardrivemate.feature.navigation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

data class ResolvedDestination(
    val latitude: Double?,
    val longitude: Double?,
    val label: String,
    val rawInput: String
) {
    val hasCoordinates: Boolean
        get() = latitude != null && longitude != null && !(latitude == 0.0 && longitude == 0.0)
}

object MapLinkResolver {

    private val client by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val geoRegex = Regex("""geo:(-?\d+(?:\.\d+)?),(-?\d+(?:\.\d+)?)(?:\?q=([^\s&]+))?""", RegexOption.IGNORE_CASE)
    private val rawCoordsRegex = Regex("""^\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*$""")
    private val pin3d4dRegex = Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)""")
    private val atCoordsRegex = Regex("""@(-?\d+\.\d+),(-?\d+\.\d+)""")
    private val queryCoordsRegex = Regex("""[?&](?:q|query|ll|daddr|destination|center)=(-?\d+\.\d+)(?:,|%2C|\s)+(-?\d+\.\d+)""", RegexOption.IGNORE_CASE)
    private val twoGisCoordsRegex = Regex("""2gis\.[^/]+/.*[?&]m=(-?\d+\.\d+)(?:,|%2C)(-?\d+\.\d+)""", RegexOption.IGNORE_CASE)
    private val googleMapsPlaceRegex = Regex("""/maps/place/([^/@?]+)""")

    suspend fun resolve(rawInput: String): ResolvedDestination? = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return@withContext null

        val extractedLabel = extractLabelFromText(trimmed)

        // 1. Check direct coordinates
        parseCoordinatesOnly(trimmed, extractedLabel)?.let { return@withContext it }

        // 2. Check URL and follow redirects if needed
        val url = urlRegex.find(trimmed)?.value
        if (url != null) {
            parseUrlCoordinates(url, extractedLabel)?.let { return@withContext it }

            val expandedUrl = followRedirects(url)
            if (expandedUrl != null) {
                val placeFromUrl = extractPlaceFromUrl(expandedUrl)
                val finalLabel = extractedLabel.ifBlank { placeFromUrl ?: "Shared Location" }
                parseUrlCoordinates(expandedUrl, finalLabel)?.let { return@withContext it }
                return@withContext ResolvedDestination(
                    latitude = null,
                    longitude = null,
                    label = finalLabel,
                    rawInput = trimmed
                )
            }
        }

        // 3. Fallback to text search query
        val queryLabel = extractedLabel.ifBlank { trimmed }
        ResolvedDestination(
            latitude = null,
            longitude = null,
            label = queryLabel,
            rawInput = trimmed
        )
    }

    fun parseCoordinatesOnly(input: String, fallbackLabel: String = ""): ResolvedDestination? {
        val trimmed = input.trim()
        rawCoordsRegex.find(trimmed)?.let { match ->
            val lat = match.groupValues[1].toDoubleOrNull()
            val lng = match.groupValues[2].toDoubleOrNull()
            if (isValidLatLng(lat, lng)) {
                return ResolvedDestination(
                    latitude = lat,
                    longitude = lng,
                    label = fallbackLabel.ifBlank { "$lat, $lng" },
                    rawInput = input
                )
            }
        }

        geoRegex.find(trimmed)?.let { match ->
            val lat = match.groupValues[1].toDoubleOrNull()
            val lng = match.groupValues[2].toDoubleOrNull()
            val qLabel = match.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { decodeUrlComponent(it) }
            if (isValidLatLng(lat, lng) && !(lat == 0.0 && lng == 0.0)) {
                return ResolvedDestination(
                    latitude = lat,
                    longitude = lng,
                    label = fallbackLabel.ifBlank { qLabel ?: "Shared Pin" },
                    rawInput = input
                )
            }
        }

        return parseUrlCoordinates(trimmed, fallbackLabel)
    }

    fun parseUrlCoordinates(urlOrText: String, fallbackLabel: String = ""): ResolvedDestination? {
        // Check 2GIS format first because its m= parameter uses lng,lat order
        twoGisCoordsRegex.find(urlOrText)?.let { match ->
            val lng = match.groupValues[1].toDoubleOrNull()
            val lat = match.groupValues[2].toDoubleOrNull()
            if (isValidLatLng(lat, lng)) {
                return ResolvedDestination(
                    latitude = lat,
                    longitude = lng,
                    label = fallbackLabel.ifBlank { "2GIS Location" },
                    rawInput = urlOrText
                )
            }
        }

        val labelFromUrl = extractPlaceFromUrl(urlOrText)
        val label = fallbackLabel.ifBlank { labelFromUrl ?: "Shared Location" }

        // Exact pin !3d<lat>!4d<lng> beats viewport @<lat>,<lng>
        pin3d4dRegex.find(urlOrText)?.let { match ->
            val lat = match.groupValues[1].toDoubleOrNull()
            val lng = match.groupValues[2].toDoubleOrNull()
            if (isValidLatLng(lat, lng)) {
                return ResolvedDestination(lat, lng, label, urlOrText)
            }
        }

        queryCoordsRegex.find(urlOrText)?.let { match ->
            val lat = match.groupValues[1].toDoubleOrNull()
            val lng = match.groupValues[2].toDoubleOrNull()
            if (isValidLatLng(lat, lng)) {
                return ResolvedDestination(lat, lng, label, urlOrText)
            }
        }

        atCoordsRegex.find(urlOrText)?.let { match ->
            val lat = match.groupValues[1].toDoubleOrNull()
            val lng = match.groupValues[2].toDoubleOrNull()
            if (isValidLatLng(lat, lng)) {
                return ResolvedDestination(lat, lng, label, urlOrText)
            }
        }

        return null
    }

    private fun followRedirects(initialUrl: String): String? {
        var currentUrl = initialUrl
        repeat(6) {
            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 11) CarDriveMate/1.0")
                .get()
                .build()
            val response = runCatching { client.newCall(request).execute() }.getOrNull() ?: return currentUrl
            response.use { res ->
                val location = res.header("Location")
                if (res.isRedirect && !location.isNullOrBlank()) {
                    val resolved = res.request.url.resolve(location)?.toString() ?: location
                    currentUrl = resolved
                    if (parseUrlCoordinates(currentUrl) != null) {
                        return currentUrl
                    }
                } else {
                    val rawBody = runCatching { res.body?.string() }.getOrNull().orEmpty()
                    val unescapedBody = rawBody
                        .replace("\\u0026", "&")
                        .replace("\\u003d", "=")
                        .replace("\\/", "/")
                    val embeddedUrl = urlRegex.findAll(unescapedBody)
                        .map { it.value.trimEnd('"', '\'', '>', ')') }
                        .firstOrNull { parseUrlCoordinates(it) != null }
                    if (embeddedUrl != null) return embeddedUrl
                    if (parseUrlCoordinates(unescapedBody) != null) {
                        val inline = parseUrlCoordinates(unescapedBody)!!
                        return "$currentUrl?q=${inline.latitude},${inline.longitude}"
                    }
                    return currentUrl
                }
            }
        }
        return currentUrl
    }

    private fun extractLabelFromText(text: String): String {
        val withoutUrls = urlRegex.replace(text, " ").trim()
        val lines = withoutUrls.lines()
            .map { it.trim() }
            .filter {
                it.isNotBlank() &&
                    !rawCoordsRegex.matches(it) &&
                    !it.equals("Dropped pin", ignoreCase = true) &&
                    !it.startsWith("Shared route", ignoreCase = true)
            }
        return lines.firstOrNull()?.take(80).orEmpty()
    }

    private fun extractPlaceFromUrl(url: String): String? {
        val match = googleMapsPlaceRegex.find(url) ?: return null
        val raw = match.groupValues[1].replace('+', ' ')
        return decodeUrlComponent(raw).takeIf { it.isNotBlank() }?.take(80)
    }

    private fun decodeUrlComponent(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun isValidLatLng(lat: Double?, lng: Double?): Boolean =
        lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0
}
