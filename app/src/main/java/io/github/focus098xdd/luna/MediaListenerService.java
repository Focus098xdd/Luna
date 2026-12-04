package io.github.focus098xdd.luna;

import android.content.ComponentName;
import android.content.Context;
import android.service.notification.NotificationListenerService;

/**
 * Exists only so the control center may call MediaSessionManager.getActiveSessions(): Android
 * allows that for apps whose notification listener is enabled. Luna never reads or touches
 * notifications. The control center enables it through root
 * ({@code cmd notification allow_listener}).
 */
public class MediaListenerService extends NotificationListenerService {
    static ComponentName component(Context context) {
        return new ComponentName(context, MediaListenerService.class);
    }
}
