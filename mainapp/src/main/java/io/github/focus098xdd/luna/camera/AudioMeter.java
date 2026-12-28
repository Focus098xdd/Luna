package io.github.focus098xdd.luna.camera;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

/** Listens to the microphone to show how loud it is. The recorder has its own ear; Android lets one app have both. */
final class AudioMeter {
    static final float SILENT = -60;
    static final int RATE = 48_000;

    /** The loudest of the last moment, left and right, in decibels below the loudest possible. */
    volatile float left = SILENT;
    volatile float right = SILENT;
    private volatile Thread running;

    @SuppressLint("MissingPermission") // the activity asked
    void start() {
        if (running != null) return;
        Thread thread = new Thread(() -> {
            AudioRecord microphone = null;
            try {
                int size = Math.max(RATE / 10 * 4, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT));
                microphone = new AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT, size);
                microphone.startRecording();
                short[] samples = new short[RATE / 25 * 2];
                while (running == Thread.currentThread()) {
                    int count = microphone.read(samples, 0, samples.length);
                    if (count <= 0) break;
                    left = loudest(samples, count, 0);
                    right = loudest(samples, count, 1);
                }
            } catch (RuntimeException e) {
                Log.w(CameraEngine.TAG, "Audio meter", e); // recording still works
            } finally {
                if (microphone != null) microphone.release();
                left = right = SILENT;
            }
        }, "audio meter");
        running = thread;
        thread.start();
    }

    void stop() {
        running = null;
    }

    static float loudest(short[] samples, int count, int channel) {
        int most = 0;
        for (int i = channel; i < count; i += 2) most = Math.max(most, Math.abs((int) samples[i]));
        return most == 0 ? SILENT : (float) Math.max(SILENT, 20 * Math.log10(most / 32768.0));
    }
}
