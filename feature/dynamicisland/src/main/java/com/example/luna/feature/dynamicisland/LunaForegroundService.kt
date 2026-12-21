package com.example.luna.feature.dynamicisland

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/**
 * Foreground service backing LunaDynamicIsland's ongoing activity.
 *
 * Runs with a visible notification so the system does not kill ongoing work.
 * Frame only: notification channel/content are placeholders; no live panel
 * content is pushed to the overlay here.
 */
class LunaForegroundService(private val context: Context) : Service() {

    private val notificationManager = NotificationManagerCompat.from(context)
    private var started = false

    companion object {
        const val CHANNEL_ID = "luna_dynamic_island"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.example.luna.feature.dynamicisland.STOP"
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return android.app.Service.START_NOT_STICKY
        }
        if (!started) {
            started = true
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        return android.app.Service.START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        started = false
        super.onDestroy()
    }

    fun stop() {
        stopSelf()
    }

    private fun createChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                CHANNEL_ID,
                "Luna Dynamic Island",
                android.app.NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, LunaForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle("Luna Dynamic Island")
            .setContentText("Ongoing activity")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .build()
    }
}
