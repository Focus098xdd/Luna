package io.github.focus098xdd.luna.light;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.Map;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/**
 * AdaptivePhotoNet on this device: looks at a small copy of a photo and answers with slider values for a style and with
 * what the photo shows ({@link AutoEnhance} reads both). It never makes a picture. assets/light/photonet.onnx is the
 * author's int8 file repaired by tools/photonet_graph.py.
 */
final class PhotoNet {
    private static final String TAG = "LunaLight";
    /** The small copy is this wide and high, whatever the photo's shape. */
    static final int SIDE = 224;

    static final class Answer {
        /** 21 numbers, 17 of them 0..1; see {@link AutoEnhance}. */
        final float[] recipe;
        /** How sure it is of ten things, 0..1. */
        final float[] scene;

        Answer(float[] recipe, float[] scene) {
            this.recipe = recipe;
            this.scene = scene;
        }
    }

    /** One for all photos, until {@link #close}. */
    private static OrtSession session;

    private PhotoNet() { }

    /** @param style 0 natural, 1 vivid, 2 cinema, 3 portrait, 4 film, 5 moody: the order of R.array.light_styles */
    static synchronized Answer look(Context context, int[] pixels, int style) throws OrtException, IOException {
        long start = SystemClock.elapsedRealtime();
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        if (session == null) {
            ByteArrayOutputStream graph = new ByteArrayOutputStream();
            try (InputStream in = context.getAssets().open("light/photonet.onnx")) {
                byte[] buffer = new byte[1 << 16];
                for (int count; (count = in.read(buffer)) > 0; ) graph.write(buffer, 0, count);
            }
            try (OrtSession.SessionOptions options = Sam3.options()) {
                // On the processor: about 15 ms. The GPU (addWebGPU) took 2.5 s for its first photo and 110 ms after that.
                options.addXnnpack(Map.of("intra_op_num_threads", "4"));
                session = environment.createSession(graph.toByteArray(), options);
            }
        }
        FloatBuffer input = FloatBuffer.allocate(3 * SIDE * SIDE);
        for (int shift = 16; shift >= 0; shift -= 8) {
            for (int pixel : pixels) input.put((pixel >> shift & 0xFF) / 255f);
        }
        input.rewind();
        try (OnnxTensor image = OnnxTensor.createTensor(environment, input, new long[] { 1, 3, SIDE, SIDE });
             OnnxTensor wanted = OnnxTensor.createTensor(environment, LongBuffer.wrap(new long[] { style }), new long[] { 1 });
             OrtSession.Result result = session.run(Map.of("image", image, "style_id", wanted))) {
            Answer answer = new Answer(Sam3.floats(result, "recipe_vector"), Sam3.floats(result, "scene_probs"));
            Log.i(TAG, "AdaptivePhotoNet looked for " + (SystemClock.elapsedRealtime() - start) + " ms");
            return answer;
        }
    }

    /** Frees its memory; the next {@link #look} loads it again. */
    static synchronized void close() throws OrtException {
        if (session != null) session.close();
        session = null;
    }
}
