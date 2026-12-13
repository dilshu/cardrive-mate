package org.mdchub.cardrivemate.feature.calls

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.atomic.AtomicReference

/**
 * Hand Phone (Honor X7): detects incoming WhatsApp / WhatsApp Business calls (Phase 5).
 * Car Phone (ZmBIZI Z2): allows remote Exit Navigation action on Google Maps when requested.
 */
class CarDriveNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instanceRef.set(this)
    }

    override fun onListenerDisconnected() {
        instanceRef.compareAndSet(this, null)
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        instanceRef.compareAndSet(this, null)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Phase 5 will filter WhatsApp / WhatsApp Business ongoing call notifications.
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // Phase 5 will handle call dismissal events.
    }

    companion object {
        private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
        private val instanceRef = AtomicReference<CarDriveNotificationListener?>(null)

        fun tryExitGoogleMapsNavigation(): Boolean {
            val service = instanceRef.get() ?: return false
            val notifications = runCatching { service.activeNotifications }.getOrNull() ?: return false
            for (sbn in notifications) {
                if (sbn.packageName != GOOGLE_MAPS_PACKAGE) continue
                val actions = sbn.notification?.actions ?: continue
                for (action in actions) {
                    val title = action.title?.toString()?.lowercase().orEmpty()
                    if (title.contains("exit") || title.contains("stop")) {
                        val sent = runCatching {
                            action.actionIntent?.send()
                        }.isSuccess
                        if (sent) return true
                    }
                }
            }
            return false
        }
    }
}
