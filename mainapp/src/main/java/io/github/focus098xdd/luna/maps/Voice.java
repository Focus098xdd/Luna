package io.github.focus098xdd.luna.maps;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Speaks directions with Google's text-to-speech, or the device's own engine where that isn't installed
 * (Android falls back by itself). Music gets quieter meanwhile. Road names in another script are read by
 * a voice of that language: an English one skips Thai letters. All of it runs on a thread of its own, since a slow
 * engine keeps whoever asks it waiting for seconds.
 */
final class Voice {
    private static final String GOOGLE = "com.google.android.tts";

    /** Words in one language. */
    static final class Part {
        final String text;
        /** A two-letter code. */
        final String language;

        Part(String text, String language) {
            this.text = text;
            this.language = language;
        }
    }

    private final Handler own;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final TextToSpeech engine;
    private boolean ready;
    private boolean failed;
    /** What to say once the engine has started. */
    private String waiting;
    private boolean speaking;
    private boolean closing;
    private int count;

    Voice(Context context) {
        HandlerThread thread = new HandlerThread("voice");
        thread.start();
        own = new Handler(thread.getLooper());
        audio = context.getSystemService(AudioManager.class);
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes).build();
        engine = new TextToSpeech(context, status -> own.post(() -> start(status, attributes)), GOOGLE);
    }

    private void start(int status, AudioAttributes attributes) {
        ready = status == TextToSpeech.SUCCESS;
        if (!ready) { // no speech on this device: directions stay on the screen
            failed = true;
            if (closing) release();
            return;
        }
        engine.setAudioAttributes(attributes);
        engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }

            @Override public void onDone(String id) {
                own.post(() -> finished(id));
            }

            @Override public void onError(String id) {
                own.post(() -> finished(id));
            }

            @Override public void onStop(String id, boolean interrupted) {
                own.post(() -> finished(id));
            }
        });
        if (waiting != null) speak(waiting);
        else if (closing) release();
    }

    /** Says it now, instead of whatever is being said. */
    void say(String text) {
        own.post(() -> speak(text));
    }

    private void speak(String text) {
        if (!ready) {
            waiting = text;
            return;
        }
        waiting = null;
        List<Part> parts = split(text);
        if (parts.isEmpty()) return;
        speaking = true;
        audio.requestAudioFocus(focus);
        int queue = TextToSpeech.QUEUE_FLUSH;
        for (Part part : parts) {
            Locale language = part.language.equals("en") && Locale.getDefault().getLanguage().equals("en")
                    ? Locale.getDefault() : new Locale(part.language); // the user's own kind of English
            engine.setLanguage(engine.isLanguageAvailable(language) >= TextToSpeech.LANG_AVAILABLE ? language : Locale.ENGLISH);
            if (engine.speak(part.text, queue, null, String.valueOf(++count)) != TextToSpeech.SUCCESS) finished(String.valueOf(count));
            queue = TextToSpeech.QUEUE_ADD;
        }
    }

    void stop() {
        own.post(() -> {
            waiting = null;
            if (ready) engine.stop();
        });
    }

    /** Ends it after the last words. */
    void close() {
        own.post(() -> {
            closing = true;
            if (failed || ready && !speaking) release();
        });
    }

    private void finished(String id) {
        if (!id.equals(String.valueOf(count))) return; // more is coming
        speaking = false;
        audio.abandonAudioFocusRequest(focus);
        if (closing) release();
    }

    private void release() {
        audio.abandonAudioFocusRequest(focus);
        engine.shutdown();
        ready = false;
        own.getLooper().quit();
    }

    /** Cuts a sentence where its script changes; digits, spaces and marks stay with what is before them. */
    static List<Part> split(String text) {
        List<Part> parts = new ArrayList<>();
        String language = null;
        int start = 0;
        for (int i = 0; i < text.length(); ) {
            int letter = text.codePointAt(i);
            String its = language(letter, text);
            if (its != null && language != null && !its.equals(language)) {
                parts.add(new Part(text.substring(start, i).trim(), language));
                start = i;
            }
            if (its != null) language = its;
            i += Character.charCount(letter);
        }
        String rest = text.substring(start).trim();
        if (!rest.isEmpty()) parts.add(new Part(rest, language == null ? "en" : language));
        return parts;
    }

    /** The language to read a letter in, or null if it has no script of its own. */
    // shortcut: one language for each script, so Ukrainian is read as Russian; let the user choose if they ask
    private static String language(int letter, String text) {
        switch (Character.UnicodeScript.of(letter)) {
            case COMMON:
            case INHERITED:
            case UNKNOWN: return null;
            case THAI: return "th";
            case LAO: return "lo";
            case KHMER: return "km";
            case MYANMAR: return "my";
            case HIRAGANA:
            case KATAKANA: return "ja";
            case HAN: return text.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HIRAGANA
                    || Character.UnicodeScript.of(c) == Character.UnicodeScript.KATAKANA) ? "ja" : "zh";
            case HANGUL: return "ko";
            case CYRILLIC: return "ru";
            case GREEK: return "el";
            case ARABIC: return "ar";
            case HEBREW: return "he";
            case DEVANAGARI: return "hi";
            default: return "en";
        }
    }
}
