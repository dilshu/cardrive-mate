package org.mdchub.cardrivemate

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.ClockSyncMath
import org.mdchub.cardrivemate.core.transport.PacketCodec
import org.mdchub.cardrivemate.core.transport.StreamTransportSession
import org.mdchub.cardrivemate.core.transport.TransportType
import java.io.PipedInputStream
import java.io.PipedOutputStream

class Phase2TransportTest {

    @Test
    fun `packet codec round-trips handshake, clock sync, and test ping frames`() {
        val packets = listOf(
            BridgePacket.Handshake("Honor X7", "HAND_PHONE", 1, 1700000000L),
            BridgePacket.ClockPing(seq = 42L, t1ClientMs = 1000L),
            BridgePacket.ClockPong(seq = 42L, t1ClientMs = 1000L, t2ServerRxMs = 1520L, t3ServerTxMs = 1524L),
            BridgePacket.Heartbeat(sentEpochMs = 2000L, batteryPct = 85, isCharging = true),
            BridgePacket.TestPing(id = "abc123", sentEpochMs = 3000L),
            BridgePacket.TestPong(id = "abc123", originalSentMs = 3000L, responderEpochMs = 3510L),
            BridgePacket.LocationFix(25.2048, 55.2708, 3.2f, 14.5f, 90f, 10.0, 12345L, 4000L, 18, 34.2f),
            BridgePacket.NavDestination(25.1972, 55.2744, "Dubai Mall", autoStart = true, avoidTolls = true),
            BridgePacket.NavControl(action = "STOP", avoidTolls = false),
            BridgePacket.CallEvent("call-1", "RINGING", "Dilshad", "+971500000000", "WHATSAPP", 5000L)
        )

        for (original in packets) {
            val encoded = PacketCodec.encodeLine(original)
            assertTrue("Encoded line must not contain raw newlines", !encoded.contains('\n'))
            val decoded = PacketCodec.decodeLine(encoded)
            assertEquals(original, decoded)
        }
    }

    @Test
    fun `packet codec ignores blank or malformed lines safely`() {
        assertNull(PacketCodec.decodeLine(""))
        assertNull(PacketCodec.decodeLine("   "))
        assertNull(PacketCodec.decodeLine("{bad json"))
    }

    @Test
    fun `clock sync computes accurate peer offset and rtt`() {
        // Peer clock is +500ms ahead of local clock; 10ms network each way + 4ms processing
        val sample = ClockSyncMath.computeOffsetAndRtt(
            t1 = 1000L,
            t2 = 1510L,
            t3 = 1514L,
            t4 = 1024L
        )
        assertEquals(20L, sample.rttMs)
        assertEquals(500L, sample.clockOffsetMs)
    }

    @Test
    fun `stream transport session sends and receives packets across piped streams`() = runBlocking {
        val pipeAIn = PipedInputStream()
        val pipeBOut = PipedOutputStream(pipeAIn)

        val pipeBIn = PipedInputStream()
        val pipeAOut = PipedOutputStream(pipeBIn)

        val received = CompletableDeferred<BridgePacket>()
        val sender = StreamTransportSession(
            transportType = TransportType.WIFI_HOTSPOT,
            peerEndpoint = "192.168.43.1",
            inputStream = pipeAIn,
            outputStream = pipeAOut,
            closeable = {
                pipeAIn.close()
                pipeAOut.close()
            },
            scope = this,
            onPacket = {},
            onDisconnected = { _, _ -> }
        )
        val receiver = StreamTransportSession(
            transportType = TransportType.WIFI_HOTSPOT,
            peerEndpoint = "192.168.43.2",
            inputStream = pipeBIn,
            outputStream = pipeBOut,
            closeable = {
                pipeBIn.close()
                pipeBOut.close()
            },
            scope = this,
            onPacket = { packet -> received.complete(packet) },
            onDisconnected = { _, _ -> }
        )

        sender.start()
        receiver.start()

        val testPing = BridgePacket.TestPing(id = "ping1", sentEpochMs = 123456L)
        assertTrue(sender.send(testPing))

        val got = received.await()
        assertNotNull(got)
        assertEquals(testPing, got)

        sender.close()
        receiver.close()
    }
}
