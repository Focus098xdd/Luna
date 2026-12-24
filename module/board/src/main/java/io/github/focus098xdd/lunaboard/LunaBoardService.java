package io.github.focus098xdd.lunaboard;

import android.content.Context;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.text.InputType;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.focus098xdd.lunaboard.emoji.EmojiPanel;
import io.github.focus098xdd.lunaboard.keyboard.Key;
import io.github.focus098xdd.lunaboard.keyboard.KeyboardTheme;
import io.github.focus098xdd.lunaboard.keyboard.Language;
import io.github.focus098xdd.lunaboard.keyboard.KeyboardView;
import io.github.focus098xdd.lunaboard.settings.BoardPrefs;
import io.github.focus098xdd.lunaboard.suggest.SuggestionBar;
import io.github.focus098xdd.lunaboard.suggest.Suggestions;

/**
 * The LunaBoard keyboard: shows the suggestion bar, the keys and the emoji panel, and turns what
 * the user does on them into edits of the focused text field.
 */
public final class LunaBoardService extends InputMethodService
        implements KeyboardView.Listener, SuggestionBar.Listener, EmojiPanel.Listener {
    private static final int DOUBLE_TAP_MS = 350;
    private static final int DOUBLE_SPACE_MS = 900;
    private static final String SENTENCE_PUNCTUATION = ".,!?;:";

    private BoardPrefs prefs;
    private final Map<String, Suggestions> loaded = new HashMap<>();
    private Language language = Language.ENGLISH;
    private Suggestions suggestions;
    private AudioManager audio;

    private LinearLayout root;
    private SuggestionBar bar;
    private KeyboardView keyboard;
    private EmojiPanel emoji;

    private int shift = KeyboardView.SHIFT_OFF;
    private long shiftTapTime;
    private long spaceTime;
    /** True right after a suggestion added a space, so the next punctuation mark replaces it. */
    private boolean autoSpace;
    /** True when the field takes ordinary text: suggestions, corrections and learning apply. */
    private boolean prose;
    /** False in fields that ask not to be learned from, such as private browser tabs. */
    private boolean learns;

    /** Loads the options and the current language's word list. */
    @Override public void onCreate() {
        super.onCreate();
        prefs = new BoardPrefs(this);
        useLanguage(prefs.language());
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
    }

    /** Builds the keyboard: suggestion bar on top, keys and emoji panel sharing the space below. */
    @Override public View onCreateInputView() {
        bar = new SuggestionBar(this);
        bar.setListener(this);
        keyboard = new KeyboardView(this);
        keyboard.setListener(this);
        keyboard.setOverflowTop(SuggestionBar.heightPx(this));
        emoji = new EmojiPanel(this);
        emoji.setListener(this);
        emoji.setVisibility(View.GONE);

        FrameLayout body = new FrameLayout(this);
        body.setClipChildren(false);
        body.addView(keyboard, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        body.addView(emoji, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipChildren(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottomInset = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                    : insets.getSystemWindowInsetBottom();
            int extraSpace = Math.round(20f * getResources().getDisplayMetrics().density);
            view.setPadding(0, 0, 0, bottomInset + extraSpace);
            return insets;
        });
        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return root;
    }

    /** Keeps the app visible instead of the full-screen editor Android uses in landscape. */
    @Override public boolean onEvaluateFullscreenMode() {
        return false;
    }

    /** Sets the keyboard up for the field that just got focus: theme, layout, return key, shift. */
    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        applyTheme();
        showEmoji(false);

        int inputClass = info.inputType & InputType.TYPE_MASK_CLASS;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        boolean numeric = inputClass == InputType.TYPE_CLASS_NUMBER
                || inputClass == InputType.TYPE_CLASS_PHONE
                || inputClass == InputType.TYPE_CLASS_DATETIME;
        boolean text = inputClass == InputType.TYPE_CLASS_TEXT;
        boolean literal = variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_URI
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS;
        prose = text && !literal && (info.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0;
        learns = (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;

        useLanguage(prefs.language());
        keyboard.setMode(numeric ? KeyboardView.Mode.NUMBERS : KeyboardView.Mode.LETTERS);
        keyboard.setLettersAfterSpace(!numeric);
        keyboard.setFlicks(prefs.isOn(BoardPrefs.FLICKS));
        applyReturnKey(info);

        shift = KeyboardView.SHIFT_OFF;
        autoSpace = false;
        spaceTime = 0;
        updateState();
    }

    /** Goes back to the keys when the keyboard closes. */
    @Override public void onFinishInputView(boolean finishingInput) {
        super.onFinishInputView(finishingInput);
        if (emoji != null) showEmoji(false);
    }

    /** The cursor moved or the text changed: refreshes auto-capitalisation and suggestions. */
    @Override public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        if (keyboard != null && isInputViewShown()) updateState();
    }

    // ---- KeyboardView.Listener

    /** Plays the key click and the haptic tick, when they're turned on. */
    @Override public void onPress(Key.Type type) {
        if (prefs.isOn(BoardPrefs.HAPTICS)) {
            keyboard.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        }
        if (prefs.isOn(BoardPrefs.SOUND)) {
            int effect = type == Key.Type.DELETE ? AudioManager.FX_KEYPRESS_DELETE
                    : type == Key.Type.RETURN ? AudioManager.FX_KEYPRESS_RETURN
                    : type == Key.Type.SPACE ? AudioManager.FX_KEYPRESS_SPACEBAR
                    : AudioManager.FX_KEYPRESS_STANDARD;
            audio.playSoundEffect(effect, -1f);
        }
    }

    /** Types a character; punctuation first finishes the word and swallows a suggestion's space. */
    @Override public void onText(String text) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        boolean wordCharacter = text.length() == 1
                && (Character.isLetterOrDigit(text.charAt(0)) || text.charAt(0) == '\'');
        if (!wordCharacter) finishWord(connection);
        boolean punctuation = text.length() == 1 && SENTENCE_PUNCTUATION.indexOf(text.charAt(0)) >= 0;
        if (punctuation && autoSpace) {
            CharSequence before = connection.getTextBeforeCursor(1, 0);
            if (before != null && " ".contentEquals(before)) connection.deleteSurroundingText(1, 0);
        }
        autoSpace = false;
        connection.commitText(text, 1);
        if (shift == KeyboardView.SHIFT_ON) shift = KeyboardView.SHIFT_OFF;
        updateState();
    }

    /** Handles the function keys. */
    @Override public void onAction(Key.Type type) {
        InputConnection connection = getCurrentInputConnection();
        switch (type) {
            case SHIFT:
                tapShift();
                break;
            case DELETE:
                if (connection != null) delete(connection);
                break;
            case SPACE:
                if (connection != null) space(connection);
                break;
            case RETURN:
                if (connection != null) pressReturn(connection);
                break;
            case EMOJI:
                showEmoji(true);
                break;
            case GLOBE:
                if (!nextLanguage()) nextKeyboard();
                break;
            case HIDE:
                requestHideSelf(0);
                break;
            default:
                break;
        }
    }

    /** Holding the globe key opens the system keyboard picker (other keyboards, not languages). */
    @Override public void onLongPress(Key.Type type) {
        if (type == Key.Type.GLOBE) showKeyboardPicker();
    }

    /** Dragging the space bar moves the cursor, one arrow key per step. */
    @Override public void onCursorMove(int steps) {
        autoSpace = false;
        int key = steps < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        for (int i = 0; i < Math.abs(steps); i++) sendDownUpKeyEvents(key);
    }

    // ---- SuggestionBar.Listener

    /** Replaces the word being typed with the tapped suggestion and adds a space. */
    @Override public void onSuggestion(String word, boolean typed) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        String prefix = wordBeforeCursor(connection);
        if (typed) {
            // Keeping the typed word on purpose counts as using it twice, so it is suggested next time.
            for (int i = 0; learns && i < Suggestions.LEARN_THRESHOLD; i++) suggestions.learn(prefix);
            connection.commitText(" ", 1);
        } else {
            connection.beginBatchEdit();
            connection.deleteSurroundingText(prefix.length(), 0);
            connection.commitText(word + " ", 1);
            connection.endBatchEdit();
        }
        autoSpace = true;
        updateState();
    }

    /** Undo, as Ctrl+Z. */
    @Override public void onUndo() {
        sendShortcut(KeyEvent.KEYCODE_Z, false);
    }

    /** Redo, as Ctrl+Shift+Z. */
    @Override public void onRedo() {
        sendShortcut(KeyEvent.KEYCODE_Z, true);
    }

    /** Pastes the clipboard. */
    @Override public void onPaste() {
        InputConnection connection = getCurrentInputConnection();
        if (connection != null) connection.performContextMenuAction(android.R.id.paste);
    }

    // ---- EmojiPanel.Listener

    /** Types the tapped emoji. */
    @Override public void onEmoji(String value) {
        InputConnection connection = getCurrentInputConnection();
        if (connection != null) connection.commitText(value, 1);
    }

    /** Delete from the emoji panel. */
    @Override public void onEmojiDelete() {
        onPress(Key.Type.DELETE);
        InputConnection connection = getCurrentInputConnection();
        if (connection != null) delete(connection);
    }

    /** "ABC" in the emoji panel: back to the keys. */
    @Override public void onEmojiClose() {
        showEmoji(false);
    }

    // ---- Editing

    /** Deletes the selection, or the character before the cursor. */
    private void delete(InputConnection connection) {
        autoSpace = false;
        CharSequence selected = connection.getSelectedText(0);
        if (selected != null && selected.length() > 0) {
            connection.commitText("", 1);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }
    }

    /** Types a space; a quick second space after a word becomes ". " when the shortcut is on. */
    private void space(InputConnection connection) {
        finishWord(connection);
        long now = SystemClock.uptimeMillis();
        CharSequence before = connection.getTextBeforeCursor(2, 0);
        boolean second = prose && language.spacedWords && prefs.isOn(BoardPrefs.DOUBLE_SPACE)
                && now - spaceTime < DOUBLE_SPACE_MS
                && before != null && before.length() == 2 && before.charAt(1) == ' '
                && Character.isLetterOrDigit(before.charAt(0));
        if (second) {
            connection.beginBatchEdit();
            connection.deleteSurroundingText(1, 0);
            connection.commitText(". ", 1);
            connection.endBatchEdit();
            spaceTime = 0;
        } else {
            connection.commitText(" ", 1);
            spaceTime = now;
        }
        autoSpace = false;
        updateState();
    }

    /** Runs the field's action (Go, Search, Send…) when it has one, otherwise types Enter. */
    private void pressReturn(InputConnection connection) {
        finishWord(connection);
        autoSpace = false;
        EditorInfo info = getCurrentInputEditorInfo();
        int action = info == null ? EditorInfo.IME_ACTION_NONE : info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean hasAction = info != null
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0
                && action != EditorInfo.IME_ACTION_NONE
                && action != EditorInfo.IME_ACTION_UNSPECIFIED;
        if (hasAction) {
            connection.performEditorAction(action);
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
        }
    }

    /** The word just ended: applies its automatic correction, or counts it as a word the user types. */
    private void finishWord(InputConnection connection) {
        if (!prose || !language.spacedWords) return;
        String word = wordBeforeCursor(connection);
        if (word.isEmpty()) return;
        String fix = corrects() ? Suggestions.autocorrect(word) : null;
        if (fix != null) {
            connection.beginBatchEdit();
            connection.deleteSurroundingText(word.length(), 0);
            connection.commitText(fix, 1);
            connection.endBatchEdit();
        } else if (learns) {
            suggestions.learn(word);
        }
    }

    /** The letters and apostrophes directly before the cursor ("" when there are none). */
    private static String wordBeforeCursor(InputConnection connection) {
        CharSequence before = connection.getTextBeforeCursor(40, 0);
        if (before == null) return "";
        int start = before.length();
        while (start > 0) {
            char c = before.charAt(start - 1);
            if (!Character.isLetter(c) && c != '\'') break;
            start--;
        }
        return before.subSequence(start, before.length()).toString();
    }

    /** Sends Ctrl+{@code key}, with Shift when {@code shifted}. */
    private void sendShortcut(int key, boolean shifted) {
        InputConnection connection = getCurrentInputConnection();
        if (connection == null) return;
        int meta = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
        if (shifted) meta |= KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
        long now = SystemClock.uptimeMillis();
        connection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0, meta));
        connection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0, meta));
    }

    // ---- State

    /** Types in {@code language} from now on: its letters, its word list, its name on the space bar. */
    private void useLanguage(Language next) {
        language = next;
        suggestions = loaded.get(next.code);
        if (suggestions == null) {
            suggestions = Suggestions.load(this, next.code);
            loaded.put(next.code, suggestions);
        }
        if (keyboard == null) return;
        keyboard.setLanguage(next);
        keyboard.setSpaceLabel(prefs.languages().size() > 1 ? next.name : "");
    }

    /** Globe key: moves to the next language turned on in settings; false when there is only one. */
    private boolean nextLanguage() {
        List<Language> enabled = prefs.languages();
        if (enabled.size() < 2) return false;
        Language next = enabled.get((enabled.indexOf(language) + 1) % enabled.size());
        prefs.setLanguage(next);
        useLanguage(next);
        keyboard.setMode(KeyboardView.Mode.LETTERS);
        shift = KeyboardView.SHIFT_OFF;
        updateState();
        return true;
    }

    /** True when finished words get English's automatic corrections. */
    private boolean corrects() {
        return language == Language.ENGLISH && prefs.isOn(BoardPrefs.AUTO_CORRECT);
    }

    /** Shift tapped: toggles it, or locks caps on a double tap. */
    private void tapShift() {
        long now = SystemClock.uptimeMillis();
        if (now - shiftTapTime < DOUBLE_TAP_MS) {
            shift = KeyboardView.SHIFT_CAPS;
        } else {
            shift = shift == KeyboardView.SHIFT_OFF ? KeyboardView.SHIFT_ON : KeyboardView.SHIFT_OFF;
        }
        shiftTapTime = now;
        keyboard.setShift(shift);
    }

    /** Refreshes shift (auto-capitalisation) and the suggestion bar from the text at the cursor. */
    private void updateState() {
        InputConnection connection = getCurrentInputConnection();
        EditorInfo info = getCurrentInputEditorInfo();
        if (shift != KeyboardView.SHIFT_CAPS) {
            boolean capital = connection != null && info != null
                    && info.inputType != InputType.TYPE_NULL
                    && language.hasCase
                    && prefs.isOn(BoardPrefs.AUTO_CAPITALIZE)
                    && connection.getCursorCapsMode(info.inputType) != 0;
            shift = capital ? KeyboardView.SHIFT_ON : KeyboardView.SHIFT_OFF;
        }
        keyboard.setShift(shift);

        List<String> words = new ArrayList<>();
        if (connection != null && prose && language.spacedWords && prefs.isOn(BoardPrefs.PREDICTIVE)) {
            String prefix = wordBeforeCursor(connection);
            if (!prefix.isEmpty()) {
                words.add(prefix);
                String fix = corrects() ? Suggestions.autocorrect(prefix) : null;
                if (fix != null) words.add(fix);
                for (String word : suggestions.complete(prefix, 2)) {
                    if (words.size() < 3 && !words.contains(word)) words.add(word);
                }
            }
        }
        bar.setSuggestions(words, true);
    }

    /** Labels the return key after the field's action; Go, Search, Send and Done make it blue. */
    private void applyReturnKey(EditorInfo info) {
        String label = "return";
        boolean accent = true;
        boolean noAction = (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        switch (noAction ? EditorInfo.IME_ACTION_NONE : info.imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_GO:
                label = "go";
                break;
            case EditorInfo.IME_ACTION_SEARCH:
                label = "search";
                break;
            case EditorInfo.IME_ACTION_SEND:
                label = "send";
                break;
            case EditorInfo.IME_ACTION_DONE:
                label = "done";
                break;
            case EditorInfo.IME_ACTION_NEXT:
                label = "next";
                accent = false;
                break;
            default:
                accent = false;
                break;
        }
        keyboard.setReturnKey(label, accent);
    }

    /** Shows the emoji panel in place of the keys, or the keys again. */
    private void showEmoji(boolean show) {
        // As tall as the keys: left to itself the panel grows with its emoji, up to the whole screen.
        if (show) emoji.getLayoutParams().height = keyboard.getHeight();
        emoji.setVisibility(show ? View.VISIBLE : View.GONE);
        keyboard.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
    }

    /** Colours the keyboard and the navigation bar under it for the light or dark theme. */
    private void applyTheme() {
        boolean dark = prefs.isDark(this);
        KeyboardTheme theme = KeyboardTheme.of(dark);
        root.setBackgroundColor(theme.background);
        bar.setTheme(theme);
        keyboard.setTheme(theme);
        emoji.setTheme(theme);
        Window window = getWindow() == null ? null : getWindow().getWindow();
        if (window == null) return;
        window.setNavigationBarColor(theme.background);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            View decor = window.getDecorView();
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(dark
                    ? flags & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    : flags | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    /** Switches to the next enabled keyboard; opens the picker when that isn't possible. */
    private void nextKeyboard() {
        boolean switched = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switched = switchToNextInputMethod(false);
        }
        if (!switched) showKeyboardPicker();
    }

    /** Opens the system's keyboard picker. */
    private void showKeyboardPicker() {
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.showInputMethodPicker();
    }
}
