package net.prototux.aare.mirror

import android.app.PendingIntent
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import net.prototux.aare.R
import net.prototux.aare.service.ProjectionService

/** No screen of its own: shows Android's question about sharing the screen, and hands the answer to the service. */
class LunaCastActivity : ComponentActivity() {
    private val ask = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.takeIf { r.resultCode == RESULT_OK }?.let { ProjectionService.giveAudioConsent(this, r.resultCode, it) }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
        if (savedInstanceState != null) return // the question is still open
        val mpm = getSystemService(MediaProjectionManager::class.java)
        ask.launch(if (Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) else mpm.createScreenCaptureIntent())
    }

    companion object {
        private const val NOTIFICATION = 3
        private const val CHANNEL = "lunacast"

        /** From the car, Android may not let the question open by itself: then it waits in a notification. */
        fun start(context: Context) {
            val intent = Intent(context, LunaCastActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (context is android.app.Activity) { context.startActivity(intent); return }
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.lunacast), NotificationManager.IMPORTANCE_HIGH))
            nm.notify(NOTIFICATION, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification).setAutoCancel(true)
                .setContentTitle(context.getString(R.string.lunacast)).setContentText(context.getString(R.string.lunacast_start))
                .setContentIntent(PendingIntent.getActivity(context, 3, intent, PendingIntent.FLAG_IMMUTABLE)).build())
            runCatching { context.startActivity(intent) }
        }
    }
}
