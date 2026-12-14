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
        val incomingName = callerName.trim()
        val incomingNumber = phoneNumber.trim()
        val candidateName = incomingName.ifBlank { incomingNumber.ifBlank { "Incoming Call" } }

        if (state == "ENDED") {
            if (currentCallId == null || currentState == "ENDED") {
                return@synchronized null
            }
            val endedEvent = BridgePacket.CallEvent(
                callId = currentCallId ?: callId,
                state = "ENDED",
                callerName = currentCallerName.ifBlank { candidateName },
                phoneNumber = currentPhoneNumber.ifBlank { incomingNumber },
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

        val isSameCall = currentCallId == callId && currentState != null && currentState != "ENDED"
        val isGenericIncoming = incomingName.isBlank() ||
            incomingName == "Incoming Call" ||
            incomingName == "Unknown Caller" ||
            (incomingNumber.isNotBlank() && incomingName == incomingNumber)
        val hasResolvedCurrentName = isSameCall &&
            currentCallerName.isNotBlank() &&
            currentCallerName != "Incoming Call" &&
            currentCallerName != "Unknown Caller" &&
            currentCallerName != currentPhoneNumber

        val finalName = if (hasResolvedCurrentName && isGenericIncoming) {
            currentCallerName
        } else {
            candidateName
        }
        val finalNumber = incomingNumber.ifBlank { if (isSameCall) currentPhoneNumber else "" }

        val isSameActiveCall = isSameCall && currentState == state
        val improvedInfo = (currentPhoneNumber.isBlank() && finalNumber.isNotBlank()) ||
            (currentCallerName != finalName && finalName != "Incoming Call" && finalName != "Unknown Caller")

        if (isSameActiveCall && !improvedInfo) {
            return@synchronized null
        }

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
