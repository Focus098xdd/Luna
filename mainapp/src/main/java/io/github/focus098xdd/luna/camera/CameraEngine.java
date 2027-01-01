package io.github.focus098xdd.luna.camera;

import static android.hardware.camera2.CaptureRequest.*;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.DngCreator;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.RggbChannelVector;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaActionSound;
import android.media.MediaCodec;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import io.github.focus098xdd.luna.R;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Runs the camera: the viewfinder, photos and films. Everything happens on its own thread; the listener hears of it on
 * the main thread. A film goes from the camera straight to the phone's encoder, unless a LUT is saved with it: then
 * {@link Viewfinder} draws it.
 */
final class CameraEngine {
    static final String TAG = "LunaCamera";
    /** Longer exposures only count for the photo: the viewfinder should move. */
    private static final long LONGEST_SHOWN = 1_000_000_000L / 15;
    private static final long KEEP_FREE = 200L << 20;
    private static final Object FILM = new Object();

    interface Listener {
        void onReadings(Readings now);

        /** @param since SystemClock.elapsedRealtime when it began, or 0: it ended */
        void onRecording(long since);

        void onTaken();

        void onSaved(Uri uri, boolean video);

        void onProblem(int message);
    }

    /** What the camera does at the moment. */
    static final class Readings {
        long nanos;
        int iso;
        float aperture;
        /** 0 far away to 1 near, or -1 if the lens doesn't say. */
        float focus = -1;
        /** 0 if unknown. */
        int kelvin;
        int tint;
        /** The touched place: 0 nothing, 1 focusing, 2 sharp, 3 not sharp. */
        int aim;
        int dropped;
    }

    private final Context context;
    private final Viewfinder view;
    private final Listener listener;
    private final CameraManager manager;
    private final Shots shots;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler handler;
    private final HandlerThread thread;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MediaActionSound sound = new MediaActionSound();
    /** Only on the main thread: the settings that wait for the camera's thread. */
    private Runnable next;

    // Only on the camera's thread:
    private Settings now;
    private Lens lens;
    private Lut lut;
    private SurfaceTexture texture;
    private CameraDevice device;
    private CameraCaptureSession session;
    /** Grows with every opening, so that what an earlier one still sends is known. */
    private int opening;
    private boolean isOpening;
    private Surface preview;
    private Surface film;
    private Size filmSize;
    private ImageReader photos;
    private ImageReader raws;
    private final Exposure exposure = new Exposure();
    private MeteringRectangle[] aim;
    private boolean locked;
    private int aimState;
    private long aimedAt;
    private ColorSpaceTransform colors;
    private CaptureResult last;
    private long lastReading;
    /** How far the sensor in use goes; the zoom may change to another one. */
    private int sensorIso;
    private MediaRecorder recorder;
    private Uri recording;
    private ParcelFileDescriptor recordingFile;
    private long lastFrame;
    private int dropped;
    /** Pictures under way, raw ones too: more than two would only wait. */
    private int taking;

    CameraEngine(Context context, Viewfinder view, Listener listener) {
        this.context = context;
        this.view = view;
        this.listener = listener;
        manager = context.getSystemService(CameraManager.class);
        shots = new Shots(context);
        thread = new HandlerThread("camera");
        thread.start();
        handler = new Handler(thread.getLooper());
        sound.load(MediaActionSound.SHUTTER_CLICK);
    }

    // ---- From the main thread ----

    /** Uses these settings from now on, with this lens; {@code texture} is the viewfinder's. */
    void use(Settings settings, Lens lens, Lut lut, SurfaceTexture texture) {
        if (next != null) handler.removeCallbacks(next); // a finger on a ruler sends more than the camera can follow
        next = () -> {
            boolean same = now != null && this.lens == lens && this.texture == texture;
            String before = now == null ? null : now.setup();
            now = settings;
            this.lens = lens;
            this.lut = lut;
            this.texture = texture;
            if (!same || device == null && !isOpening) open();
            else if (device == null) return; // it looks at the settings once it is open
            else if (!before.equals(now.setup())) startSession(true);
            else repeat();
        };
        handler.post(next);
    }

    /** Lets go of the camera. A film under way is saved. */
    void close() {
        if (next != null) handler.removeCallbacks(next);
        CountDownLatch done = new CountDownLatch(1);
        long until = SystemClock.elapsedRealtime() + 2000;
        handler.post(new Runnable() {
            @Override public void run() {
                if (taking > 0 && SystemClock.elapsedRealtime() < until) { // closing would throw these photos away
                    handler.postDelayed(this, 30);
                    return;
                }
                closeDevice();
                now = null;
                done.countDown();
            }
        });
        try {
            if (!done.await(3, TimeUnit.SECONDS)) Log.w(TAG, "Closing takes long");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void destroy() {
        thread.quitSafely();
        worker.shutdown();
        sound.release();
    }

    /** Focuses and meters on a point of the upright picture, 0..1 from its top left. */
    void aim(float x, float y, int rotation, boolean lock) {
        handler.post(() -> {
            if (session == null) return;
            Rect active = lens.active;
            float[] at = Framing.onSensor(x, y, rotation, lens.front, active.width(), active.height(), Lens.shape(shot()));
            Rect crop = crop();
            if (crop != null) { // older versions measure on the whole sensor, not on what the zoom left of it
                at[0] = crop.left + at[0] * crop.width() / active.width();
                at[1] = crop.top + at[1] * crop.height() / active.height();
            }
            int side = Math.min(active.width(), active.height()) / 10;
            int left = Math.max(0, Math.min(active.width() - side, Math.round(at[0]) - side / 2));
            int top = Math.max(0, Math.min(active.height() - side, Math.round(at[1]) - side / 2));
            aim = new MeteringRectangle[] { new MeteringRectangle(left, top, side, side, MeteringRectangle.METERING_WEIGHT_MAX) };
            locked = false;
            aimState = 1;
            aimedAt = SystemClock.elapsedRealtime();
            repeat();
            trigger(CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START);
            handler.removeCallbacks(endAim);
            handler.removeCallbacks(lockAim);
            if (lock) handler.postDelayed(lockAim, 900);
            else handler.postDelayed(endAim, 5000);
        });
    }

    private final Runnable endAim = this::stopAiming;
    private final Runnable lockAim = () -> {
        locked = true;
        repeat();
    };

    /** Back to focusing and metering by itself. */
    void release() {
        handler.post(this::stopAiming);
    }

    private void stopAiming() {
        handler.removeCallbacks(endAim);
        handler.removeCallbacks(lockAim);
        if (aim == null) return;
        aim = null;
        locked = false;
        aimState = 0;
        if (session != null) trigger(CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL);
        repeat();
    }

    /** The picture's average brightness, for when the exposure is set here. */
    void measured(float brightness) {
        handler.post(() -> {
            if (session == null || locked || now.lockExposure || !metersItself()) return;
            long longest = Math.min(lens.exposure.getUpper(), now.video ? 1_000_000_000L / now.fps : LONGEST_SHOWN);
            boolean changed = exposure.meter(brightness, now.ev, now.autoShutter ? 0 : shown().nanos,
                    now.autoIso ? 0 : clampIso(now.iso), Math.min(longest, now.video ? Exposure.nanos(180, now.fps) : 1_000_000_000L / 60),
                    lens.exposure.getLower(), longest, lens.iso.getLower(), lens.iso.getUpper());
            if (changed) repeat();
        });
    }

    // ---- The camera ----

    @SuppressLint("MissingPermission") // the activity asked
    private void open() {
        closeDevice();
        int mine = ++opening;
        isOpening = true;
        last = null;
        colors = null;
        try {
            manager.openCamera(lens.id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice camera) {
                    if (mine != opening || now == null) {
                        camera.close();
                        return;
                    }
                    device = camera;
                    isOpening = false;
                    startSession(true);
                }

                @Override public void onDisconnected(CameraDevice camera) { // another app took it
                    gone(camera, R.string.camera_error_taken);
                }

                @Override public void onError(CameraDevice camera, int error) {
                    Log.w(TAG, "Camera error " + error);
                    gone(camera, R.string.camera_error_open);
                }

                private void gone(CameraDevice camera, int message) {
                    camera.close();
                    if (mine != opening) return;
                    closeDevice();
                    problem(message);
                }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Open", e);
            isOpening = false;
            problem(R.string.camera_error_open);
        }
    }

    private void closeDevice() {
        opening++;
        isOpening = false;
        stopFilm();
        closeSession();
        if (device != null) device.close();
        device = null;
    }

    private void closeSession() {
        handler.removeCallbacks(endAim);
        handler.removeCallbacks(lockAim);
        aim = null;
        locked = false;
        aimState = 0;
        if (session != null) session.close();
        session = null;
        // A photo may still be on its way, or on its way into a file: its reader closes after that.
        for (ImageReader each : new ImageReader[] { photos, raws }) {
            if (each == null) continue;
            if (taking > 0) handler.postDelayed(() -> worker.execute(each::close), 3000);
            else worker.execute(each::close);
        }
        photos = raws = null;
        taking = 0;
        if (film != null) film.release();
        if (preview != null) preview.release();
        film = preview = null;
    }

    /** The size of what is being taken. */
    private Size shot() {
        return now.video ? filmSize : lens.photo(now.shape);
    }

    /** @param withPhotos while filming, photos can be taken too; not every camera has enough outputs for that */
    private void startSession(boolean withPhotos) {
        stopFilm();
        closeSession();
        if (device == null) return;
        sensorIso = lens.sensorIso(null);
        filmSize = Lens.video(now.height);
        boolean drawn = now.video && now.savesLut();
        List<Surface> outputs = new ArrayList<>();
        try {
            Size size = lens.preview(shot(), drawn ? filmSize : new Size(1920, 1080)); // larger may not go together with photos
            texture.setDefaultBufferSize(size.getWidth(), size.getHeight());
            view.setFrame(size, lens.orientation);
            preview = new Surface(texture);
            outputs.add(preview);
            if (now.video) {
                film = MediaCodec.createPersistentInputSurface();
                // A recorder that is thrown away gives the surface its size, which the camera wants to know now.
                File nowhere = new File(context.getCacheDir(), "camera.mp4");
                MediaRecorder first = recorder(false, 0);
                first.setOutputFile(nowhere);
                first.prepare();
                first.release();
                nowhere.delete();
                if (!drawn) outputs.add(film);
            }
            Size photo = now.video ? lens.photoIn(filmSize) : lens.photo(now.shape);
            if (photo != null && (!now.video || withPhotos)) {
                photos = ImageReader.newInstance(photo.getWidth(), photo.getHeight(), ImageFormat.JPEG, 3);
                outputs.add(photos.getSurface());
            }
            if (!now.video && now.raw && lens.raw) {
                raws = ImageReader.newInstance(lens.rawPhoto().getWidth(), lens.rawPhoto().getHeight(), ImageFormat.RAW_SENSOR, 2);
                outputs.add(raws.getSurface());
            }
            int mine = opening;
            device.createCaptureSession(outputs, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession made) {
                    if (mine != opening || preview == null || !outputs.contains(preview)) return;
                    session = made;
                    repeat();
                }

                @Override public void onConfigureFailed(CameraCaptureSession failed) {
                    if (mine != opening || !outputs.contains(preview)) return;
                    Log.w(TAG, "Not configured: " + now.setup() + " photos " + withPhotos);
                    if (now.video && withPhotos) startSession(false);
                    else problem(R.string.camera_error_setup);
                }
            }, handler);
        } catch (CameraAccessException | IOException | RuntimeException e) {
            Log.w(TAG, "Session " + now.setup(), e);
            problem(R.string.camera_error_setup);
        }
    }

    private boolean metersItself() {
        return lens.manual && now.autoIso != now.autoShutter || lens.manual && now.autoIso && now.video && !lens.steady(now.fps);
    }

    private int clampIso(int iso) {
        return lens.iso.clamp(iso);
    }

    /** The shutter and ISO that were set, as the viewfinder can show them. */
    private Exposure shown() {
        return Exposure.within(now.video ? Long.MAX_VALUE : LONGEST_SHOWN, lens.exposure.clamp(now.shutter()), clampIso(now.iso), lens.shownIso());
    }

    /** Sends the settings to the camera, for every frame from now on. */
    private void repeat() {
        if (session == null) return;
        try {
            CaptureRequest.Builder request = device.createCaptureRequest(now.video ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(preview);
            if (recorder != null) {
                request.setTag(FILM);
                if (!now.savesLut()) request.addTarget(film);
            }
            fill(request, false);
            session.setRepeatingRequest(request.build(), results, handler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Repeat", e);
        }
    }

    /** Sends one frame that starts something, such as focusing. */
    private void trigger(CaptureRequest.Key<Integer> key, int value) {
        try {
            CaptureRequest.Builder request = device.createCaptureRequest(now.video ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(preview);
            if (recorder != null && !now.savesLut()) request.addTarget(film);
            fill(request, false);
            request.set(key, value);
            session.capture(request.build(), results, handler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Trigger", e);
        }
    }

    private void fill(CaptureRequest.Builder request, boolean photo) {
        request.set(CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
        boolean light = now.flash != Settings.OFF && lens.flash;
        if (lens.manual && (!now.autoIso || !now.autoShutter || metersItself())) {
            Exposure set = metersItself() ? exposure : shown();
            long nanos = set.nanos;
            int iso = set.iso;
            if (photo && !now.autoShutter) { // the whole exposure, which the viewfinder may only have shown the light of
                nanos = lens.exposure.clamp(now.shutter());
                iso = now.autoIso ? clampIso((int) Math.min(Integer.MAX_VALUE, (double) set.iso * set.nanos / nanos)) : clampIso(now.iso);
            }
            request.set(CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
            request.set(SENSOR_EXPOSURE_TIME, nanos);
            lens.setIso(request, iso, sensorIso);
            request.set(SENSOR_FRAME_DURATION, Math.max(nanos, 1_000_000_000L / (now.video ? now.fps : 30)));
            if (light) request.set(FLASH_MODE, now.video ? CameraMetadata.FLASH_MODE_TORCH : photo ? CameraMetadata.FLASH_MODE_SINGLE : CameraMetadata.FLASH_MODE_OFF);
        } else {
            request.set(CONTROL_AE_MODE, now.video || !light ? CameraMetadata.CONTROL_AE_MODE_ON
                    : now.flash == 1 ? CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH : CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH);
            if (light && now.video) request.set(FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH);
            if (lens.evStep > 0) request.set(CONTROL_AE_EXPOSURE_COMPENSATION, lens.evSteps.clamp(Math.round(now.ev / lens.evStep)));
            request.set(CONTROL_AE_LOCK, locked || now.lockExposure);
            Range<Integer> rates = now.video && lens.steady(now.fps) ? new Range<>(now.fps, now.fps) : now.video ? null : lens.photoRates();
            if (rates != null) request.set(CONTROL_AE_TARGET_FPS_RANGE, rates);
            if (aim != null) request.set(CONTROL_AE_REGIONS, aim);
        }

        int[] focusing = lens.info.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        int following = now.video ? CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO : CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        if (!now.autoFocus && lens.nearest > 0) {
            request.set(CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF);
            request.set(LENS_FOCUS_DISTANCE, now.focus * lens.nearest);
        } else if (aim != null && Lens.has(focusing, CameraMetadata.CONTROL_AF_MODE_AUTO)) {
            request.set(CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO);
            request.set(CONTROL_AF_REGIONS, aim);
        } else if (Lens.has(focusing, following)) {
            request.set(CONTROL_AF_MODE, following);
        }

        if (!now.autoWhite && lens.balance != null && colors != null) {
            float[] gains = lens.balance.gains(now.kelvin, now.tint);
            request.set(CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF);
            request.set(COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX);
            request.set(COLOR_CORRECTION_GAINS, new RggbChannelVector(gains[0], gains[1], gains[1], gains[2]));
            request.set(COLOR_CORRECTION_TRANSFORM, colors);
        } else {
            request.set(CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO);
            request.set(CONTROL_AWB_LOCK, !now.autoWhite && lens.balance == null); // it can at least stay as it is
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) request.set(CONTROL_ZOOM_RATIO, zoom());
        else request.set(SCALER_CROP_REGION, crop());
        request.set(CONTROL_VIDEO_STABILIZATION_MODE, now.video && now.steady == 1 && lens.canSteady
                ? CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON : CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
        if (lens.canSteadyOptically) request.set(LENS_OPTICAL_STABILIZATION_MODE, now.steady != Settings.OFF
                ? CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON : CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF);
    }

    private float zoom() {
        return Math.max(lens.minZoom, Math.min(lens.maxZoom, now.zoom));
    }

    /** What the zoom leaves of the sensor, before Android 11; null from then on. */
    private Rect crop() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return null;
        int width = Math.round(lens.active.width() / zoom());
        int height = Math.round(lens.active.height() / zoom());
        int left = (lens.active.width() - width) / 2;
        int top = (lens.active.height() - height) / 2;
        return new Rect(left, top, left + width, top + height);
    }

    private final CameraCaptureSession.CaptureCallback results = new CameraCaptureSession.CaptureCallback() {
        @Override public void onCaptureCompleted(CameraCaptureSession from, CaptureRequest request, TotalCaptureResult result) {
            if (from != session) return;
            last = result;
            int sensor = lens.sensorIso(result);
            if (sensor != sensorIso) {
                sensorIso = sensor;
                repeat();
            }
            Integer awb = result.get(CaptureResult.CONTROL_AWB_MODE);
            ColorSpaceTransform transform = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
            if (transform != null && awb != null && awb != CameraMetadata.CONTROL_AWB_MODE_OFF) {
                boolean first = colors == null;
                colors = transform;
                if (first && !now.autoWhite) repeat();
            }
            if (lastFrame != 0 || request.getTag() == FILM) countDropped(result.get(CaptureResult.SENSOR_TIMESTAMP)); // from its first frame on
            Integer focus = result.get(CaptureResult.CONTROL_AF_STATE);
            if (aimState == 1 && (focus == null || SystemClock.elapsedRealtime() - aimedAt > 1500)) aimState = 2;
            else if (aimState == 1 && focus == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED) aimState = 2;
            else if (aimState == 1 && focus == CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) aimState = 3;
            if (SystemClock.elapsedRealtime() - lastReading < 120) return;
            lastReading = SystemClock.elapsedRealtime();
            Readings readings = read(result);
            main.post(() -> listener.onReadings(readings));
        }
    };

    private Readings read(CaptureResult result) {
        Readings now = new Readings();
        Long nanos = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
        Integer boost = result.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST);
        if (iso != null && boost != null) iso = Math.round(iso * boost / 100f);
        if (nanos != null) now.nanos = nanos;
        if (iso != null) now.iso = iso;
        if (!metersItself() && nanos != null && iso != null) { // where the metering here starts, once it has to
            exposure.nanos = nanos;
            exposure.iso = iso;
        }
        Float aperture = result.get(CaptureResult.LENS_APERTURE);
        if (aperture != null) now.aperture = aperture;
        Float distance = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
        if (distance != null && lens.nearest > 0) now.focus = Math.max(0, Math.min(1, distance / lens.nearest));
        RggbChannelVector gains = result.get(CaptureResult.COLOR_CORRECTION_GAINS);
        if (gains != null && lens.balance != null && gains.getRed() > 0 && gains.getBlue() > 0) {
            int[] white = lens.balance.read(gains.getRed(), (gains.getGreenEven() + gains.getGreenOdd()) / 2, gains.getBlue());
            now.kelvin = white[0];
            now.tint = white[1];
        }
        now.aim = aimState;
        now.dropped = dropped;
        return now;
    }

    // ---- Photos ----

    /** @param rotation how far the photo has to be turned to stand upright */
    void takePhoto(int rotation) {
        handler.post(() -> {
            if (session == null || taking >= 2) return;
            if (photos == null) {
                problem(R.string.camera_error_photo);
                return;
            }
            taking += raws == null ? 1 : 2;
            boolean flash = !now.video && now.flash != Settings.OFF && lens.flash && now.autoIso && now.autoShutter;
            if (!flash) {
                capture(rotation);
                return;
            }
            // The camera measures the flash first.
            long until = SystemClock.elapsedRealtime() + 1500;
            trigger(CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START);
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (session == null) return;
                    Integer state = last == null ? null : last.get(CaptureResult.CONTROL_AE_STATE);
                    boolean busy = state != null && (state == CameraMetadata.CONTROL_AE_STATE_PRECAPTURE || state == CameraMetadata.CONTROL_AE_STATE_SEARCHING);
                    if (busy && SystemClock.elapsedRealtime() < until) handler.postDelayed(this, 30);
                    else capture(rotation);
                }
            }, 200);
        });
    }

    private void capture(int rotation) {
        ImageReader reader = photos;
        ImageReader rawReader = raws;
        String name = Shots.name();
        Lut look = now.savesLut() ? lut : null;
        try {
            CaptureRequest.Builder request = device.createCaptureRequest(now.video ? CameraDevice.TEMPLATE_VIDEO_SNAPSHOT : CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(reader.getSurface());
            if (rawReader != null) request.addTarget(rawReader.getSurface());
            if (now.video) request.addTarget(preview); // no gap in the film
            if (recorder != null && !now.savesLut()) request.addTarget(film);
            fill(request, true);
            request.set(JPEG_ORIENTATION, rotation);
            request.set(JPEG_QUALITY, (byte) 96);
            reader.setOnImageAvailableListener(from -> {
                try (Image image = from.acquireNextImage()) {
                    taking = Math.max(0, taking - 1);
                    if (image == null) return;
                    ByteBuffer buffer = image.getPlanes()[0].getBuffer();
                    byte[] jpeg = new byte[buffer.remaining()];
                    buffer.get(jpeg);
                    worker.execute(() -> savePhoto(name, jpeg, look));
                }
            }, handler);
            Object[] parts = new Object[2]; // a raw file needs the picture and its description
            if (rawReader != null) rawReader.setOnImageAvailableListener(from -> {
                parts[0] = from.acquireNextImage();
                saveRaw(name, parts, rotation);
            }, handler);
            session.capture(request.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureStarted(CameraCaptureSession from, CaptureRequest of, long time, long frame) {
                    sound.play(MediaActionSound.SHUTTER_CLICK);
                    main.post(listener::onTaken);
                }

                @Override public void onCaptureCompleted(CameraCaptureSession from, CaptureRequest of, TotalCaptureResult result) {
                    countDropped(result.get(CaptureResult.SENSOR_TIMESTAMP));
                    if (rawReader == null) return;
                    parts[1] = result;
                    saveRaw(name, parts, rotation);
                }

                @Override public void onCaptureFailed(CameraCaptureSession from, CaptureRequest of, android.hardware.camera2.CaptureFailure failure) {
                    taking = 0;
                    problem(R.string.camera_error_photo);
                }
            }, handler);
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Photo", e);
            taking = 0;
            problem(R.string.camera_error_photo);
        }
    }

    private void savePhoto(String name, byte[] jpeg, Lut look) {
        write(name, ".jpg", "image/jpeg", out -> out.write(look == null ? jpeg : through(look, jpeg)));
    }

    /** The photo with the LUT's look. It keeps its description (EXIF), so it also stands upright. */
    private static byte[] through(Lut look, byte[] jpeg) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inMutable = true;
        Bitmap picture = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
        if (picture == null) throw new IOException("Not decoded");
        int width = picture.getWidth();
        int rows = 64;
        int[] pixels = new int[width * rows];
        for (int top = 0; top < picture.getHeight(); top += rows) {
            int count = Math.min(rows, picture.getHeight() - top);
            picture.getPixels(pixels, 0, width, 0, top, width, count);
            look.apply(pixels, width * count);
            picture.setPixels(pixels, 0, width, 0, top, width, count);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        picture.compress(Bitmap.CompressFormat.JPEG, 96, out);
        picture.recycle();
        return Framing.withExif(jpeg, out.toByteArray());
    }

    private void saveRaw(String name, Object[] parts, int rotation) {
        if (parts[0] == null || parts[1] == null) return;
        taking = Math.max(0, taking - 1);
        Image image = (Image) parts[0];
        Lens from = lens;
        worker.execute(() -> {
            try (Image raw = image; DngCreator creator = new DngCreator(from.info, (CaptureResult) parts[1])) {
                creator.setOrientation(rotation == 90 ? 6 : rotation == 180 ? 3 : rotation == 270 ? 8 : 1); // as in EXIF
                write(name, ".dng", "image/x-adobe-dng", out -> creator.writeImage(out, raw));
            } catch (RuntimeException e) {
                Log.w(TAG, "Raw", e); // the camera was closed meanwhile
            }
        });
    }

    private interface Content {
        void write(OutputStream out) throws IOException;
    }

    private void write(String name, String extension, String type, Content content) {
        Uri uri = null;
        try {
            uri = shots.create(name, extension, type);
            try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException("Not opened");
                content.write(out);
            }
            shots.finish(uri);
            Uri done = uri;
            if (!extension.equals(".dng")) main.post(() -> listener.onSaved(done, false));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "Save " + name + extension, e);
            if (uri != null) shots.delete(uri);
            problem(R.string.camera_error_save);
        }
    }

    // ---- Films ----

    private MediaRecorder recorder(boolean audio, int rotation) {
        MediaRecorder made = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? new MediaRecorder(context) : new MediaRecorder();
        if (audio) made.setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
        made.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        made.setVideoSize(filmSize.getWidth(), filmSize.getHeight());
        made.setVideoFrameRate(now.fps);
        made.setVideoEncodingBitRate(Framing.bitrate(filmSize.getWidth(), filmSize.getHeight(), now.fps, now.hevc, now.quality));
        made.setVideoEncoder(now.hevc ? MediaRecorder.VideoEncoder.HEVC : MediaRecorder.VideoEncoder.H264);
        if (audio) {
            made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            made.setAudioSamplingRate(AudioMeter.RATE);
            made.setAudioChannels(2);
            made.setAudioEncodingBitRate(256_000);
        }
        made.setOrientationHint(rotation);
        made.setInputSurface(film);
        return made;
    }

    /** @param rotation how far the film has to be turned to stand upright */
    void startFilm(int rotation, boolean audio) {
        handler.post(() -> {
            if (session == null || film == null || recorder != null) return;
            long space = Environment.getExternalStorageDirectory().getUsableSpace() - KEEP_FREE;
            if (space <= 0) {
                problem(R.string.camera_error_space);
                return;
            }
            MediaRecorder made = null;
            try {
                recording = shots.create(Shots.name(), ".mp4", "video/mp4");
                recordingFile = context.getContentResolver().openFileDescriptor(recording, "rw");
                if (recordingFile == null) throw new IOException("Not opened");
                made = recorder(audio, rotation);
                made.setOutputFile(recordingFile.getFileDescriptor());
                made.setMaxFileSize(space); // also allows more than 4 GB
                made.setOnInfoListener((from, what, extra) -> {
                    if (what != MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) return;
                    problem(R.string.camera_error_space);
                    stopFilm();
                });
                made.setOnErrorListener((from, what, extra) -> {
                    Log.w(TAG, "Recorder error " + what + " " + extra);
                    problem(R.string.camera_error_film);
                    stopFilm();
                });
                made.prepare();
                made.start();
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Film " + now.setup(), e);
                if (made != null) made.release();
                discardFilm();
                problem(R.string.camera_error_film);
                return;
            }
            recorder = made;
            dropped = 0;
            lastFrame = 0;
            if (now.savesLut()) view.record(film, filmSize);
            repeat(); // now into the recorder too
            long since = SystemClock.elapsedRealtime();
            main.post(() -> listener.onRecording(since));
        });
    }

    void endFilm() {
        handler.post(this::stopFilm);
    }

    /** Ends the film and saves it, if there is one. */
    private void stopFilm() {
        if (recorder == null) return;
        MediaRecorder ending = recorder;
        recorder = null;
        if (now.savesLut()) view.record(null, null);
        else repeat(); // first nothing more goes in, then it ends
        try {
            ending.stop();
            recordingFile.close();
            shots.finish(recording);
            Uri uri = recording;
            main.post(() -> listener.onSaved(uri, true));
        } catch (IOException | RuntimeException e) { // it had no frame yet
            Log.w(TAG, "Film ended", e);
            discardFilm();
            problem(R.string.camera_error_short);
        }
        ending.release();
        recording = null;
        recordingFile = null;
        main.post(() -> listener.onRecording(0));
    }

    private void discardFilm() {
        try {
            if (recordingFile != null) recordingFile.close();
            if (recording != null) shots.delete(recording);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Discard", e);
        }
        recording = null;
        recordingFile = null;
    }

    private void countDropped(Long time) {
        if (time == null || recorder == null) return;
        double frames = (time - lastFrame) * now.fps / 1e9;
        if (lastFrame != 0 && frames > 1.5) dropped += (int) Math.round(frames) - 1;
        if (time > lastFrame) lastFrame = time;
    }

    private void problem(int message) {
        main.post(() -> listener.onProblem(message));
    }
}
