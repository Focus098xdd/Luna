package io.github.focus098xdd.luna.light;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/**
 * Meta's SAM 3 on this device, the way LightCraft uses it: {@link #look} once per photo (seconds, about 1.5 GB of
 * memory), then {@link #tap} for one object and {@link #describe} for everything a few words name. Results come on
 * the main thread.
 */
final class Sam3 {
    private static final String TAG = "LunaLight";
    private static final int SIDE = MaskMath.FINE;
    private static final int COARSE = MaskMath.COARSE;
    private static final int FOUND = 200;
    /** How sure SAM 3 must be of something described (its own default). */
    private static final float SURE = 0.5f;

    /** A tap on the photo, 0..1 from the top left. */
    static final class Tap {
        final float x;
        final float y;
        /** False takes the part away. */
        final boolean add;

        Tap(float x, float y, boolean add) {
            this.x = x;
            this.y = y;
            this.add = add;
        }
    }

    private final Context context;
    private final SamModel model;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    // Only on the worker:
    private int[] photo;
    private OrtSession.Result features;
    /** {@link #features} has what {@link #describe} needs too. */
    private boolean forWords;
    private OrtSession taps;
    private ClipTokenizer tokenizer;

    Sam3(Context context, SamModel model) {
        this.context = context.getApplicationContext();
        this.model = model;
    }

    private interface Job<T> {
        T run() throws OrtException, IOException;
    }

    private <T> void start(Job<T> job, Consumer<T> done, Runnable failed) {
        worker.execute(() -> {
            try {
                T result = job.run();
                main.post(() -> done.accept(result));
            } catch (OrtException | IOException | RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "SAM 3", e);
                main.post(failed);
            }
        });
    }

    /**
     * Looks at the photo, once; everything after is quick.
     *
     * @param words keep what {@link #describe} needs as well, over 100 MB
     */
    void look(Bitmap bitmap, boolean words, Runnable done, Runnable failed) {
        start(() -> {
            if (features == null || words && !forWords) {
                if (features != null) features.close();
                features = null;
                Bitmap square = Bitmap.createScaledBitmap(bitmap, SIDE, SIDE, true);
                int[] pixels = new int[SIDE * SIDE];
                square.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE);
                if (square != bitmap) square.recycle();
                long start = SystemClock.elapsedRealtime();
                features = encode(pixels, words);
                forWords = words;
                Log.i(TAG, "SAM 3 looked for " + (SystemClock.elapsedRealtime() - start) + " ms");
                photo = pixels;
            }
            return null;
        }, ignored -> done.run(), failed);
    }

    private OrtSession.Result encode(int[] pixels, boolean words) throws OrtException, IOException {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        FloatBuffer input = ByteBuffer.allocateDirect(3 * SIDE * SIDE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int shift = 16; shift >= 0; shift -= 8) {
            for (int pixel : pixels) input.put((pixel >> shift & 0xFF) / 127.5f - 1);
        }
        input.rewind();
        Set<String> outputs = new HashSet<>();
        for (int i = 0; i < 3; i++) {
            outputs.add("image_embeddings." + i);
            if (words) outputs.add("fpn_hidden_state_" + i);
        }
        // The session is closed right away: its weights take 400 MB and are not needed again for this photo.
        try (OrtSession session = open(model.visionGraph());
             OnnxTensor image = OnnxTensor.createTensor(environment, input, new long[] { 1, 3, SIDE, SIDE })) {
            return session.run(Map.of("pixel_values", image), outputs);
        }
    }

    private static OrtSession open(File graph) throws OrtException {
        try (OrtSession.SessionOptions options = options()) {
            return OrtEnvironment.getEnvironment().createSession(graph.getPath(), options);
        }
    }

    /** How LunaLight runs its models: without telling anyone, with little memory, and without keeping the phone busy in between. */
    static OrtSession.SessionOptions options() throws OrtException {
        OrtEnvironment.getEnvironment().setTelemetry(false); // the manifest takes its sender out as well
        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        options.setCPUArenaAllocator(false); // it would keep the memory of the largest step
        options.setMemoryPatternOptimization(false);
        // The small cores of a phone only slow the others down.
        options.setIntraOpNumThreads(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors())));
        options.addConfigEntry("session.intra_op.allow_spinning", "0"); // waiting threads leave the cores alone
        return options;
    }

    /** The object at the taps, as 0..255 for each of the {@link MaskMath#FINE} squared pixels. */
    void tap(List<Tap> points, Consumer<byte[]> done, Runnable failed) {
        start(() -> {
            if (taps == null) taps = open(model.file("prompt_encoder_mask_decoder_q4.onnx"));
            OrtEnvironment environment = OrtEnvironment.getEnvironment();
            FloatBuffer places = FloatBuffer.allocate(points.size() * 2);
            LongBuffer labels = LongBuffer.allocate(points.size());
            for (Tap point : points) {
                places.put(point.x * SIDE).put(point.y * SIDE);
                labels.put(point.add ? 1 : 0);
            }
            places.rewind();
            labels.rewind();
            Map<String, OnnxTensor> inputs = new HashMap<>();
            for (int i = 0; i < 3; i++) inputs.put("image_embeddings." + i, feature("image_embeddings." + i));
            try (OnnxTensor where = OnnxTensor.createTensor(environment, places, new long[] { 1, 1, points.size(), 2 });
                 OnnxTensor add = OnnxTensor.createTensor(environment, labels, new long[] { 1, 1, points.size() });
                 OnnxTensor boxes = OnnxTensor.createTensor(environment, FloatBuffer.allocate(0), new long[] { 1, 0, 4 })) {
                inputs.put("input_points", where);
                inputs.put("input_labels", add);
                inputs.put("input_boxes", boxes);
                try (OrtSession.Result result = taps.run(inputs)) {
                    // Three guesses (a part, the whole, in between) with how good SAM 3 thinks each is.
                    float[] scores = floats(result, "iou_scores");
                    int best = 0;
                    for (int i = 1; i < scores.length; i++) if (scores[i] > scores[best]) best = i;
                    float[] masks = floats(result, "pred_masks");
                    int from = best * COARSE * COARSE;
                    return MaskMath.refine(Arrays.copyOfRange(masks, from, from + COARSE * COARSE), photo);
                }
            }
        }, done, failed);
    }

    /** Everything {@code text} names, in the same form; null when there is none in the photo. */
    void describe(String text, Consumer<byte[]> done, Runnable failed) {
        start(() -> {
            if (tokenizer == null) {
                try (InputStream merges = new GZIPInputStream(context.getAssets().open("light/clip_merges.gzip"))) {
                    tokenizer = new ClipTokenizer(merges);
                }
            }
            OrtEnvironment environment = OrtEnvironment.getEnvironment();
            long[] ids = tokenizer.encode(text);
            long[] shape = { 1, ids.length };
            try (OnnxTensor words = OnnxTensor.createTensor(environment, LongBuffer.wrap(ids), shape);
                 OnnxTensor real = OnnxTensor.createTensor(environment, LongBuffer.wrap(ClipTokenizer.mask(ids)), shape);
                 OrtSession.Result meaning = readText(words, real);
                 OrtSession detector = open(model.file("model.onnx"))) {
                Map<String, OnnxTensor> inputs = new HashMap<>();
                for (int i = 0; i < 3; i++) inputs.put("fpn_" + i, feature("fpn_hidden_state_" + i));
                inputs.put("text_features", (OnnxTensor) meaning.get("text_features").get());
                inputs.put("attention_mask", real);
                try (OrtSession.Result result = detector.run(inputs)) {
                    float present = sigmoid(floats(result, "presence_logits")[0]);
                    float[] scores = floats(result, "pred_logits");
                    ByteBuffer packed = ((OnnxTensor) result.get("pred_masks_bits").get()).getByteBuffer();
                    byte[] bits = new byte[packed.remaining()];
                    packed.get(bits);
                    float[] mask = new float[COARSE * COARSE];
                    Arrays.fill(mask, -3);
                    boolean any = false;
                    for (int i = 0; i < FOUND; i++) {
                        if (sigmoid(scores[i]) * present < SURE) continue;
                        any = true;
                        MaskMath.join(bits, i * COARSE * COARSE / 8, mask);
                    }
                    if (!any) return null;
                    byte[] refined = MaskMath.refine(mask, photo);
                    return text.toLowerCase(Locale.ROOT).contains("sky") ? MaskMath.reach(refined, photo) : refined;
                }
            }
        }, done, failed);
    }

    private OrtSession.Result readText(OnnxTensor words, OnnxTensor real) throws OrtException {
        try (OrtSession session = open(model.file("text_encoder_int4.onnx"))) {
            return session.run(Map.of("input_ids", words, "attention_mask", real));
        }
    }

    private OnnxTensor feature(String name) {
        return (OnnxTensor) features.get(name).get();
    }

    static float[] floats(OrtSession.Result result, String name) {
        FloatBuffer buffer = ((OnnxTensor) result.get(name).get()).getFloatBuffer();
        float[] values = new float[buffer.remaining()];
        buffer.get(values);
        return values;
    }

    private static float sigmoid(float x) {
        return (float) (1 / (1 + Math.exp(-x)));
    }

    /** Frees everything once the running job is done. */
    void close() {
        worker.execute(() -> {
            if (features != null) features.close();
            features = null;
            photo = null;
            try {
                if (taps != null) taps.close();
            } catch (OrtException e) {
                Log.w(TAG, "SAM 3 close", e);
            }
            taps = null;
        });
        worker.shutdown();
    }
}
