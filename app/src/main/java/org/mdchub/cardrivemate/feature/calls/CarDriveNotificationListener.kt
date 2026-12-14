package org.mdchub.cardrivemate.feature.calls

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.atomic.AtomicReference

/**
 * Hand Phone (Honor X7): detects incoming WhatsApp / WhatsApp Business calls.
 * Car Phone (ZmBIZI Z2): triggers Google Maps' Exit Navigation notification action remotely.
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
        sbn ?: return
        WhatsappCallMonitor.onNotificationPosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        WhatsappCallMonitor.onNotificationRemoved(sbn)
    }

    companion object {
        private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"
        private val instanceRef = AtomicReference<CarDriveNotificationListener?>(null)

        fun isConnected(): Boolean = instanceRef.get() != null

        fun hasActiveMapsNavigation(): Boolean {
            val service = instanceRef.get() ?: return false
            val notifications = runCatching { service.activeNotifications }.getOrNull() ?: return false
            return notifications.any { sbn ->
                sbn.packageName == GOOGLE_MAPS_PACKAGE &&
                    (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 &&
                    collectNotificationActions(sbn.notification).isNotEmpty()
            }
        }

        fun tryExitGoogleMapsNavigation(): Boolean {
            val service = instanceRef.get() ?: return false
            val notifications = runCatching { service.activeNotifications }.getOrNull() ?: return false
            for (sbn in notifications) {
                if (sbn.packageName != GOOGLE_MAPS_PACKAGE) continue
                val notification = sbn.notification ?: continue
                val actions = collectNotificationActions(notification)
                for (action in actions) {
                    val title = action.title?.toString()?.lowercase().orEmpty()
                    if (
                        title.contains("exit") ||
                        title.contains("stop") ||
                        title.contains("cancel") ||
                        title.contains("close")
                    ) {
                        val sent = runCatching { action.actionIntent?.send() }.isSuccess
                        if (sent) return true
                    }
                }
                // Fallback: Google Maps ongoing turn-by-turn notification typically exposes 1 exit action
                if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 && actions.size == 1) {
                    val sent = runCatching { actions.first().actionIntent?.send() }.isSuccess
                    if (sent) return true
                }
            }
            return false
        }

        private fun collectNotificationActions(notification: Notification): List<Notification.Action> {
            val list = mutableListOf<Notification.Action>()
            notification.actions?.let { list.addAll(it) }
            runCatching {
                Notification.WearableExtender(notification).actions.forEach { action ->
                    if (list.none { it.title == action.title }) {
                        list.add(action)
                    }
                }
            }
            return list
        }
    }
}
