package com.example.luna.feature.controlcenter

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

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
class NotificationReader(private val context: Context) : NotificationListenerService() {

    private var callbacks = mutableListOf<(StatusBarNotification) -> Unit>()

    fun registerListener(callback: (StatusBarNotification) -> Unit) {
        callbacks.add(callback)
    }

    fun unregisterListener(callback: (StatusBarNotification) -> Unit) {
        callbacks.remove(callback)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: android.service.notification.NotificationListenerService.RankingMap?) {
        super.onNotificationPosted(sbn, rankingMap)
        callbacks.forEach { it(sbn) }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
        // Frame: removal is observed; feed updates are handled by NotificationFeed.
    }

    fun release() {
        callbacks.clear()
    }
}
