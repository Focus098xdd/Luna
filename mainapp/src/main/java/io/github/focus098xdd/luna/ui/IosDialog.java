package io.github.focus098xdd.luna.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.settings.SettingsUi;

import java.util.ArrayList;
import java.util.List;

/**
 * An iOS-style alert, used for every dialog in Luna: a rounded card with a centred title and message, any
 * content below, and buttons split by hairlines: two side by side, more on top of each other. A button
 * closes it; so do Back and a tap outside.
 */
public final class IosDialog {
    /** How a button looks: the usual one, the suggested one (bold), and one that destroys something (red). */
    public enum Style { PLAIN, STRONG, DESTRUCTIVE }

    private static final float WIDTH_DP = 290f;
    private static final float CORNER_DP = 14f;
    private static final float BUTTON_DP = 46f;

    private final Context context;
    private final SettingsUi ui;
    private final Dialog dialog;
    private final LinearLayout body;
    private final List<View> buttons = new ArrayList<>();
    private final int text;
    private final int separator;
    private float widthDp = WIDTH_DP;
    private EditText input;
    private View suggested;
    private boolean stays;

    public IosDialog(Context context) {
        this.context = context;
        ui = new SettingsUi(context);
        text = context.getColor(R.color.menu_text);
        separator = context.getColor(R.color.menu_separator);
        dialog = new Dialog(context, android.R.style.Theme_Translucent_NoTitleBar);
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(ui.dp(16), ui.dp(20), ui.dp(16), ui.dp(18));
    }

    public IosDialog title(CharSequence value) {
        return addText(ui.label(value, 17, text, true), 0);
    }

    public IosDialog message(int textRes) {
        return message(context.getString(textRes));
    }

    public IosDialog message(CharSequence value) {
        TextView message = ui.label(value, 13, text, false);
        message.setLineSpacing(0, 1.15f);
        return addText(message, 5);
    }

    private IosDialog addText(TextView view, float topDp) {
        view.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = ui.dp(topDp);
        body.addView(view, params);
        return this;
    }

    /** Adds anything else below the texts. */
    public IosDialog view(View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (body.getChildCount() > 0) params.topMargin = ui.dp(12);
        body.addView(view, params);
        return this;
    }

    public IosDialog width(float dp) {
        widthDp = dp;
        return this;
    }

    /** Adds a text field; {@link #text()} reads it. The keyboard's Done presses the suggested button. */
    public IosDialog input(CharSequence hint, CharSequence value, int inputType) {
        input = new EditText(context);
        input.setHint(hint);
        input.setText(value);
        input.setSelectAllOnFocus(true);
        input.setSingleLine(true); // before the type: it would show a password
        input.setInputType(InputType.TYPE_CLASS_TEXT | inputType);
        input.setTextSize(15);
        input.setTextColor(text);
        input.setHintTextColor(ui.secondary);
        input.setPadding(ui.dp(10), ui.dp(9), ui.dp(10), ui.dp(9));
        GradientDrawable field = new GradientDrawable();
        field.setColor(context.getColor(R.color.menu_pressed));
        field.setCornerRadius(ui.dp(8));
        input.setBackground(field);
        input.setOnEditorActionListener((view, action, event) -> {
            if (suggested != null) suggested.performClick();
            return true;
        });
        return view(input);
    }

    /** What is in the text field, without spaces around it. */
    public String text() {
        return input.getText().toString().trim();
    }

    /** Adds a button. With two, the last one is on the right. {@code action} may be null. */
    public IosDialog button(int textRes, Style style, Runnable action) {
        TextView button = ui.label(context.getString(textRes), 17,
                style == Style.DESTRUCTIVE ? context.getColor(R.color.menu_destructive) : ui.accent, style == Style.STRONG);
        button.setGravity(Gravity.CENTER);
        StateListDrawable highlight = new StateListDrawable();
        highlight.addState(new int[] { android.R.attr.state_pressed }, new ColorDrawable(context.getColor(R.color.menu_pressed)));
        highlight.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
        button.setBackground(highlight);
        button.setOnClickListener(view -> {
            dismiss();
            if (action != null) action.run();
        });
        buttons.add(button);
        if (style == Style.STRONG) suggested = button;
        return this;
    }

    /** Adds the usual Cancel button. */
    public IosDialog cancel() {
        return button(R.string.settings_cancel, Style.PLAIN, null);
    }

    /** A tap beside it doesn't close it, for something that would be lost. */
    public IosDialog stay() {
        stays = true;
        return this;
    }

    /** Runs when it closes, however that happens. */
    public IosDialog onDismiss(Runnable action) {
        dialog.setOnDismissListener(closed -> action.run());
        return this;
    }

    public IosDialog show() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(context.getColor(R.color.menu_background));
        shape.setCornerRadius(ui.dp(CORNER_DP));
        card.setBackground(shape);
        card.setClipToOutline(true); // the buttons' highlights follow the corners
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(body);
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); // gives way when the screen is too low
        int line = Math.max(1, ui.dp(0.33f));
        boolean sideBySide = buttons.size() == 2;
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(sideBySide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        for (View button : buttons) {
            if (!sideBySide || row.getChildCount() == 0) addLine(sideBySide ? card : row, -1, line);
            else addLine(row, line, -1);
            row.addView(button, sideBySide ? new LinearLayout.LayoutParams(0, ui.dp(BUTTON_DP), 1)
                    : new LinearLayout.LayoutParams(-1, ui.dp(BUTTON_DP)));
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));

        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0.35f);
        window.setGravity(Gravity.CENTER);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | (input == null ? 0 : WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE));
        if (context instanceof Activity) { // stays full screen over the home screen
            window.getDecorView().setSystemUiVisibility(((Activity) context).getWindow().getDecorView().getSystemUiVisibility());
        }
        dialog.setCanceledOnTouchOutside(!stays);
        dialog.setContentView(card);
        int margin = ui.dp(32);
        window.setLayout(Math.min(ui.dp(widthDp), context.getResources().getDisplayMetrics().widthPixels - margin),
                WindowManager.LayoutParams.WRAP_CONTENT);
        dialog.show();
        if (input != null) input.requestFocus();
        card.setAlpha(0f);
        card.setScaleX(1.12f);
        card.setScaleY(1.12f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(new DecelerateInterpolator(2f)).start();
        return this;
    }

    private void addLine(LinearLayout to, int width, int height) {
        View line = new View(context);
        line.setBackgroundColor(separator);
        to.addView(line, new LinearLayout.LayoutParams(width, height));
    }

    public void dismiss() {
        dialog.dismiss();
    }
}
