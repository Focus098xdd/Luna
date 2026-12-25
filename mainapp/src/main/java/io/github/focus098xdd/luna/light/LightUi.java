package io.github.focus098xdd.luna.light;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.ui.AppWindow;

/** The look of LunaLight: always dark, so that the photo's colours are judged against black, as in Lightroom. */
final class LightUi {
    static final int BLACK = 0xFF000000;
    static final int PANEL = 0xFF1E1E1E;
    static final int RAISED = 0xFF383838;
    static final int ACCENT = 0xFF3D7EE8;
    static final int TEXT = 0xFFE8E8E8;
    static final int MUTED = 0xFFA6A6A6;

    final SettingsUi base;
    private final Context context;

    LightUi(Context context) {
        this.context = context;
        base = new SettingsUi(context);
    }

    /** A configuration override for the dark colours, whatever Luna's theme is. */
    static Configuration dark(Context context) {
        Configuration config = new Configuration();
        config.uiMode = (context.getResources().getConfiguration().uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_YES;
        return config;
    }

    static void show(Activity activity, View root) {
        AppWindow.show(activity, root);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(activity.getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
    }

    int dp(float value) {
        return base.dp(value);
    }

    TextView label(CharSequence text, float size, int color) {
        return base.label(text, size, color, false);
    }

    private Drawable touch(int color, float corner) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(corner));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(corner));
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, mask);
    }

    /** A 44dp button with only an icon. */
    ImageView iconButton(int icon, int description, Runnable action) {
        ImageView button = new ImageView(context);
        button.setImageResource(icon);
        button.setColorFilter(TEXT);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(context.getString(description));
        button.setBackground(touch(0, 22));
        button.setOnClickListener(view -> action.run());
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        return button;
    }

    /** An icon over its name, as in the strips at the edge. */
    View tool(int icon, int name, boolean selected, int selectedColor, Runnable action) {
        LinearLayout tool = new LinearLayout(context);
        tool.setOrientation(LinearLayout.VERTICAL);
        tool.setGravity(Gravity.CENTER);
        tool.setBackground(touch(selected ? selectedColor : 0, 8));
        ImageView image = new ImageView(context);
        image.setImageResource(icon);
        image.setColorFilter(selected ? 0xFFFFFFFF : MUTED);
        tool.addView(image, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView text = label(context.getString(name), 11, selected ? 0xFFFFFFFF : MUTED);
        text.setSingleLine(true);
        text.setPadding(0, dp(4), 0, 0);
        tool.addView(text, new LinearLayout.LayoutParams(-2, -2));
        tool.setSelected(selected);
        tool.setOnClickListener(view -> action.run());
        return tool;
    }

    /** A rounded button with text. */
    TextView chip(CharSequence text, boolean selected, Runnable action) {
        TextView chip = label(text, 14, selected ? 0xFFFFFFFF : TEXT);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(14), 0, dp(14), 0);
        chip.setMinHeight(dp(40));
        chip.setBackground(touch(selected ? ACCENT : RAISED, 8));
        chip.setSelected(selected);
        chip.setOnClickListener(view -> action.run());
        return chip;
    }
}
