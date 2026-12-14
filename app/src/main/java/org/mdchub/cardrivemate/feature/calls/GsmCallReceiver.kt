package org.mdchub.cardrivemate.feature.calls

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

class GsmCallReceiver(
    private val isEnabledProvider: () -> Boolean
) : BroadcastReceiver() {

    private var currentGsmCallId: String = "gsm-1"
    private var lastRawState: String? = null
    private var callSeq = 0

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        if (!isEnabledProvider()) return

        val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        @Suppress("DEPRECATION")
        val rawNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.trim().orEmpty()

        when (stateStr) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                if (lastRawState != TelephonyManager.EXTRA_STATE_RINGING) {
                    callSeq++
                    currentGsmCallId = "gsm-$callSeq"
                }
                lastRawState = stateStr
                val resolvedName = if (rawNumber.isNotBlank()) {
                    CallContactResolver.resolveCallerName(context, rawNumber)
                } else {
                    "Incoming Call"
                }
                CallEventDispatcher.dispatch(
                    callId = currentGsmCallId,
                    state = "RINGING",
                    callerName = resolvedName,
                    phoneNumber = rawNumber,
                    source = "GSM"
                )
            }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                if (lastRawState == TelephonyManager.EXTRA_STATE_RINGING) {
                    lastRawState = stateStr
                    val resolvedName = if (rawNumber.isNotBlank()) {
                        CallContactResolver.resolveCallerName(context, rawNumber)
                    } else {
                        ""
                    }
                    CallEventDispatcher.dispatch(
                        callId = currentGsmCallId,
                        state = "ACTIVE",
                        callerName = resolvedName,
                        phoneNumber = rawNumber,
                        source = "GSM"
                    )
                }
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                if (lastRawState == TelephonyManager.EXTRA_STATE_RINGING ||
                    lastRawState == TelephonyManager.EXTRA_STATE_OFFHOOK
                ) {
                    lastRawState = stateStr
                    CallEventDispatcher.dispatch(
                        callId = currentGsmCallId,
                        state = "ENDED",
                        callerName = "",
                        phoneNumber = rawNumber,
                        source = "GSM"
                    )
                } else {
                    lastRawState = stateStr
                }
            }
        }
    }

    fun register(context: Context) {
        val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        ContextCompat.registerReceiver(
            context,
            this,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    fun unregister(context: Context) {
        runCatching { context.unregisterReceiver(this) }
    }
}
