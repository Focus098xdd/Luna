package com.example.luna.feature.controlcenter

import android.service.notification.StatusBarNotification
import com.example.luna.common.LunaEvent

/**
 * Sanitized in-app notification feed.
 *
 * Translates raw StatusBarNotifications into a display-safe form. Frame only:
 * stores notifications in memory; no UI list is implemented.
 */
class NotificationFeed(private val reader: NotificationReader) {

    private val notifications = mutableListOf<FeedItem>()

    init {
        reader.registerListener { sbn ->
            notifications.add(FeedItem.from(sbn))
        }
    }

    fun all(): List<FeedItem> = notifications.toList()

    /** Clear the in-app feed (does not dismiss system notifications). */
    fun clear() {
        notifications.clear()
    }

    data class FeedItem(
        val key: String,
        val packageName: String,
        val title: String?,
        val text: String?,
        val postedAt: Long,
        val isOngoing: Boolean
    ) {
        companion object {
            fun from(sbn: StatusBarNotification): FeedItem {
                val extras = sbn.notification.extras
                return FeedItem(
                    key = sbn.key,
                    packageName = sbn.packageName,
                    title = extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString(),
                    text = extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString(),
                    postedAt = sbn.postTime,
                    isOngoing = (sbn.notification.flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0
                )
            }
        }
    }
}
