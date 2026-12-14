package org.mdchub.cardrivemate.feature.calls

import android.app.Notification
import android.service.notification.StatusBarNotification
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal object WhatsappCallMonitor {

    private val enabled = AtomicBoolean(false)
    private val activeNotifKey = AtomicReference<String?>(null)

    fun setEnabled(isEnabled: Boolean) {
        enabled.set(isEnabled)
        if (!isEnabled) {
            activeNotifKey.set(null)
        }
    }

    fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!enabled.get()) return
        val notification = sbn.notification ?: return
        val extras = notification.extras

        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val actions = notification.actions?.mapNotNull { it.title?.toString() }.orEmpty()
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0

        val parsed = WhatsappNotificationParser.parse(
            packageName = sbn.packageName,
            category = notification.category,
            isOngoing = isOngoing,
            title = title,
            text = text,
            actionTitles = actions
        ) ?: return

        val key = "wa-${sbn.key}"
        activeNotifKey.set(sbn.key)
        CallEventDispatcher.dispatch(
            callId = key,
            state = parsed.state,
            callerName = parsed.callerName,
            phoneNumber = "",
            source = parsed.callTypeLabel
        )
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (!enabled.get()) return
        val currentKey = activeNotifKey.get() ?: return
        if (sbn.key == currentKey && activeNotifKey.compareAndSet(currentKey, null)) {
            CallEventDispatcher.dispatch(
                callId = "wa-$currentKey",
                state = "ENDED",
                callerName = "",
                phoneNumber = "",
                source = "WhatsApp"
            )
        }
    }
}
