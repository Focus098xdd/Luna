package io.github.focus098xdd.luna.camera;

import static android.hardware.camera2.CameraCharacteristics.*;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.SizeF;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One of the device's cameras, and what it can do. */
final class Lens {
    private static final int[] HEIGHTS = { 4320, 2160, 1080, 720 };
    private static final int[] RATES = { 24, 25, 30, 48, 50, 60 };
    /** The shapes of photos, width / height, and what they are called. */
    static final float[] SHAPES = { 4 / 3f, 16 / 9f, 1 };
    static final String[] SHAPE_NAMES = { "4:3", "16:9", "1:1" };

    final String id;
    final CameraCharacteristics info;
    final boolean front;
    /** As for a 35 mm film camera, or 0 if unknown. */
    final int millimeters;
    final int orientation;
    final Rect active;
    /** Shutter and ISO can be set. */
    final boolean manual;
    final boolean raw;
    final boolean flash;
    final boolean canSteady;
    final boolean canSteadyOptically;
    final Range<Integer> iso;
    /** How much the picture can still be brightened after the sensor, in percent; null if it can't. */
    private final Range<Integer> boost;
    /** The highest ISO of each sensor that the zoom changes between, by camera id; empty if there is only this one. */
    private final Map<String, Integer> sensors = new HashMap<>();
    final Range<Long> exposure;
    final Range<Integer> evSteps;
    final float evStep;
    /** The nearest focus in diopters (1 / meters), or 0 if it can't be set. */
    final float nearest;
    final float minZoom;
    final float maxZoom;
    /** Turns a color temperature into gains; null when the camera can't take them. */
    final WhiteBalance balance;
    private final StreamConfigurationMap map;

    private Lens(String id, CameraCharacteristics info) {
        this.id = id;
        this.info = info;
        map = info.get(SCALER_STREAM_CONFIGURATION_MAP);
        front = Integer.valueOf(CameraMetadata.LENS_FACING_FRONT).equals(info.get(LENS_FACING));
        orientation = or(info.get(SENSOR_ORIENTATION), 90);
        active = info.get(SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        iso = info.get(SENSOR_INFO_SENSITIVITY_RANGE);
        exposure = info.get(SENSOR_INFO_EXPOSURE_TIME_RANGE);
        boost = info.get(CONTROL_POST_RAW_SENSITIVITY_BOOST_RANGE);
        manual = can(info, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) && iso != null && exposure != null;
        raw = can(info, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW) && largest(map.getOutputSizes(ImageFormat.RAW_SENSOR), 0) != null;
        flash = or(info.get(FLASH_INFO_AVAILABLE), false);
        canSteady = has(info.get(CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES), CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON);
        canSteadyOptically = has(info.get(LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION), CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON);
        evSteps = or(info.get(CONTROL_AE_COMPENSATION_RANGE), new Range<>(0, 0));
        evStep = or(info.get(CONTROL_AE_COMPENSATION_STEP), new Rational(1, 1)).floatValue();
        nearest = has(info.get(CONTROL_AF_AVAILABLE_MODES), CameraMetadata.CONTROL_AF_MODE_OFF)
                ? or(info.get(LENS_INFO_MINIMUM_FOCUS_DISTANCE), 0f) : 0;
        Range<Float> zoom = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? info.get(CONTROL_ZOOM_RATIO_RANGE) : null;
        minZoom = zoom == null ? 1 : zoom.getLower();
        maxZoom = zoom == null ? or(info.get(SCALER_AVAILABLE_MAX_DIGITAL_ZOOM), 1f) : zoom.getUpper();
        float[] focal = info.get(LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF sensor = info.get(SENSOR_INFO_PHYSICAL_SIZE);
        millimeters = focal == null || focal.length == 0 || sensor == null || sensor.getWidth() == 0 ? 0
                : (int) Math.round(focal[0] * 43.27 / Math.hypot(sensor.getWidth(), sensor.getHeight()));
        balance = can(info, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING) ? balance(info) : null;
    }

    private static WhiteBalance balance(CameraCharacteristics info) {
        ColorSpaceTransform first = info.get(SENSOR_COLOR_TRANSFORM1);
        Integer light = info.get(SENSOR_REFERENCE_ILLUMINANT1);
        if (first == null || light == null) return null;
        ColorSpaceTransform second = info.get(SENSOR_COLOR_TRANSFORM2);
        Byte secondLight = info.get(SENSOR_REFERENCE_ILLUMINANT2);
        double[] one = matrix(info.get(SENSOR_CALIBRATION_TRANSFORM1), first);
        double kelvin = WhiteBalance.illuminant(light);
        return second == null || secondLight == null ? new WhiteBalance(one, kelvin, one, kelvin)
                : new WhiteBalance(one, kelvin, matrix(info.get(SENSOR_CALIBRATION_TRANSFORM2), second), WhiteBalance.illuminant(secondLight));
    }

    /** {@code color}, then this device's own {@code calibration}. */
    private static double[] matrix(ColorSpaceTransform calibration, ColorSpaceTransform color) {
        double[] result = new double[9];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                if (calibration == null) result[row * 3 + column] = color.getElement(column, row).doubleValue();
                else for (int i = 0; i < 3; i++) {
                    result[row * 3 + column] += calibration.getElement(i, row).doubleValue() * color.getElement(column, i).doubleValue();
                }
            }
        }
        return result;
    }

    /** The cameras an app may use, those on the back first. */
    static List<Lens> all(CameraManager manager) throws CameraAccessException {
        List<Lens> lenses = new ArrayList<>();
        for (String id : manager.getCameraIdList()) {
            CameraCharacteristics info = manager.getCameraCharacteristics(id);
            if (!can(info, CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE)
                    || info.get(SCALER_STREAM_CONFIGURATION_MAP) == null || info.get(SENSOR_INFO_ACTIVE_ARRAY_SIZE) == null) continue; // measures depth only
            Lens lens = new Lens(id, info);
            boolean known = false; // the same lens again, alone and as a part of the main camera
            for (Lens each : lenses) known |= each.front == lens.front && each.millimeters == lens.millimeters && lens.millimeters > 0;
            if (known) continue;
            lenses.add(lens);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) for (String each : info.getPhysicalCameraIds()) {
                Range<Integer> range = manager.getCameraCharacteristics(each).get(SENSOR_INFO_SENSITIVITY_RANGE);
                if (range != null) lens.sensors.put(each, range.getUpper());
            }
        }
        lenses.sort((left, right) -> Boolean.compare(left.front, right.front));
        return lenses;
    }

    // ---- ISO ----

    /**
     * The highest ISO of the sensor that took {@code result}. {@link #iso} is only the main one's: the Edge 50's telephoto
     * stops at 1600 and its ultra-wide at 800, and they do so without a word. Null, or a camera that doesn't tell which
     * sensor it was, gives the lowest of them.
     */
    int sensorIso(CaptureResult result) {
        String id = result == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ? null : result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
        Integer most = id == null ? null : sensors.get(id);
        if (most != null) return most;
        return sensors.isEmpty() ? iso == null ? 0 : iso.getUpper() : Collections.min(sensors.values());
    }

    /** Asks for {@code total}: from the sensor as far as it goes, and the rest from brightening its picture. */
    void setIso(CaptureRequest.Builder request, int total, int sensorIso) {
        int sensor = boost == null ? total : Exposure.sensorPart(total, sensorIso, boost.getUpper());
        request.set(CaptureRequest.SENSOR_SENSITIVITY, sensor);
        if (boost != null) request.set(CaptureRequest.CONTROL_POST_RAW_SENSITIVITY_BOOST, boost.clamp(Exposure.boost(total, sensor)));
    }

    /** The ISO the viewfinder can go up to, to show how bright a long exposure will be. */
    int shownIso() {
        return boost == null ? iso.getUpper() : iso.getUpper() * (boost.getUpper() / 100);
    }

    /** The device has a chip for HEVC; in software it can't keep up with a camera. */
    static boolean hasHevc() {
        for (MediaCodecInfo each : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (!each.isEncoder() || !Arrays.asList(each.getSupportedTypes()).contains(MediaFormat.MIMETYPE_VIDEO_HEVC)) continue;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? each.isHardwareAccelerated() : !each.getName().startsWith("OMX.google.")) return true;
        }
        return false;
    }

    // ---- Sizes ----

    /** The heights it records in, from large to small: 2160 for 4K. */
    List<Integer> heights() {
        List<Integer> heights = new ArrayList<>();
        for (int each : HEIGHTS) if (has(map.getOutputSizes(MediaRecorder.class), video(each))) heights.add(each);
        return heights;
    }

    static Size video(int height) {
        return new Size(height * 16 / 9, height);
    }

    /** The frame rates it reaches at this height. */
    List<Integer> rates(int height) {
        List<Integer> rates = new ArrayList<>();
        long shortest = map.getOutputMinFrameDuration(MediaRecorder.class, video(height));
        int fastest = 0;
        for (Range<Integer> each : ranges()) fastest = Math.max(fastest, each.getUpper());
        for (int each : RATES) {
            if ((steady(each) || manual && each <= fastest) && 1e9 / each >= shortest * 0.98) rates.add(each);
        }
        return rates;
    }

    /** Android's automatic exposure can hold this frame rate. */
    boolean steady(int rate) {
        for (Range<Integer> each : ranges()) if (each.getLower() == rate && each.getUpper() == rate) return true;
        return false;
    }

    /** The frame rates for photos: slow ones too, for the dark. */
    Range<Integer> photoRates() {
        Range<Integer> best = null;
        for (Range<Integer> each : ranges()) {
            if (best == null || each.getUpper() > best.getUpper() && best.getUpper() < 30
                    || each.getUpper().equals(best.getUpper()) && each.getLower() < best.getLower()) best = each;
        }
        return best;
    }

    private Range<Integer>[] ranges() {
        return info.get(CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
    }

    /** @param shape index into {@link #SHAPES}; one this camera doesn't have gives its largest photo */
    Size photo(int shape) {
        Size same = largest(map.getOutputSizes(ImageFormat.JPEG), SHAPES[shape]);
        return same != null ? same : largest(map.getOutputSizes(ImageFormat.JPEG), 0);
    }

    boolean hasShape(int shape) {
        return largest(map.getOutputSizes(ImageFormat.JPEG), SHAPES[shape]) != null;
    }

    Size rawPhoto() {
        return largest(map.getOutputSizes(ImageFormat.RAW_SENSOR), 0);
    }

    /** A photo while filming: of the film's shape, and no larger, which cameras must manage at the same time. */
    Size photoIn(Size video) {
        return largest(within(map.getOutputSizes(ImageFormat.JPEG), video), shape(video));
    }

    /** What the viewfinder gets: of the same shape as {@code shot}, and no larger than {@code most}. */
    Size preview(Size shot, Size most) {
        Size[] sizes = within(map.getOutputSizes(SurfaceTexture.class), most);
        Size same = largest(sizes, shape(shot));
        return same != null ? same : largest(sizes, 0);
    }

    static float shape(Size size) {
        return size.getWidth() / (float) size.getHeight();
    }

    private static Size[] within(Size[] sizes, Size most) {
        List<Size> result = new ArrayList<>();
        for (Size each : sizes) if (each.getWidth() <= most.getWidth() && each.getHeight() <= most.getHeight()) result.add(each);
        return result.toArray(new Size[0]);
    }

    /** @param shape width / height, or 0 for any */
    private static Size largest(Size[] sizes, float shape) {
        Size best = null;
        if (sizes != null) for (Size each : sizes) {
            if (shape != 0 && Math.abs(shape(each) - shape) > 0.02f) continue;
            if (best == null || (long) each.getWidth() * each.getHeight() > (long) best.getWidth() * best.getHeight()) best = each;
        }
        return best;
    }

    // ---- Characteristics ----

    private static boolean can(CameraCharacteristics info, int capability) {
        return has(info.get(REQUEST_AVAILABLE_CAPABILITIES), capability);
    }

    static boolean has(int[] values, int value) {
        if (values != null) for (int each : values) if (each == value) return true;
        return false;
    }

    private static boolean has(Size[] sizes, Size size) {
        if (sizes != null) for (Size each : sizes) if (each.equals(size)) return true;
        return false;
    }

    private static <T> T or(T value, T other) {
        return value == null ? other : value;
    }
}
