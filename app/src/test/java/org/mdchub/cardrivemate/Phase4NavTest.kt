package org.mdchub.cardrivemate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.data.preferences.PreferredNavApp
import org.mdchub.cardrivemate.feature.navigation.CarNavLauncher
import org.mdchub.cardrivemate.feature.navigation.MapLinkResolver

class Phase4NavTest {

    @Test
    fun `parses exact pin from google maps place url instead of viewport`() {
        val url = "Dubai Mall\nhttps://www.google.com/maps/place/The+Dubai+Mall/@25.1985,55.2760,17z/data=!3m1!4b1!4m6!3m5!1s0x0:0x0!8m2!3d25.197197!4d55.274376"
        val resolved = MapLinkResolver.parseCoordinatesOnly(url, "Dubai Mall")
        assertNotNull(resolved)
        assertTrue(resolved!!.hasCoordinates)
        assertEquals(25.197197, resolved.latitude!!, 0.0001)
        assertEquals(55.274376, resolved.longitude!!, 0.0001)
        assertEquals("Dubai Mall", resolved.label)
    }

    @Test
    fun `parses whatsapp shared query coords and geo uris`() {
        val qUrl = "https://maps.google.com/?q=11.258753,75.780411"
        val qRes = MapLinkResolver.parseCoordinatesOnly(qUrl)
        assertNotNull(qRes)
        assertEquals(11.258753, qRes!!.latitude!!, 0.0001)
        assertEquals(75.780411, qRes.longitude!!, 0.0001)

        val geoUri = "geo:25.2048,55.2708?q=25.2048,55.2708(Office)"
        val geoRes = MapLinkResolver.parseCoordinatesOnly(geoUri)
        assertNotNull(geoRes)
        assertEquals(25.2048, geoRes!!.latitude!!, 0.0001)
        assertEquals(55.2708, geoRes.longitude!!, 0.0001)
    }

    @Test
    fun `parses 2gis lng lat order correctly`() {
        val twoGisUrl = "https://2gis.ae/dubai/geo/12345?m=55.274376%2C25.197197"
        val res = MapLinkResolver.parseCoordinatesOnly(twoGisUrl)
        assertNotNull(res)
        assertEquals(25.197197, res!!.latitude!!, 0.0001)
        assertEquals(55.274376, res.longitude!!, 0.0001)
    }

    @Test
    fun `builds proper turn by turn uris for google maps, 2gis, and waze`() {
        val destWithCoords = BridgePacket.NavDestination(25.1972, 55.2744, "Dubai Mall", autoStart = true)
        assertEquals(
            "google.navigation:q=25.1972,55.2744&mode=d",
            CarNavLauncher.buildUriString(destWithCoords, PreferredNavApp.GOOGLE_MAPS)
        )
        assertEquals(
            "dgis://2gis.ru/routeSearch/rsType/car/to/55.2744,25.1972",
            CarNavLauncher.buildUriString(destWithCoords, PreferredNavApp.TWOGIS)
        )
        assertEquals(
            "https://waze.com/ul?ll=25.1972,55.2744&navigate=yes",
            CarNavLauncher.buildUriString(destWithCoords, PreferredNavApp.WAZE)
        )

        val queryOnly = BridgePacket.NavDestination(0.0, 0.0, "Calicut Beach", autoStart = true)
        assertFalse(queryOnly.latitude != 0.0)
        assertEquals(
            "google.navigation:q=Calicut%20Beach&mode=d",
            CarNavLauncher.buildUriString(queryOnly, PreferredNavApp.GOOGLE_MAPS)
        )
    }

    @Test
    fun `appends avoid tolls parameter to google maps navigation and preview uris`() {
        val noTollsNav = BridgePacket.NavDestination(
            latitude = 11.2588,
            longitude = 75.7804,
            label = "Calicut",
            autoStart = true,
            avoidTolls = true
        )
        assertEquals(
            "google.navigation:q=11.2588,75.7804&mode=d&avoid=t",
            CarNavLauncher.buildUriString(noTollsNav, PreferredNavApp.GOOGLE_MAPS)
        )

        val noTollsPreview = noTollsNav.copy(autoStart = false)
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=11.2588,75.7804&travelmode=driving&avoid=tolls",
            CarNavLauncher.buildUriString(noTollsPreview, PreferredNavApp.GOOGLE_MAPS)
        )
    }
}
