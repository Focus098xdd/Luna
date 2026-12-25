package io.github.focus098xdd.luna.light;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * The files of Meta's SAM 3, 4-bit versions made by others on Hugging Face. They are not part of Luna: the user
 * downloads them after seeing Meta's license. Each comes from a fixed revision and is checked before it is used.
 *
 * The image encoder's graph is in Luna (assets/light/sam3_vision.onnx.gzip): the one from
 * parodiniccolo/sam3-dual-webgpu with its attention in blocks, which halves the memory it needs. The weights are
 * the original file.
 */
final class SamModel {
    /** What each way to select needs: OBJECT its own files, DESCRIBE those and its own. */
    enum Pack { OBJECT, DESCRIBE }

    private static final class Part {
        final Pack pack;
        final String name;
        final String url;
        final long size;
        final String sha256;

        Part(Pack pack, String name, String url, long size, String sha256) {
            this.pack = pack;
            this.name = name;
            this.url = "https://huggingface.co/" + url;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    private static final String VISION = "parodiniccolo/sam3-dual-webgpu/resolve/88b30b7e1d987df574f3f0220e68a00d95af1e27/";
    private static final String TAPS = "onnx-community/sam3-tracker-ONNX/resolve/429305c8a5b3de597243d919a07e4e6bdcd00ef7/onnx/";
    private static final String TEXT = "danilobukvic/sam3-text-onnx/resolve/fe8f8e123bfa42d4e57d14fa2f4928a4c60f4665/";
    private static final String DETECTOR = "Autognosi/sam3-onnx-vulkan/resolve/0e5e14e5c203d5eba4e300e5d445655612647575/detector/";

    /** The names of the weights are the ones the graphs look for next to themselves. */
    private static final Part[] PARTS = {
            new Part(Pack.OBJECT, "sam3_vision_dual_int4.onnx.data", VISION + "sam3_vision_dual_int4.onnx.data",
                    320733184, "001c03ccb74f6d263649b714b6a23cced29d32c545c8bd527366dca43bab15bf"),
            new Part(Pack.OBJECT, "prompt_encoder_mask_decoder_q4.onnx", TAPS + "prompt_encoder_mask_decoder_q4.onnx",
                    226444, "9022f46aa83444ea9f6cc3c2c8b133741408d685180596e607fd545eb49a8080"),
            new Part(Pack.OBJECT, "prompt_encoder_mask_decoder_q4.onnx_data", TAPS + "prompt_encoder_mask_decoder_q4.onnx_data",
                    8244224, "236a187924b731fa30ecbecfefe4d4e958fdd8279cd3082dce4f8096b9ca374b"),
            new Part(Pack.DESCRIBE, "text_encoder_int4.onnx", TEXT + "text_encoder_int4.onnx",
                    2824922, "92f824a1841b787dc8dafa8cb8e8dce0c874f8d2d629f6b1c8de88399ede3806"),
            new Part(Pack.DESCRIBE, "text_encoder_int4.onnx.data", TEXT + "text_encoder_int4.onnx.data",
                    364364800, "fcf5adcd6ad7b5155409367efde4ee981a5482fd5700191499a666ba4b637db5"),
            new Part(Pack.DESCRIBE, "model.onnx", DETECTOR + "model.onnx",
                    2087748, "1b71eb8624134beb1267ffdfacf9b342f8760cfcb82fb0017a71ee16e86dbdd6"),
            new Part(Pack.DESCRIBE, "model.onnx.data", DETECTOR + "model.onnx.data",
                    30347648, "cc9a952b6e39a4676b073e324e6d75ca380a2db6949525293559594f4cbac594"),
    };

    /** Hugging Face wants a token, or not this one. */
    static final class TokenRefused extends IOException {
        TokenRefused(String message) {
            super(message);
        }
    }

    interface Progress {
        /** On the main thread, about once per percent. */
        void onProgress(int percent);

        /** On the main thread. {@code error} is null when all of it is there; a cancelled download reports nothing. */
        void onDone(IOException error);
    }

    private static final Handler main = new Handler(Looper.getMainLooper());

    private final Context context;
    private final File folder;
    private volatile Thread download;

    SamModel(Context context) {
        this.context = context.getApplicationContext();
        folder = new File(context.getNoBackupFilesDir(), "sam3");
    }

    /** ONNX Runtime is only in the 64-bit app (see mainapp/build.gradle). */
    static boolean isSupported() {
        return Process.is64Bit();
    }

    boolean has(Pack pack) {
        for (Part part : PARTS) if (part.pack.compareTo(pack) <= 0 && !file(part.name).isFile()) return false;
        return true;
    }

    boolean hasAny() {
        String[] files = folder.list();
        return files != null && files.length > 0;
    }

    /** Megabytes still to download for {@code pack}. */
    int missingMb(Pack pack) {
        long bytes = 0;
        for (Part part : PARTS) {
            if (part.pack.compareTo(pack) <= 0 && !file(part.name).isFile()) bytes += part.size - partial(part).length();
        }
        return (int) (bytes / 1_000_000);
    }

    /**
     * The user's Hugging Face token, "" without one. The files are public today, so it is optional. It is kept with
     * them: out of backups, and gone when they are deleted.
     */
    String token() {
        try {
            return new String(Files.readAllBytes(file("token").toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    void setToken(String token) throws IOException {
        if (token.isEmpty()) {
            Files.deleteIfExists(file("token").toPath());
            return;
        }
        Files.createDirectories(folder.toPath());
        Files.write(file("token").toPath(), token.getBytes(StandardCharsets.UTF_8));
    }

    /** Whether it can be a token at all; anything else must not get into a request's header. */
    static boolean isToken(String text) {
        return text.matches("[A-Za-z0-9_-]{8,200}");
    }

    File file(String name) {
        return new File(folder, name);
    }

    private File partial(Part part) {
        return file(part.name + ".part");
    }

    /** The image encoder's graph, unpacked next to its weights. */
    File visionGraph() throws IOException {
        File graph = file("sam3_vision.onnx");
        File temporary = file("sam3_vision.tmp");
        try (InputStream in = new GZIPInputStream(context.getAssets().open("light/sam3_vision.onnx.gzip"));
             OutputStream out = new FileOutputStream(temporary)) {
            copy(in, out);
        }
        if (!temporary.renameTo(graph)) throw new IOException("Can't write " + graph);
        return graph;
    }

    /** Downloads what is missing of {@code pack}, going on where it stopped last time. Main thread. */
    void download(Pack pack, Progress progress) {
        cancel();
        Thread thread = new Thread(() -> {
            IOException error = null;
            try {
                long total = 0;
                long done = 0;
                for (Part part : PARTS) if (part.pack.compareTo(pack) <= 0) total += part.size;
                if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Can't make " + folder);
                if (folder.getUsableSpace() < missingMb(pack) * 1_000_000L + 200_000_000L) {
                    throw new IOException("Not enough storage");
                }
                for (Part part : PARTS) {
                    if (part.pack.compareTo(pack) > 0) continue;
                    if (!file(part.name).isFile()) fetch(part, done, total, progress);
                    done += part.size;
                }
            } catch (IOException e) {
                error = e;
            }
            IOException result = error;
            Thread self = Thread.currentThread();
            main.post(() -> {
                if (download != self) return; // cancelled
                download = null;
                progress.onDone(result);
            });
        }, "sam3-download");
        download = thread;
        thread.start();
    }

    /** Stops the download; what is there stays for next time. */
    void cancel() {
        Thread running = download;
        download = null;
        if (running != null) running.interrupt();
    }

    private void fetch(Part part, long before, long total, Progress progress) throws IOException {
        File target = partial(part);
        if (target.length() > part.size) target.delete();
        if (target.length() < part.size) {
            long have = target.length();
            HttpURLConnection connection = (HttpURLConnection) new URL(part.url).openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(30_000);
            String token = token();
            // Hugging Face sends the download on to another host; Android leaves the token out there.
            if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
            if (have > 0) connection.setRequestProperty("Range", "bytes=" + have + "-");
            try {
                int code = connection.getResponseCode();
                if (code == HttpURLConnection.HTTP_UNAUTHORIZED || code == HttpURLConnection.HTTP_FORBIDDEN) {
                    throw new TokenRefused(String.format(Locale.ROOT, "HTTP %d for %s", code, part.name));
                }
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw new IOException(String.format(Locale.ROOT, "HTTP %d for %s", code, part.name));
                }
                boolean goesOn = code == HttpURLConnection.HTTP_PARTIAL;
                long done = before + (goesOn ? have : 0);
                try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(target, goesOn)) {
                    byte[] buffer = new byte[1 << 16];
                    int shown = -1;
                    for (int count; (count = in.read(buffer)) > 0; ) {
                        out.write(buffer, 0, count);
                        done += count;
                        int percent = (int) (done * 100 / total);
                        if (percent != shown) {
                            shown = percent;
                            Thread self = Thread.currentThread();
                            main.post(() -> {
                                if (download == self) progress.onProgress(percent);
                            });
                        }
                        if (Thread.interrupted()) throw new IOException("Cancelled");
                    }
                }
            } finally {
                connection.disconnect();
            }
        }
        if (target.length() < part.size) throw new IOException("Connection lost");
        if (!part.sha256.equals(sha256(target))) {
            target.delete();
            throw new IOException("Damaged download: " + part.name);
        }
        if (!target.renameTo(file(part.name))) throw new IOException("Can't write " + part.name);
    }

    /** Frees the storage. The masks already made stay. */
    void delete() {
        cancel();
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) file.delete();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[1 << 16];
        for (int count; (count = in.read(buffer)) > 0; ) out.write(buffer, 0, count);
    }

    private static String sha256(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            for (int count; (count = in.read(buffer)) > 0; ) digest.update(buffer, 0, count);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Android has it
        }
    }
}
