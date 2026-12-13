package org.mdchub.cardrivemate.core.transport

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.max

object BridgeConstants {
    const val TCP_PORT = 49153
    const val UDP_DISCOVERY_PORT = 49152
    const val DISCOVERY_REQUEST = "CARDRIVE_DISCOVER_V1"
    const val DISCOVERY_REPLY_PREFIX = "CARDRIVE_HERE_V1|"
    const val BT_SERVICE_NAME = "CarDriveMateBridge"
    val BT_SERVICE_UUID: UUID = UUID.fromString("8f3a1c20-6e8b-4d7f-9b2a-3c5d8e1a4f72")
    const val HEARTBEAT_INTERVAL_MS = 3_000L
    const val HEARTBEAT_TIMEOUT_MS = 20_000L
    const val CLOCK_SYNC_INTERVAL_MS = 30_000L
}

enum class TransportType(val label: String) {
    WIFI_HOTSPOT("Wi-Fi Hotspot"),
    BLUETOOTH_SPP("Bluetooth SPP")
}

enum class TransportPreference(val label: String) {
    AUTO("Auto (Wi-Fi + BT)"),
    WIFI_ONLY("Wi-Fi Only"),
    BLUETOOTH_ONLY("Bluetooth Only")
}

enum class BridgeConnectionState {
    IDLE,
    LISTENING,
    DISCOVERING,
    CONNECTING,
    CONNECTED,
    ERROR
}

@Serializable
sealed interface BridgePacket {

    @Serializable
    @SerialName("handshake")
    data class Handshake(
        val deviceName: String,
        val roleName: String,
        val protocolVersion: Int = 1,
        val sentEpochMs: Long
    ) : BridgePacket

    @Serializable
    @SerialName("clock_ping")
    data class ClockPing(
        val seq: Long,
        val t1ClientMs: Long
    ) : BridgePacket

    @Serializable
    @SerialName("clock_pong")
    data class ClockPong(
        val seq: Long,
        val t1ClientMs: Long,
        val t2ServerRxMs: Long,
        val t3ServerTxMs: Long
    ) : BridgePacket

    @Serializable
    @SerialName("heartbeat")
    data class Heartbeat(
        val sentEpochMs: Long,
        val batteryPct: Int,
        val isCharging: Boolean
    ) : BridgePacket

    @Serializable
    @SerialName("test_ping")
    data class TestPing(
        val id: String,
        val sentEpochMs: Long
    ) : BridgePacket

    @Serializable
    @SerialName("test_pong")
    data class TestPong(
        val id: String,
        val originalSentMs: Long,
        val responderEpochMs: Long
    ) : BridgePacket

    @Serializable
    @SerialName("location_fix")
    data class LocationFix(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float,
        val speedMps: Float,
        val bearingDeg: Float,
        val altitudeMeters: Double,
        val elapsedRealtimeNanos: Long,
        val epochMs: Long,
        val satellitesUsed: Int,
        val avgSnr: Float
    ) : BridgePacket

    @Serializable
    @SerialName("nav_destination")
    data class NavDestination(
        val latitude: Double,
        val longitude: Double,
        val label: String,
        val autoStart: Boolean,
        val avoidTolls: Boolean = false
    ) : BridgePacket

    @Serializable
    @SerialName("nav_control")
    data class NavControl(
        val action: String,
        val avoidTolls: Boolean = false
    ) : BridgePacket

    @Serializable
    @SerialName("call_event")
    data class CallEvent(
        val callId: String,
        val state: String,
        val callerName: String,
        val phoneNumber: String,
        val source: String,
        val epochMs: Long
    ) : BridgePacket
}

object PacketCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    fun encodeLine(packet: BridgePacket): String = json.encodeToString(packet)

    fun decodeLine(rawLine: String): BridgePacket? {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) return null
        return runCatching {
            json.decodeFromString<BridgePacket>(trimmed)
        }.getOrNull()
    }
}

data class ClockSyncSample(
    val clockOffsetMs: Long,
    val rttMs: Long
)

object ClockSyncMath {
    /**
     * Computes peer-minus-local clock offset and network round-trip time using 4 timestamps:
     * t1 = local send, t2 = peer receive, t3 = peer send, t4 = local receive.
     */
    fun computeOffsetAndRtt(t1: Long, t2: Long, t3: Long, t4: Long): ClockSyncSample {
        val rtt = max(0L, (t4 - t1) - (t3 - t2))
        val offset = ((t2 - t1) + (t3 - t4)) / 2L
        return ClockSyncSample(clockOffsetMs = offset, rttMs = rtt)
    }
}
