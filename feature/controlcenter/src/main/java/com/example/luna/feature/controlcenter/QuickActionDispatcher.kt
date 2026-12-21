package com.example.luna.feature.controlcenter

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationManagerCompat

/**
 * Dispatches quick actions from the control center.
 *
 * Uses public Android APIs (NotificationManager, documented intents) where
 * available. Unsupported controls are reported as unavailable so they can
 * remain optional rather than crashing on restricted devices.
 */
class QuickActionDispatcher(private val context: Context) {

    private val notificationManager = NotificationManagerCompat.from(context)

    /** Dismiss a posted notification by key (public API). */
    fun cancelNotification(key: String) {
        notificationManager.cancel(key.hashCode().toInt(), 0)
    }

    /** Fire a documented intent action if the device can resolve it. */
    fun dispatchIntent(action: String): Boolean {
        val intent = Intent(action)
        return context.packageManager.resolveActivity(intent, 0) != null
    }

    /** Whether the device can perform a toggle via a public settings intent. */
    fun canToggle(settingAction: String): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && dispatchIntent(settingAction)
}
