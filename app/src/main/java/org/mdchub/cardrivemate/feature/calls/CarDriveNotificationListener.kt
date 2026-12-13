package org.mdchub.cardrivemate.feature.calls

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Monitors incoming WhatsApp / WhatsApp Business call notifications on the Hand Phone (Honor X7).
 * Call extraction & bridge dispatch will be wired in Phase 5.
 */
class CarDriveNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Phase 5 will filter WhatsApp / WhatsApp Business ongoing call notifications.
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // Phase 5 will handle call dismissal events.
    }
}
