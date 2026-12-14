package org.mdchub.cardrivemate.feature.calls

import org.mdchub.cardrivemate.core.transport.BridgePacket
import org.mdchub.cardrivemate.core.transport.BridgeRuntimeHub

/**
 * Deduplicates rapid Android call state callbacks (such as dual RINGING broadcasts
 * or 1-second WhatsApp notification timer ticks) and forwards clean CallEvents.
 */
object CallEventDispatcher {

    private val lock = Any()
    private var currentCallId: String? = null
    private var currentState: String? = null
    private var currentCallerName: String = ""
    private var currentPhoneNumber: String = ""
    private var currentSource: String = ""

    fun reset() {
        synchronized(lock) {
            currentCallId = null
            currentState = null
            currentCallerName = ""
            currentPhoneNumber = ""
            currentSource = ""
        }
    }

    fun buildEventIfChanged(
        callId: String,
        state: String,
        callerName: String,
        phoneNumber: String,
        source: String,
        epochMs: Long
    ): BridgePacket.CallEvent? = synchronized(lock) {
        val cleanName = callerName.trim().ifBlank { phoneNumber.trim().ifBlank { "Incoming Call" } }
        val cleanNumber = phoneNumber.trim()

        if (state == "ENDED") {
            if (currentCallId == null || currentState == "ENDED") {
                return@synchronized null
            }
            val endedEvent = BridgePacket.CallEvent(
                callId = currentCallId ?: callId,
                state = "ENDED",
                callerName = currentCallerName.ifBlank { cleanName },
                phoneNumber = currentPhoneNumber.ifBlank { cleanNumber },
                source = currentSource.ifBlank { source },
                epochMs = epochMs
            )
            currentCallId = null
            currentState = "ENDED"
            currentCallerName = ""
            currentPhoneNumber = ""
            currentSource = ""
            return@synchronized endedEvent
        }

        val isSameActiveCall = currentCallId == callId && currentState == state
        val improvedInfo = (currentPhoneNumber.isBlank() && cleanNumber.isNotBlank()) ||
            (currentCallerName != cleanName && cleanName != "Incoming Call" && cleanName != "Unknown Caller")

        if (isSameActiveCall && !improvedInfo) {
            return@synchronized null
        }

        val finalName = if (
            (cleanName == "Incoming Call" || cleanName == "Unknown Caller") &&
            currentCallerName.isNotBlank()
        ) {
            currentCallerName
        } else {
            cleanName
        }
        val finalNumber = cleanNumber.ifBlank { currentPhoneNumber }

        currentCallId = callId
        currentState = state
        currentCallerName = finalName
        currentPhoneNumber = finalNumber
        currentSource = source

        BridgePacket.CallEvent(
            callId = callId,
            state = state,
            callerName = finalName,
            phoneNumber = finalNumber,
            source = source,
            epochMs = epochMs
        )
    }

    fun dispatch(
        callId: String,
        state: String,
        callerName: String,
        phoneNumber: String,
        source: String,
        epochMs: Long = System.currentTimeMillis()
    ): Boolean {
        val event = buildEventIfChanged(
            callId = callId,
            state = state,
            callerName = callerName,
            phoneNumber = phoneNumber,
            source = source,
            epochMs = epochMs
        ) ?: return false

        val sent = BridgeRuntimeHub.sendPacket(event)
        CallRuntimeHub.update {
            it.copy(
                activeCall = if (event.state == "ENDED") null else event,
                lastStatusText = when (event.state) {
                    "RINGING" -> "Incoming ${event.source}: ${event.callerName}" +
                        if (sent) " (sent to Car)" else " (Bridge offline)"
                    "ACTIVE" -> "Active ${event.source}: ${event.callerName}"
                    else -> "Ended ${event.source}: ${event.callerName}"
                }
            )
        }
        return sent
    }
}
