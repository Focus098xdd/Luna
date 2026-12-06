package io.github.focus098xdd.luna.widgets;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.controlcenter.ControlCenterController;
import io.github.focus098xdd.luna.glass.LiquidGlass;
import io.github.focus098xdd.luna.ui.DesignScale;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * iPad-style widget gallery over the home screen (opened from the empty-space long-press
 * menu): a search field, the widget list on the left, and on the right the selected widget's
 * name, description, a sample preview in the chosen size (Small / Medium / Large) and an
 * "Add Widget" button. The home screen behind is blurred (Android 12+) and dimmed.
 *
 * <p>UI only for now: "Add Widget" hands the choice to {@link Listener#onAddWidget}; placing
 * widgets on the home grid is not implemented yet. Built in code, sized in design units
 * ({@link DesignScale}); colours are the themed {@code widget_*} resources.
 */
public final class WidgetGalleryController {
    public interface Listener {
        /** The user picked {@code kind} in {@code size}. The gallery has already closed. */
        void onAddWidget(WidgetCatalog.Kind kind, WidgetCatalog.Size size);
    }

    // Design units (1200-wide canvas).
    private static final float PANEL_WIDTH = 840f;
    private static final float PANEL_HEIGHT = 660f;
    private static final float PANEL_RADIUS = 36f;
    private static final float PADDING = 28f;
    private static final float LIST_WIDTH = 230f;
    private static final float PREVIEW_HEIGHT = 280f;
    private static final float SMALL = 132f;
    private static final float WIDE = 280f;
    private static final float CARD_RADIUS = 26f;
    private static final float BLUR = 20f;
    private static final int ACCENT = 0xFF007AFF;

    private final Activity activity;
    private final ViewGroup host;
    private final View homeContent;
    private final DesignScale scale;
    private final Listener listener;
    private final ControlCenterController.BackdropBlur blur;
    private final int textColor;
    private final int secondaryColor;
    private final int cardColor;
    private final int selectedColor;

    private FrameLayout root;
    private View panel;
    private LinearLayout list;
    private TextView nameView;
    private TextView descriptionView;
    private FrameLayout previewFrame;
    private LinearLayout sizeControl;
    private final List<View> rows = new ArrayList<>();
    private WidgetCatalog.Kind selectedKind = WidgetCatalog.Kind.CLOCK;
    private WidgetCatalog.Size selectedSize = WidgetCatalog.Size.SMALL;
    private boolean open;
    private Object backCallback;

    /** {@code host} gets the gallery as its top child; {@code blurTarget} is blurred behind it. */
    public WidgetGalleryController(Activity activity, ViewGroup host, View blurTarget, DesignScale scale,
                            Listener listener) {
        this.activity = activity;
        this.host = host;
        homeContent = blurTarget;
        this.scale = scale;
        this.listener = listener;
        blur = ControlCenterController.blurView(blurTarget);
        textColor = activity.getColor(R.color.widget_text);
        secondaryColor = activity.getColor(R.color.widget_secondary);
        cardColor = activity.getColor(R.color.widget_card);
        selectedColor = activity.getColor(R.color.widget_selected);
    }

    /** True while the gallery is shown. */
    public boolean isOpen() {
        return open;
    }

    /** Shows the gallery over a fresh snapshot of home, with Clock in Small selected. */
    public void open() {
        if (open) return;
        open = true;
        if (root == null) build();
        LiquidGlass.snapshot(homeContent, LiquidGlass.HOME_SNAPSHOT,
                activity.getColor(R.color.home_background), activity.getColor(R.color.widget_scrim));
        selectedKind = WidgetCatalog.Kind.CLOCK;
        selectedSize = WidgetCatalog.Size.SMALL;
        select(selectedKind);
        root.setVisibility(View.VISIBLE);
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(250).setInterpolator(new DecelerateInterpolator())
                .setUpdateListener(animation -> setBlur(animation.getAnimatedFraction()))
                .start();
        panel.setScaleX(0.94f);
        panel.setScaleY(0.94f);
        panel.setTranslationY(scale.px(24));
        panel.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(380)
                .setInterpolator(new OvershootInterpolator(0.9f)).start();
        registerBack();
    }

    /** Hides the gallery with a fade and shrink. */
    public void close() {
        if (!open) return;
        open = false;
        unregisterBack();
        hideKeyboard();
        panel.animate().scaleX(0.96f).scaleY(0.96f).translationY(scale.px(16)).setDuration(200)
                .setInterpolator(new AccelerateInterpolator()).start();
        root.animate().alpha(0f).setDuration(200).setInterpolator(new AccelerateInterpolator())
                .setUpdateListener(animation -> setBlur(1f - animation.getAnimatedFraction()))
                .withEndAction(() -> {
                    if (open) return;
                    root.setVisibility(View.GONE);
                    setBlur(0f);
                }).start();
    }

    /** Blurs the home screen behind for progress 0 (none) to 1 (full). */
    private void setBlur(float progress) {
        if (blur != null) blur.setRadius(progress * scale.px(BLUR));
    }

    // ---- Selection ----

    /** Selects a widget kind: highlights its row and shows its details and preview. */
    private void select(WidgetCatalog.Kind kind) {
        selectedKind = kind;
        if (!kind.sizes().contains(selectedSize)) selectedSize = kind.sizes().get(0);
        WidgetCatalog.Kind[] kinds = WidgetCatalog.Kind.values();
        for (int index = 0; index < rows.size(); index++) {
            rows.get(index).setBackground(kinds[index] == kind ? rounded(selectedColor, 12) : null);
        }
        nameView.setText(kind.nameRes);
        descriptionView.setText(kind.descriptionRes);
        buildSizeControl();
        showPreview();
    }

    /** Shows the selected kind's sample card at the selected size, popping it in. */
    private void showPreview() {
        previewFrame.removeAllViews();
        int width = scale.px(selectedSize == WidgetCatalog.Size.SMALL ? SMALL : WIDE);
        int height = scale.px(selectedSize == WidgetCatalog.Size.LARGE ? WIDE : SMALL);
        View card = previewCard(selectedKind);
        previewFrame.addView(card, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        card.setScaleX(0.9f);
        card.setScaleY(0.9f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260)
                .setInterpolator(new OvershootInterpolator(1.2f)).start();
    }

    /** A sample of the widget: icon at the top, a big value and a caption at the bottom. */
    private View previewCard(WidgetCatalog.Kind kind) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = scale.px(18);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(rounded(cardColor, CARD_RADIUS));
        card.setElevation(scale.px(6));

        ImageView icon = new ImageView(activity);
        icon.setImageResource(kind.iconRes);
        icon.setImageTintList(ColorStateList.valueOf(kind.color));
        card.addView(icon, new LinearLayout.LayoutParams(scale.px(30), scale.px(30)));

        View spacer = new View(activity);
        card.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));

        String[] sample = sampleText(kind);
        if (!TextUtils.isEmpty(sample[0])) {
            TextView value = label(sample[0], 30, textColor, true);
            card.addView(value);
        }
        TextView caption = label(sample[1], 13, secondaryColor, false);
        card.addView(caption);
        return card;
    }

    /** {value, caption} shown in the preview. Live where it costs nothing, else a placeholder. */
    private String[] sampleText(WidgetCatalog.Kind kind) {
        Date now = new Date();
        Locale locale = Locale.getDefault();
        switch (kind) {
            case CLOCK:
                return new String[] { new SimpleDateFormat("HH:mm", locale).format(now),
                        new SimpleDateFormat("EEE d MMM", locale).format(now) };
            case BATTERY:
                Intent battery = activity.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                int level = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int max = battery == null ? 100 : battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                String percent = level < 0 || max <= 0 ? "—"
                        : activity.getString(R.string.island_percent, Math.round(level * 100f / max));
                return new String[] { percent, activity.getString(R.string.widget_this_tablet) };
            case CALENDAR:
                return new String[] { new SimpleDateFormat("d", locale).format(now),
                        new SimpleDateFormat("EEEE", locale).format(now) + " · "
                                + activity.getString(R.string.widget_no_events) };
            case WEATHER:
                return new String[] { "—°", activity.getString(R.string.widget_weather_placeholder) };
            case MUSIC:
                return new String[] { null, activity.getString(R.string.control_not_playing) };
            case PHOTOS:
            default:
                return new String[] { null, activity.getString(kind.nameRes) };
        }
    }

    /** Small / Medium / Large as an iOS segmented control. */
    private void buildSizeControl() {
        sizeControl.removeAllViews();
        for (WidgetCatalog.Size size : selectedKind.sizes()) {
            TextView segment = label(activity.getString(size.labelRes), 13, textColor, size == selectedSize);
            segment.setGravity(Gravity.CENTER);
            if (size == selectedSize) segment.setBackground(rounded(activity.getColor(R.color.widget_segment_selected), 8));
            segment.setOnClickListener(view -> {
                if (selectedSize == size) return;
                selectedSize = size;
                buildSizeControl();
                showPreview();
            });
            sizeControl.addView(segment, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
    }

    /** Shows only kinds whose name contains query, keeping a visible one selected. */
    private void filter(CharSequence query) {
        String needle = query.toString().trim().toLowerCase(Locale.getDefault());
        WidgetCatalog.Kind[] kinds = WidgetCatalog.Kind.values();
        WidgetCatalog.Kind firstMatch = null;
        for (int index = 0; index < kinds.length; index++) {
            boolean match = needle.isEmpty() || activity.getString(kinds[index].nameRes)
                    .toLowerCase(Locale.getDefault()).contains(needle);
            rows.get(index).setVisibility(match ? View.VISIBLE : View.GONE);
            if (match && firstMatch == null) firstMatch = kinds[index];
        }
        if (firstMatch != null && rows.get(selectedKind.ordinal()).getVisibility() != View.VISIBLE) {
            select(firstMatch);
        }
    }

    // ---- Views ----

    /** Creates the gallery: scrim, panel, header, search, list, details and Add button. */
    private void build() {
        root = new FrameLayout(activity);
        root.setBackgroundColor(activity.getColor(R.color.widget_scrim));
        root.setOnClickListener(view -> close()); // tap outside the panel
        root.setVisibility(View.GONE);

        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        int pad = scale.px(PADDING);
        sheet.setPadding(pad, pad, pad, pad);
        sheet.setBackground(rounded(activity.getColor(R.color.widget_sheet), PANEL_RADIUS));
        sheet.setElevation(scale.px(24));
        sheet.setClickable(true); // taps on the panel never close it
        LiquidGlass.apply(sheet, scale.px(PANEL_RADIUS), R.color.liquid_glass_menu_tint,
                LiquidGlass.HOME_SNAPSHOT, 0);
        panel = sheet;

        // Header: title and Done.
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label(activity.getString(R.string.widget_gallery_title), 28, textColor, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView done = label(activity.getString(R.string.widget_done), 17, ACCENT, true);
        done.setOnClickListener(view -> close());
        header.addView(done);
        sheet.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(40)));

        // Search.
        EditText search = new EditText(activity);
        search.setHint(R.string.widget_search);
        search.setHintTextColor(secondaryColor);
        search.setTextColor(textColor);
        search.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(15));
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setPadding(scale.px(16), 0, scale.px(16), 0);
        search.setBackground(rounded(activity.getColor(R.color.widget_search), 20));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) search.setTypeface(activity.getResources().getFont(R.font.inter));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filter(s);
            }

            @Override public void afterTextChanged(Editable s) { }
        });
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, scale.px(40));
        searchParams.topMargin = scale.px(16);
        sheet.addView(search, searchParams);

        // Body: list | details.
        LinearLayout body = new LinearLayout(activity);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        bodyParams.topMargin = scale.px(20);
        sheet.addView(body, bodyParams);

        ScrollView listScroll = new ScrollView(activity);
        listScroll.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(list);
        body.addView(listScroll, new LinearLayout.LayoutParams(scale.px(LIST_WIDTH), ViewGroup.LayoutParams.MATCH_PARENT));
        for (WidgetCatalog.Kind kind : WidgetCatalog.Kind.values()) {
            View row = listRow(kind);
            rows.add(row);
            list.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(52)));
        }

        LinearLayout details = new LinearLayout(activity);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        detailsParams.setMarginStart(scale.px(28));
        body.addView(details, detailsParams);

        nameView = label("", 22, textColor, true);
        nameView.setGravity(Gravity.CENTER);
        details.addView(nameView);
        descriptionView = label("", 14, secondaryColor, false);
        descriptionView.setGravity(Gravity.CENTER);
        descriptionView.setPadding(0, scale.px(4), 0, 0);
        details.addView(descriptionView);

        previewFrame = new FrameLayout(activity);
        previewFrame.setClipChildren(false);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, scale.px(PREVIEW_HEIGHT));
        previewParams.topMargin = scale.px(16);
        details.addView(previewFrame, previewParams);

        sizeControl = new LinearLayout(activity);
        int inner = scale.px(2);
        sizeControl.setPadding(inner, inner, inner, inner);
        sizeControl.setBackground(rounded(activity.getColor(R.color.widget_search), 9));
        LinearLayout.LayoutParams sizeParams = new LinearLayout.LayoutParams(scale.px(300), scale.px(32));
        sizeParams.topMargin = scale.px(18);
        details.addView(sizeControl, sizeParams);

        TextView add = label(activity.getString(R.string.widget_add_button), 16, 0xFFFFFFFF, true);
        add.setGravity(Gravity.CENTER);
        add.setBackground(rounded(ACCENT, 22));
        add.setOnClickListener(view -> {
            WidgetCatalog.Kind kind = selectedKind;
            WidgetCatalog.Size size = selectedSize;
            close();
            if (listener != null) listener.onAddWidget(kind, size);
        });
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(scale.px(220), scale.px(44));
        addParams.topMargin = scale.px(16);
        details.addView(add, addParams);

        root.addView(sheet, new FrameLayout.LayoutParams(scale.px(PANEL_WIDTH), scale.px(PANEL_HEIGHT), Gravity.CENTER));
        host.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** One widget kind row: coloured icon tile and name. */
    private View listRow(WidgetCatalog.Kind kind) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(scale.px(10), 0, scale.px(10), 0);
        ImageView tile = new ImageView(activity);
        tile.setImageResource(kind.iconRes);
        tile.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
        int tilePad = scale.px(6);
        tile.setPadding(tilePad, tilePad, tilePad, tilePad);
        tile.setBackground(rounded(kind.color, 8));
        row.addView(tile, new LinearLayout.LayoutParams(scale.px(32), scale.px(32)));
        TextView name = label(activity.getString(kind.nameRes), 16, textColor, false);
        name.setPadding(scale.px(12), 0, 0, 0);
        row.addView(name);
        row.setOnClickListener(view -> select(kind));
        return row;
    }

    /** A text view in Inter in design units. */
    private TextView label(CharSequence text, float sizeDesign, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(sizeDesign));
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setTypeface(activity.getResources().getFont(R.font.inter), bold ? Typeface.BOLD : Typeface.NORMAL);
        } else if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    /** A rounded rectangle of one colour, radius in design units. */
    private GradientDrawable rounded(int color, float radiusDesign) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(scale.px(radiusDesign));
        return shape;
    }

    /** Hides the on-screen keyboard (from the search field). */
    private void hideKeyboard() {
        InputMethodManager input = activity.getSystemService(InputMethodManager.class);
        if (input != null && root != null) input.hideSoftInputFromWindow(root.getWindowToken(), 0);
        if (root != null) root.clearFocus();
    }

    /** Lets Back close the gallery (Android 13+). */
    private void registerBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback != null) return;
        OnBackInvokedCallback callback = this::close;
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
        backCallback = callback;
    }

    /** Stops handling Back. */
    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback == null) return;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
        backCallback = null;
    }
}
