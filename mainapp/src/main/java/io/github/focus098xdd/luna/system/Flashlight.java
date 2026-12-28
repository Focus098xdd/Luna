package io.github.focus098xdd.luna.system;

import android.content.Context;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;

/** The light of the back camera. Android turns it off when the process that turned it on ends. */
public final class Flashlight {
    private Flashlight() { }

    /** Turns it on, or off if it is on; nothing without a light or while a camera is in use. */
    public static void toggle(Context context) {
        CameraManager cameras = context.getSystemService(CameraManager.class);
        try {
            for (String id : cameras.getCameraIdList()) {
                CameraCharacteristics about = cameras.getCameraCharacteristics(id);
                Integer facing = about.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK
                        || !Boolean.TRUE.equals(about.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) continue;
                toggle(cameras, id);
                return;
            }
        } catch (CameraAccessException | RuntimeException ignored) { }
    }

    private static void toggle(CameraManager cameras, String id) {
        // A new callback is told at once how the light is now.
        cameras.registerTorchCallback(new CameraManager.TorchCallback() {
            @Override public void onTorchModeChanged(String changed, boolean isOn) {
                if (!changed.equals(id)) return;
                cameras.unregisterTorchCallback(this);
                try {
                    cameras.setTorchMode(id, !isOn);
                } catch (CameraAccessException | RuntimeException ignored) { }
            }

            @Override public void onTorchModeUnavailable(String unavailable) {
                if (unavailable.equals(id)) cameras.unregisterTorchCallback(this);
            }
        }, new Handler(Looper.getMainLooper()));
    }
}
