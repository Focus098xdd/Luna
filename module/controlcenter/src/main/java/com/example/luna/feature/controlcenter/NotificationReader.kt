package com.example.luna.feature.controlcenter

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Notification reader service.
 *
 * Declared in manifest with BIND_NOTIFICATION_LISTENER_SERVICE permission
 * and the android.service.notification.NotificationListenerService intent
 * filter. User grants Notification Access in Settings.
 *
 * Frame only: callbacks capture posted/removed notifications; no UI feed is
 * implemented here.
 */
class NotificationReader : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: android.service.notification.NotificationListenerService.RankingMap?) {
        super.onNotificationPosted(sbn, rankingMap)
        callbacks.forEach { it(sbn) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
        // Frame: removal is observed; feed updates are handled by NotificationFeed.
    }

    // Android creates the service itself, so listeners live here rather than on an instance.
    companion object {
        private val callbacks = CopyOnWriteArrayList<(StatusBarNotification) -> Unit>()

        fun registerListener(callback: (StatusBarNotification) -> Unit) {
            callbacks.add(callback)
        }

        fun release() {
            callbacks.clear()
        }
    }
}
