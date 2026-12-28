package io.github.focus098xdd.luna.camera;

import android.content.Context;
import android.content.SharedPreferences;

/** Everything the user can set. The activity changes it; the engine gets copies. */
final class Settings implements Cloneable {
    static final int OFF = 0;

    boolean video;
    String lens;
    float zoom;

    // Recording
    int height;
    int fps;
    boolean hevc;
    int quality;
    boolean audio;
    /** 0 off, 1 electronic and optical, 2 only optical. */
    int steady;

    // Exposure
    boolean autoShutter;
    boolean autoIso;
    /** The shutter while filming, in degrees. */
    float angle;
    /** Shows {@link #angle} as a speed. */
    boolean showSpeed;
    /** The shutter for photos. */
    long nanos;
    int iso;
    float ev;
    /** What is automatic stays as it is. */
    boolean lockExposure;

    boolean autoWhite;
    int kelvin;
    int tint;

    boolean autoFocus;
    /** 0 is far away, 1 as near as the lens goes. */
    float focus;

    // Photos
    boolean raw;
    /** Index into {@link Lens#SHAPES}. */
    int shape;
    /** 0 off, 1 on, 2 automatic; while filming, any but 0 is a steady light. */
    int flash;

    // The viewfinder
    boolean zebra;
    int zebraLevel;
    boolean peaking;
    int peakingColor;
    boolean falseColor;
    boolean guides;
    /** Index into the frame guides. */
    int guide;
    /** 0 off, 1 thirds, 2 crosshair. */
    int grid;
    /** Shows how far the device is from level. */
    boolean level;
    /** The part of the picture to keep things in, in percent; 0 for none. */
    int safeArea;
    boolean lut;
    /** Index of a built-in LUT, or -1 for the imported one. */
    int lutIndex;
    /** Saves the LUT's look in photos and films, instead of only showing it. */
    boolean bakeLut;

    static Settings load(Context context) {
        SharedPreferences saved = preferences(context);
        Settings s = new Settings();
        s.video = saved.getBoolean("video", true);
        s.lens = saved.getString("lens", "");
        s.zoom = 1;
        s.height = saved.getInt("height", 1080);
        s.fps = saved.getInt("fps", 30);
        s.hevc = saved.getBoolean("hevc", true);
        s.quality = saved.getInt("quality", 2);
        s.audio = saved.getBoolean("audio", true);
        s.steady = saved.getInt("steady", 1);
        s.autoShutter = saved.getBoolean("autoShutter", true);
        s.autoIso = saved.getBoolean("autoIso", true);
        s.angle = saved.getFloat("angle", 180);
        s.showSpeed = saved.getBoolean("showSpeed", false);
        s.nanos = saved.getLong("nanos", 1_000_000_000L / 125);
        s.iso = saved.getInt("iso", 200);
        s.ev = 0;
        s.autoWhite = saved.getBoolean("autoWhite", true);
        s.kelvin = saved.getInt("kelvin", 5600);
        s.tint = saved.getInt("tint", 0);
        s.autoFocus = true;
        s.raw = saved.getBoolean("raw", false);
        s.shape = saved.getInt("shape", 0);
        s.flash = OFF;
        s.zebra = saved.getBoolean("zebra", false);
        s.zebraLevel = saved.getInt("zebraLevel", 95);
        s.peaking = saved.getBoolean("peaking", false);
        s.peakingColor = saved.getInt("peakingColor", 0);
        s.guides = saved.getBoolean("guides", false);
        s.guide = saved.getInt("guide", 0);
        s.grid = saved.getInt("grid", 1);
        s.level = saved.getBoolean("level", true);
        s.safeArea = saved.getInt("safeArea", 0);
        s.lut = saved.getBoolean("lut", false);
        s.lutIndex = saved.getInt("lutIndex", 0);
        s.bakeLut = saved.getBoolean("bakeLut", false);
        return s;
    }

    /** Leaves out what belongs to one scene: zoom, focus, light, exposure compensation and lock, and false color. */
    void save(Context context) {
        preferences(context).edit().putBoolean("video", video).putString("lens", lens).putInt("height", height).putInt("fps", fps)
                .putBoolean("hevc", hevc).putInt("quality", quality).putBoolean("audio", audio).putInt("steady", steady)
                .putBoolean("autoShutter", autoShutter).putBoolean("autoIso", autoIso).putFloat("angle", angle)
                .putBoolean("showSpeed", showSpeed).putLong("nanos", nanos).putInt("iso", iso).putBoolean("autoWhite", autoWhite)
                .putInt("kelvin", kelvin).putInt("tint", tint).putBoolean("raw", raw).putInt("shape", shape).putBoolean("zebra", zebra)
                .putInt("zebraLevel", zebraLevel).putBoolean("peaking", peaking).putInt("peakingColor", peakingColor)
                .putBoolean("guides", guides).putInt("guide", guide).putInt("grid", grid).putBoolean("level", level).putInt("safeArea", safeArea)
                .putBoolean("lut", lut).putInt("lutIndex", lutIndex).putBoolean("bakeLut", bakeLut).apply();
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("camera", Context.MODE_PRIVATE);
    }

    Settings copy() {
        try {
            return (Settings) clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    boolean savesLut() {
        return lut && bakeLut;
    }

    /** The shutter that was set, for what is being taken. */
    long shutter() {
        return video ? Exposure.nanos(angle, fps) : nanos;
    }

    /** What the camera has to be set up again for. */
    String setup() {
        return video + "/" + lens + "/" + (video ? height + "/" + fps + "/" + hevc + "/" + quality + "/" + savesLut() : raw + "/" + shape);
    }
}
