package io.github.focus098xdd.luna.widgets;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * iPad-style widget gallery over the home screen (opened from the empty-space long-press
 * menu): a search field, the widget list on the left, and on the right the selected widget's
 * name, description, a sample preview in the chosen size (Small / Medium / Large) and an
 * "Add Widget" button. The home screen behind is blurred (Android 12+) and dimmed.
 *
 * <p>The preview is the real widget view ({@link WidgetViews}) in preview mode, at a fraction
 * of its home-screen size. "Add Widget" hands the choice to {@link Listener#onAddWidget},
 * which places it on the home grid. Built in code, sized in design units
 * ({@link DesignScale}); colours are the themed {@code widget_*} resources.
 */
public final class WidgetGalleryController {
    public interface Listener {
        /** The user picked a widget (provider: another app's, or null). The gallery has already closed. */
        void onAddWidget(WidgetCatalog.Kind kind, WidgetCatalog.Size size, String provider);
    }

    // Design units (tablet's 1200 x 720 canvas; a phone's 440 x 980 canvas uses the panel below).
    private static final float PANEL_WIDTH = 840f;
    private static final float PANEL_HEIGHT = 660f;
    private static final float PANEL_RADIUS = 36f;
    private static final float PADDING = 28f;
    private static final float LIST_WIDTH = 230f;
    private static final float PREVIEW_HEIGHT = 280f;
    /** The preview's size as a fraction of the widget's size on the home grid. */
    private static final float PREVIEW_SCALE = 0.6f;
    private static final float PHONE_PANEL_WIDTH = 400f;
    private static final float PHONE_PANEL_HEIGHT = 850f;
    private static final float PHONE_LIST_HEIGHT = 200f;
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
    private final int selectedColor;

    private FrameLayout root;
    private View panel;
    private LinearLayout list;
    private EditText search;
    private TextView nameView;
    private TextView descriptionView;
    private FrameLayout previewFrame;
    private LinearLayout sizeControl;
    private final List<View> rows = new ArrayList<>();
    /** What {@link #rows} show, in the same order. */
    private List<WidgetCatalog.Entry> entries = new ArrayList<>();
    private WidgetCatalog.Entry selected;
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
        fillList();
        selectedSize = WidgetCatalog.Size.SMALL;
        select(entries.get(0));
        filter(search.getText());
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

    /** Lists the widgets there are now: apps with widgets come and go. */
    private void fillList() {
        entries = WidgetCatalog.entries(activity);
        rows.clear();
        list.removeAllViews();
        for (WidgetCatalog.Entry entry : entries) {
            View row = listRow(entry);
            rows.add(row);
            list.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(52)));
        }
    }

    /** Selects a widget: highlights its row and shows its details and preview. */
    private void select(WidgetCatalog.Entry entry) {
        selected = entry;
        if (!entry.sizes.contains(selectedSize)) selectedSize = entry.sizes.get(0);
        for (int index = 0; index < rows.size(); index++) {
            rows.get(index).setBackground(entries.get(index) == entry ? rounded(selectedColor, 12) : null);
        }
        nameView.setText(entry.name);
        descriptionView.setText(entry.description);
        buildSizeControl();
        showPreview();
    }

    /** Shows the selected kind's widget at the selected size (scaled down), popping it in. */
    private void showPreview() {
        previewFrame.removeAllViews();
        int width = scale.px(selectedSize.gridWidth * PREVIEW_SCALE);
        int height = scale.px(selectedSize.gridHeight * PREVIEW_SCALE);
        WidgetView card = WidgetViews.create(activity, selected.kind, selectedSize, selected.provider, null);
        card.setPreview(true);
        card.setElevation(scale.px(6));
        previewFrame.addView(card, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        card.setScaleX(0.9f);
        card.setScaleY(0.9f);
        card.setAlpha(0f);
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260)
                .setInterpolator(new OvershootInterpolator(1.2f)).start();
    }

    /** Small / Medium / Large as an iOS segmented control. */
    private void buildSizeControl() {
        sizeControl.removeAllViews();
        for (WidgetCatalog.Size size : selected.sizes) {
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
        WidgetCatalog.Entry firstMatch = null;
        for (int index = 0; index < entries.size(); index++) {
            boolean match = needle.isEmpty() || entries.get(index).name.toString()
                    .toLowerCase(Locale.getDefault()).contains(needle);
            rows.get(index).setVisibility(match ? View.VISIBLE : View.GONE);
            if (match && firstMatch == null) firstMatch = entries.get(index);
        }
        if (firstMatch != null && rows.get(entries.indexOf(selected)).getVisibility() != View.VISIBLE) {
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
        search = new EditText(activity);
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

        // Body: list | details side by side on a tablet; on a phone the list sits on top.
        boolean phone = scale.isPhone();
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(phone ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        bodyParams.topMargin = scale.px(20);
        sheet.addView(body, bodyParams);

        ScrollView listScroll = new ScrollView(activity);
        listScroll.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(list);
        body.addView(listScroll, phone
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(PHONE_LIST_HEIGHT))
                : new LinearLayout.LayoutParams(scale.px(LIST_WIDTH), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout details = new LinearLayout(activity);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams detailsParams = phone
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
        if (phone) {
            detailsParams.topMargin = scale.px(12);
        } else {
            detailsParams.setMarginStart(scale.px(28));
        }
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
            WidgetCatalog.Entry entry = selected;
            WidgetCatalog.Size size = selectedSize;
            close();
            if (listener != null) listener.onAddWidget(entry.kind, size, entry.provider);
        });
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(scale.px(220), scale.px(44));
        addParams.topMargin = scale.px(16);
        details.addView(add, addParams);

        root.addView(sheet, new FrameLayout.LayoutParams(
                scale.px(phone ? PHONE_PANEL_WIDTH : PANEL_WIDTH),
                scale.px(phone ? PHONE_PANEL_HEIGHT : PANEL_HEIGHT), Gravity.CENTER));
        host.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** One widget's row: coloured icon tile (or its app's own icon) and name. */
    private View listRow(WidgetCatalog.Entry entry) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(scale.px(10), 0, scale.px(10), 0);
        ImageView tile = new ImageView(activity);
        tile.setImageDrawable(entry.icon);
        tile.setBackground(rounded(entry.kind.color, 8));
        if (entry.kind == WidgetCatalog.Kind.CUSTOM) {
            tile.setClipToOutline(true);
        } else {
            tile.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
            int tilePad = scale.px(6);
            tile.setPadding(tilePad, tilePad, tilePad, tilePad);
        }
        row.addView(tile, new LinearLayout.LayoutParams(scale.px(32), scale.px(32)));
        TextView name = label(entry.name, 16, textColor, false);
        name.setPadding(scale.px(12), 0, 0, 0);
        row.addView(name);
        row.setOnClickListener(view -> select(entry));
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
