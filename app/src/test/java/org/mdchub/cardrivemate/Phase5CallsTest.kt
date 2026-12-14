package org.mdchub.cardrivemate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mdchub.cardrivemate.feature.calls.CallEventDispatcher
import org.mdchub.cardrivemate.feature.calls.WhatsappNotificationParser

class Phase5CallsTest {

    @Before
    fun setUp() {
        CallEventDispatcher.reset()
    }

    @Test
    fun `call dispatcher enriches blank ringing broadcast then deduplicates repeats`() {
        val first = CallEventDispatcher.buildEventIfChanged(
            callId = "gsm-1",
            state = "RINGING",
            callerName = "Incoming Call",
            phoneNumber = "",
            source = "GSM",
            epochMs = 1000L
        )
        assertNotNull(first)
        assertEquals("Incoming Call", first!!.callerName)

        // Android often fires a second RINGING broadcast once READ_CALL_LOG provides the number
        val enriched = CallEventDispatcher.buildEventIfChanged(
            callId = "gsm-1",
            state = "RINGING",
            callerName = "Ramees",
            phoneNumber = "+971501234567",
            source = "GSM",
            epochMs = 1050L
        )
        assertNotNull(enriched)
        assertEquals("Ramees", enriched!!.callerName)
        assertEquals("+971501234567", enriched.phoneNumber)

        // Identical duplicate RINGING should be suppressed
        val duplicate = CallEventDispatcher.buildEventIfChanged(
            callId = "gsm-1",
            state = "RINGING",
            callerName = "Ramees",
            phoneNumber = "+971501234567",
            source = "GSM",
            epochMs = 1100L
        )
        assertNull(duplicate)

        // Transition to ACTIVE works once, repeats suppressed
        val active = CallEventDispatcher.buildEventIfChanged(
            callId = "gsm-1",
            state = "ACTIVE",
            callerName = "",
            phoneNumber = "+971501234567",
            source = "GSM",
            epochMs = 2000L
        )
        assertNotNull(active)
        assertEquals("ACTIVE", active!!.state)
        assertEquals("Ramees", active.callerName)

        val activeTick = CallEventDispatcher.buildEventIfChanged(
            callId = "gsm-1",
            state = "ACTIVE",
            callerName = "Ramees",
            phoneNumber = "+971501234567",
            source = "GSM",
            epochMs = 3000L
        )
        assertNull(activeTick)

        // ENDED preserves caller identity; duplicate ENDED is ignored
        val ended = CallEventDispatcher.buildEventIfChanged(
            callId = "gsm-1",
            state = "ENDED",
            callerName = "",
            phoneNumber = "",
            source = "GSM",
            epochMs = 5000L
        )
        assertNotNull(ended)
        assertEquals("ENDED", ended!!.state)
        assertEquals("Ramees", ended.callerName)

        val endedAgain = CallEventDispatcher.buildEventIfChanged(
            callId = "gsm-1",
            state = "ENDED",
            callerName = "",
            phoneNumber = "",
            source = "GSM",
            epochMs = 5500L
        )
        assertNull(endedAgain)
    }

    @Test
    fun `whatsapp parser detects incoming and ongoing voice or video calls`() {
        val ringing = WhatsappNotificationParser.parse(
            packageName = "com.whatsapp",
            category = "call",
            isOngoing = false,
            title = "Ramees (WhatsApp)",
            text = "Incoming voice call",
            actionTitles = listOf("Decline", "Answer")
        )
        assertNotNull(ringing)
        assertEquals("RINGING", ringing!!.state)
        assertEquals("Ramees", ringing.callerName)
        assertEquals("WhatsApp", ringing.callTypeLabel)

        val activeVideo = WhatsappNotificationParser.parse(
            packageName = "com.whatsapp.w4b",
            category = "call",
            isOngoing = true,
            title = "Office Dispatch",
            text = "Ongoing video call • 00:18",
            actionTitles = listOf("Hang up")
        )
        assertNotNull(activeVideo)
        assertEquals("ACTIVE", activeVideo!!.state)
        assertEquals("Office Dispatch", activeVideo.callerName)
        assertEquals("WhatsApp Video", activeVideo.callTypeLabel)
    }

    @Test
    fun `whatsapp parser ignores regular chat notifications and other packages`() {
        val chatMessage = WhatsappNotificationParser.parse(
            packageName = "com.whatsapp",
            category = "msg",
            isOngoing = false,
            title = "Ramees",
            text = "Incoming call me back please",
            actionTitles = listOf("Reply", "Mark as read")
        )
        assertNull(chatMessage)

        val otherApp = WhatsappNotificationParser.parse(
            packageName = "com.telegram.messenger",
            category = "call",
            isOngoing = true,
            title = "Caller",
            text = "Ongoing call",
            actionTitles = listOf("Hang up")
        )
        assertNull(otherApp)
    }
}
