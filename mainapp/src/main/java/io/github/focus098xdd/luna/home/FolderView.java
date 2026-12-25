package io.github.focus098xdd.luna.home;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.apps.AppIconFactory;
import io.github.focus098xdd.luna.apps.AppIconView;
import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.ui.DesignScale;

/** An open folder: its name over a rounded panel of its apps, above the blurred home screen. A tap outside closes it. */
@SuppressLint("ViewConstructor") // only made in code
final class FolderView extends FrameLayout {
    /** The panel is always 3 x 3, however few apps are in it; more apps scroll. */
    private static final int ACROSS = 3;
    private static final int DIM = 0x40000000;
    /** Android 11 and older can't blur, so the home screen is darkened more. */
    private static final int DIM_WITHOUT_BLUR = 0xB3000000;

    private final Activity activity;
    private final View behind;
    private final LinearLayout card;
    private Object backCallback;

    FolderView(Activity activity, View behind, HomeFolder folder, AppIconFactory icons, DesignScale scale,
               HomeEditController editor) {
        super(activity);
        this.activity = activity;
        this.behind = behind;
        SettingsUi ui = new SettingsUi(activity);
        boolean blurs = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        setBackgroundColor(blurs ? DIM : DIM_WITHOUT_BLUR);
        setOnClickListener(view -> close());

        card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView name = ui.label(folder.label, 28, 0xFFFFFFFF, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(ui.dp(16), ui.dp(8), ui.dp(16), ui.dp(20));
        name.setOnClickListener(view -> editor.renameFolder(folder));
        card.addView(name);

        float labelSize = HomeScreenController.labelSizePx(scale);
        float labelGap = HomeScreenController.labelGapPx(scale);
        int cellWidth = Math.round(icons.iconSizePx() * 1.55f);
        int cellHeight = icons.iconSizePx() + AppIconView.labelHeight(labelSize, labelGap);
        int gap = Math.round(icons.iconSizePx() * 0.3f);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(gap, gap, gap, 0);
        LinearLayout row = null;
        for (int i = 0; i < folder.apps.size(); i++) {
            if (i % ACROSS == 0) {
                row = new LinearLayout(activity);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(cellWidth * ACROSS, cellHeight);
                params.bottomMargin = gap;
                rows.addView(row, params);
            }
            LauncherApp app = folder.apps.get(i);
            AppIconView icon = icons.createAppIcon(app, this::remove);
            icon.setLabel(app.label, labelSize, labelGap);
            editor.attachFolderIcon(icon, app);
            row.addView(icon, new LinearLayout.LayoutParams(cellWidth, cellHeight));
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        GradientDrawable panel = new GradientDrawable();
        panel.setColor(0x4DFFFFFF);
        panel.setCornerRadius(icons.iconSizePx() * 0.55f);
        scroll.setBackground(panel);
        scroll.setClipToOutline(true);
        card.addView(scroll, new LinearLayout.LayoutParams(-2, gap + ACROSS * (cellHeight + gap)));
        addView(card, new LayoutParams(-2, -2, Gravity.CENTER));
    }

    /** Grows out of the folder's icon. */
    void open(FrameLayout over, View icon) {
        over.addView(this, new LayoutParams(-1, -1));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            float radius = 24 * getResources().getDisplayMetrics().density;
            behind.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            OnBackInvokedCallback callback = this::close;
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            backCallback = callback;
        }
        int[] at = new int[2];
        icon.getLocationOnScreen(at);
        float fromX = at[0] + icon.getWidth() / 2f - over.getWidth() / 2f;
        float fromY = at[1] + icon.getHeight() / 2f - over.getHeight() / 2f;
        setAlpha(0f);
        card.setScaleX(0.2f);
        card.setScaleY(0.2f);
        card.setTranslationX(fromX);
        card.setTranslationY(fromY);
        animate().alpha(1f).setDuration(180).start();
        card.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(260)
                .setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    boolean isOpen() {
        return getParent() != null && isClickable();
    }

    void close() {
        if (!isOpen()) return;
        setClickable(false);
        release();
        animate().alpha(0f).setDuration(160).withEndAction(this::remove).start();
    }

    /** Closes at once: an app opens, or the grid below is rebuilt. */
    void remove() {
        setClickable(false);
        release();
        if (getParent() != null) ((FrameLayout) getParent()).removeView(this);
    }

    /** Ends the blur and gives Back away. */
    private void release() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) behind.setRenderEffect(null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && backCallback != null) {
            activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
        }
        backCallback = null;
    }
}
