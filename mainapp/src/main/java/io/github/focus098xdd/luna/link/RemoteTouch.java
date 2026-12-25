package io.github.focus098xdd.luna.link;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.graphics.Path;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

import androidx.annotation.NonNull;

import com.example.luna.feature.link.RemoteInput;
import com.example.luna.feature.link.RemoteStroke;

import java.util.List;

/** Does what a linked device's user does on their picture of this screen, through Luna's accessibility service. */
public final class RemoteTouch implements RemoteInput {
    private final AccessibilityService service;
    private final Handler main = new Handler(Looper.getMainLooper());

    public RemoteTouch(AccessibilityService service) {
        this.service = service;
    }

    @SuppressWarnings("deprecation") // the whole screen, bars included, like the picture
    @Override public void gesture(@NonNull List<RemoteStroke> strokes) {
        main.post(() -> {
            if (isLocked()) return;
            Point size = new Point();
            service.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size);
            GestureDescription.Builder gesture = new GestureDescription.Builder();
            for (RemoteStroke stroke : strokes) {
                Path path = new Path();
                for (int i = 0; i < stroke.points.length; i += 2) {
                    float x = stroke.points[i] * (size.x - 1);
                    float y = stroke.points[i + 1] * (size.y - 1);
                    if (i == 0) path.moveTo(x, y);
                    else path.lineTo(x, y);
                }
                gesture.addStroke(new GestureDescription.StrokeDescription(path, stroke.startMillis, stroke.durationMillis));
            }
            service.dispatchGesture(gesture.build(), null, null);
        });
    }

    @Override public void button(@NonNull String name) {
        main.post(() -> {
            if (isLocked()) return;
            switch (name) {
                case "back": service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); break;
                case "home": service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); break;
                case "recents": service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS); break;
                default: break;
            }
        });
    }

    /** A locked device stays locked. */
    private boolean isLocked() {
        return service.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
}
