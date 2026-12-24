package io.github.focus098xdd.luna;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.DateUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import com.example.luna.feature.apple.AirPlayService;
import com.example.luna.feature.apple.AirPods;
import com.example.luna.feature.apple.ApplePrefs;
import com.example.luna.common.LunaModuleApi;
import com.example.luna.common.ModuleStatus;
import com.example.luna.common.Peer;
import com.example.luna.feature.board.LunaBoardModule;
import com.example.luna.feature.link.LinkInvite;
import com.example.luna.feature.link.LinkNode;
import com.example.luna.feature.link.LinkResult;
import com.example.luna.feature.link.LunaLink;
import com.example.luna.feature.link.QrCodes;
import com.example.luna.feature.link.ScanActivity;

import io.github.focus098xdd.luna.controlcenter.ControlCenterController;
import io.github.focus098xdd.luna.glass.LiquidGlass;
import io.github.focus098xdd.luna.home.HomeLayoutStore;
import io.github.focus098xdd.luna.overlay.DynamicIsland;
import io.github.focus098xdd.luna.overlay.StandbyMode;
import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.system.RootShell;
import io.github.focus098xdd.luna.system.ShizukuShell;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.IosContextMenu;
import io.github.focus098xdd.luna.ui.LunaTheme;
import io.github.focus098xdd.luna.wallpaper.WallpaperController;
import io.github.focus098xdd.luna.wallpaper.WallpaperStore;
import io.github.focus098xdd.lunaboard.keyboard.Language;
import io.github.focus098xdd.lunaboard.settings.BoardPrefs;

import java.util.ArrayList;
import java.util.List;

/**
 * "Luna Settings": Luna's settings as their own app (it has a launcher icon and its own task),
 * laid out like iPad Settings. A sidebar of grouped rows with coloured icon tiles on the left;
 * the selected section on the right as grouped cards with switches and checkmarks. Icons keep
 * Luna's default size and shape (not adjustable here, by design).
 *
 * <p>Changes are saved where Luna keeps them (theme, icon preferences, home layout, wallpaper,
 * AssistiveTouch) and then {@link #markChanged} bumps a stamp; MainActivity rebuilds itself
 * when it comes back to the front and sees a new stamp.
 */
public class SettingsActivity extends Activity {
    private static final String PREFS = "luna_settings";
    private static final String KEY_CHANGED = "changed";
    private static final String STATE_SECTION = "section";
    private static final int REQUEST_PICK_WALLPAPER = 4201;
    private static final int REQUEST_APPLE_PERMISSIONS = 4202;
    private static final int REQUEST_LINK_PERMISSION = 4203;
    private static final int REQUEST_LINK_SCAN = 4204;

    private static final int APPEARANCE = 0;
    private static final int HOME_SCREEN = 1;
    private static final int WALLPAPER = 2;
    private static final int CONTROL_CENTER = 3;
    private static final int ASSISTIVE_TOUCH = 4;
    private static final int DEFAULT_HOME = 5;
    private static final int ABOUT = 6;
    private static final int DYNAMIC_ISLAND = 7;
    private static final int STANDBY_MODE = 8;
    private static final int MODULES = 9;
    private static final int APPLE = 10;
    private static final int LINK = 11;
    private static final int BOARD = 12;
    /** The manifest alias behind the keyboard's settings button in Android. */
    private static final String BOARD_ALIAS = "io.github.focus098xdd.luna.BoardSettings";

    // iOS Settings tile colours.
    private static final int BLUE = 0xFF007AFF;
    private static final int INDIGO = 0xFF5856D6;
    private static final int CYAN = 0xFF32ADE6;
    private static final int GRAY = 0xFF8E8E93;
    private static final int GREEN = 0xFF34C759;
    private static final int DARK_GRAY = 0xFF48484A;

    private SettingsUi ui;
    private int section = APPEARANCE;
    private final List<View> sidebarRows = new ArrayList<>();
    private final List<TextView> sidebarTitles = new ArrayList<>();
    private ScrollView detailScroll;
    private LinearLayout detail;
    /** A phone shows one pane at a time: the section list, or the section itself. */
    private boolean phone;
    private boolean detailShown;
    private ScrollView sidebarScroll;
    private View sidebarDivider;

    /** The last time anything was changed here; MainActivity compares it on resume. */
    static long changeStamp(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getLong(KEY_CHANGED, 0L);
    }

    /** Bumps the change stamp so the home screen recreates itself when it resumes. */
    private void markChanged() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putLong(KEY_CHANGED, System.currentTimeMillis()).apply();
    }

    /** Applies Luna's own light / dark theme to this activity. */
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LunaTheme.override(base));
    }

    /** Builds the two-pane layout (sidebar + detail) and shows the remembered section. */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new SettingsUi(this);
        LunaLink.sync(this); // the home screen may not have run yet
        if (state != null) section = state.getInt(STATE_SECTION, APPEARANCE);
        boolean toBoard = state == null && getComponentName().getClassName().equals(BOARD_ALIAS);
        if (toBoard) section = BOARD;
        // Portrait on a phone, landscape on a tablet, like the home screen.
        setRequestedOrientation(DesignScale.isPhoneScreen(this)
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        configureWindow();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(ui.background);

        phone = DesignScale.isPhoneScreen(this);
        sidebarScroll = new ScrollView(this);
        sidebarScroll.setVerticalScrollBarEnabled(false);
        sidebarScroll.addView(buildSidebar());
        root.addView(sidebarScroll, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, phone ? 1f : 0.36f));

        sidebarDivider = new View(this);
        sidebarDivider.setBackgroundColor(ui.separator);
        sidebarDivider.setVisibility(phone ? View.GONE : View.VISIBLE);
        root.addView(sidebarDivider, new LinearLayout.LayoutParams(
                phone ? 0 : Math.max(1, ui.dp(0.33f)), ViewGroup.LayoutParams.MATCH_PARENT));

        detailScroll = new ScrollView(this);
        detailScroll.setVerticalScrollBarEnabled(false);
        // Takes the first focus, so a text field on a page doesn't scroll to itself.
        detailScroll.setFocusableInTouchMode(true);
        detailScroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setPadding(0, 0, 0, ui.dp(40));
        detailScroll.addView(detail);
        root.addView(detailScroll, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, phone ? 0f : 0.64f));

        setContentView(root);
        select(section, false);
        if (phone && !toBoard) showSections(); // a phone starts on the list of sections
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
    }

    /** Leaves a phone section before it leaves the screen. */
    private void handleBack() {
        if (phone && detailShown) {
            showSections();
        } else {
            finish();
        }
    }

    /** On a phone: hides the section list and shows the section full screen. */
    private void showDetail() {
        detailShown = true;
        LinearLayout.LayoutParams sidebarParams =
                (LinearLayout.LayoutParams) sidebarScroll.getLayoutParams();
        sidebarParams.width = 0;
        sidebarParams.weight = 0f;
        sidebarScroll.setLayoutParams(sidebarParams);
        sidebarDivider.setVisibility(View.GONE);
        LinearLayout.LayoutParams detailParams =
                (LinearLayout.LayoutParams) detailScroll.getLayoutParams();
        detailParams.width = 0;
        detailParams.weight = 1f;
        detailScroll.setLayoutParams(detailParams);
    }

    /** On a phone: back to the list of sections. */
    private void showSections() {
        stopLink();
        detailShown = false;
        LinearLayout.LayoutParams sidebarParams =
                (LinearLayout.LayoutParams) sidebarScroll.getLayoutParams();
        sidebarParams.width = 0;
        sidebarParams.weight = 1f;
        sidebarScroll.setLayoutParams(sidebarParams);
        LinearLayout.LayoutParams detailParams =
                (LinearLayout.LayoutParams) detailScroll.getLayoutParams();
        detailParams.width = 0;
        detailParams.weight = 0f;
        detailScroll.setLayoutParams(detailParams);
    }

    /** Android 12 and below: Back leaves a phone section before it leaves the screen. */
    @SuppressLint("GestureBackNavigation") // Android 13+ uses the OnBackInvokedCallback above.
    @SuppressWarnings("deprecation") // Plain Activity has no OnBackPressedDispatcher.
    @Override public void onBackPressed() {
        if (phone && detailShown) {
            showSections();
            return;
        }
        super.onBackPressed();
    }

    /** Rebuilds sections whose state can change outside this screen. */
    @Override protected void onResume() {
        super.onResume();
        // AssistiveTouch, notification access and the default home app can change outside this screen.
        if (section == ASSISTIVE_TOUCH || section == DYNAMIC_ISLAND || section == STANDBY_MODE
                || section == DEFAULT_HOME || section == MODULES || section == APPLE
                || ((section == LINK || section == BOARD) && (!phone || detailShown))) {
            select(section, false);
        }
    }

    /** The keyboard picker is a dialog: when it closes, only the focus comes back. */
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && section == BOARD && (!phone || detailShown)
                && boardSelected != LunaBoardModule.isSelected(this)) {
            select(BOARD, false);
        }
    }

    /** Stops looking for LunaLink devices while nobody can see them. */
    @Override protected void onPause() {
        stopLink();
        super.onPause();
    }

    /** Remembers the open section across recreation. */
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt(STATE_SECTION, section);
    }

    /** Colours the system bars and makes the window immersive. */
    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(ui.background);
        window.setNavigationBarColor(ui.background);
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // ---- Sidebar ----

    /** The left column: large title, Luna card and the grouped section rows. */
    private View buildSidebar() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, 0, 0, ui.dp(30));
        column.addView(ui.largeTitle(getString(R.string.settings_title)));

        // The "Apple ID" style card: Luna's icon, name and what it is.
        LinearLayout card = ui.group();
        LinearLayout lunaRow = ui.baseRow(null);
        lunaRow.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher_round);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(ui.dp(60), ui.dp(60));
        iconParams.setMarginEnd(ui.dp(14));
        lunaRow.addView(icon, iconParams);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(ui.label(getString(R.string.app_name), 22, ui.text, true));
        TextView subtitle = ui.label(getString(R.string.settings_luna_subtitle), 13, ui.secondary, false);
        subtitle.setPadding(0, ui.dp(5), 0, 0);
        names.addView(subtitle);
        lunaRow.addView(names);
        card.addView(lunaRow);
        column.addView(card, ui.groupParams());

        addSidebarGroup(column,
                new int[] { APPEARANCE, HOME_SCREEN, WALLPAPER });
        addSidebarGroup(column,
                new int[] { CONTROL_CENTER, DYNAMIC_ISLAND, ASSISTIVE_TOUCH, STANDBY_MODE });
        addSidebarGroup(column,
                new int[] { BOARD, LINK, APPLE, MODULES });
        addSidebarGroup(column,
                new int[] { DEFAULT_HOME, ABOUT });
        return column;
    }

    /** Adds one rounded group of section rows to the sidebar. */
    private void addSidebarGroup(LinearLayout column, int[] sections) {
        View spacer = new View(this);
        column.addView(spacer, new LinearLayout.LayoutParams(1, ui.dp(28)));
        LinearLayout group = ui.group();
        for (int item : sections) {
            int index = item;
            View row = ui.row(sectionIcon(item), sectionColor(item), getString(sectionTitle(item)), null,
                    () -> select(index, true));
            ui.addRow(group, row, SettingsUi.inset(true));
            while (sidebarRows.size() <= item) {
                sidebarRows.add(null);
                sidebarTitles.add(null);
            }
            sidebarRows.set(item, row);
            sidebarTitles.set(item, findTitle((ViewGroup) row));
        }
        column.addView(group, ui.groupParams());
    }

    /** The title text view inside a sidebar row (to recolour it when selected). */
    private static TextView findTitle(ViewGroup row) {
        for (int index = 0; index < row.getChildCount(); index++) {
            if (row.getChildAt(index) instanceof TextView) return (TextView) row.getChildAt(index);
        }
        return null;
    }

    /** The title string of a section. */
    private static int sectionTitle(int item) {
        switch (item) {
            case APPEARANCE: return R.string.settings_appearance;
            case HOME_SCREEN: return R.string.settings_home_screen;
            case WALLPAPER: return R.string.settings_wallpaper;
            case CONTROL_CENTER: return R.string.settings_control_center;
            case ASSISTIVE_TOUCH: return R.string.assistive_touch;
            case DYNAMIC_ISLAND: return R.string.dynamic_island;
            case STANDBY_MODE: return R.string.standby_mode;
            case DEFAULT_HOME: return R.string.settings_default_home;
            case MODULES: return R.string.settings_modules;
            case APPLE: return R.string.settings_apple;
            case LINK: return R.string.settings_link;
            case BOARD: return R.string.settings_board;
            default: return R.string.settings_about;
        }
    }

    /** The tile icon of a section. */
    private static int sectionIcon(int item) {
        switch (item) {
            case APPEARANCE: return R.drawable.ic_control_brightness;
            case HOME_SCREEN: return R.drawable.ic_settings_grid;
            case WALLPAPER: return R.drawable.ic_menu_wallpaper;
            case CONTROL_CENTER: return R.drawable.ic_at_control_center;
            case ASSISTIVE_TOUCH: return R.drawable.ic_menu_assistive;
            case DYNAMIC_ISLAND: return R.drawable.ic_settings_island;
            case STANDBY_MODE: return R.drawable.ic_settings_island;
            case DEFAULT_HOME: return R.drawable.ic_at_home;
            case MODULES: return R.drawable.ic_settings_car;
            case APPLE: return R.drawable.ic_bluetooth_on;
            case LINK: return R.drawable.ic_settings_link;
            case BOARD: return R.drawable.ic_settings_keyboard;
            default: return R.drawable.ic_settings_info;
        }
    }

    /** The tile colour of a section. */
    private static int sectionColor(int item) {
        switch (item) {
            case APPEARANCE: return BLUE;
            case HOME_SCREEN: return INDIGO;
            case WALLPAPER: return CYAN;
            case ASSISTIVE_TOUCH: return BLUE;
            case DYNAMIC_ISLAND: return DARK_GRAY;
            case STANDBY_MODE: return 0xFFFF9F0A;
            case DEFAULT_HOME: return GREEN;
            case MODULES: return BLUE;
            case APPLE: return DARK_GRAY;
            case LINK: return GREEN;
            case BOARD: return GRAY;
            default: return GRAY;
        }
    }

    /** Highlights a sidebar row (blue, white text, like iPad) and shows its section. */
    private void select(int item, boolean animate) {
        section = item;
        for (int index = 0; index < sidebarRows.size(); index++) {
            View row = sidebarRows.get(index);
            TextView title = sidebarTitles.get(index);
            if (row == null) continue;
            boolean selected = index == item;
            if (selected) {
                row.setBackgroundColor(ui.accent);
            } else {
                row.setBackground(ui.rowHighlight());
            }
            if (title != null) title.setTextColor(selected ? ui.selectedText : ui.text);
        }
        if (item != LINK) stopLink();
        detail.removeAllViews();
        if (phone) {
            // A row back to the list of sections (the phone shows one pane at a time).
            detail.addView(ui.actionRow(getString(R.string.settings_back), false, this::showSections),
                    ui.groupParams());
        }
        detail.addView(ui.navTitle(getString(sectionTitle(item))));
        switch (item) {
            case APPEARANCE: buildAppearance(); break;
            case HOME_SCREEN: buildHomeScreen(); break;
            case WALLPAPER: buildWallpaper(); break;
            case CONTROL_CENTER: buildControlCenter(); break;
            case ASSISTIVE_TOUCH: buildAssistiveTouch(); break;
            case DYNAMIC_ISLAND: buildDynamicIsland(); break;
            case STANDBY_MODE: buildStandbyMode(); break;
            case DEFAULT_HOME: buildDefaultHome(); break;
            case MODULES: buildModules(); break;
            case APPLE: buildApple(); break;
            case LINK: buildLink(); break;
            case BOARD: buildBoard(); break;
            default: buildAbout(); break;
        }
        if (animate) {
            detailScroll.scrollTo(0, 0);
            detail.setAlpha(0f);
            detail.animate().alpha(1f).setDuration(160).start();
        }
        if (phone) showDetail();
    }

    /** Adds a rounded group to the detail pane with an optional header and footer. */
    private void addGroup(CharSequence header, LinearLayout group, CharSequence footer) {
        if (header != null) {
            detail.addView(ui.header(header));
        } else {
            View spacer = new View(this);
            detail.addView(spacer, new LinearLayout.LayoutParams(1, ui.dp(20)));
        }
        detail.addView(group, ui.groupParams());
        if (footer != null) detail.addView(ui.footer(footer));
    }

    // ---- Appearance ----

    /** Appearance: light / dark previews and the Liquid Glass switch. */
    private void buildAppearance() {
        LinearLayout group = ui.group();
        LinearLayout options = new LinearLayout(this);
        options.setGravity(Gravity.CENTER);
        options.setPadding(0, ui.dp(20), 0, ui.dp(16));
        boolean dark = LunaTheme.isDark(this);
        options.addView(themeOption(false, !dark));
        View gap = new View(this);
        options.addView(gap, new LinearLayout.LayoutParams(ui.dp(56), 1));
        options.addView(themeOption(true, dark));
        group.addView(options);
        addGroup(getString(R.string.settings_appearance), group, null);

        LinearLayout glass = ui.group();
        ui.addRow(glass, ui.switchRow(0, 0, getString(R.string.settings_liquid_glass),
                LiquidGlass.isEnabled(this), on -> {
                    LiquidGlass.setEnabled(this, on);
                    markChanged();
                }), SettingsUi.inset(false));
        addGroup(null, glass, getString(LiquidGlass.isSupported()
                ? R.string.settings_liquid_glass_footer : R.string.settings_liquid_glass_unsupported));
    }

    /** A little phone preview, its name, and an iOS radio circle (filled when chosen). */
    private View themeOption(boolean dark, boolean chosen) {
        LinearLayout option = new LinearLayout(this);
        option.setOrientation(LinearLayout.VERTICAL);
        option.setGravity(Gravity.CENTER_HORIZONTAL);

        FrameLayout preview = new FrameLayout(this);
        GradientDrawable screen = new GradientDrawable();
        screen.setColor(dark ? 0xFF1C1C1E : 0xFFFFFFFF);
        screen.setCornerRadius(ui.dp(10));
        screen.setStroke(ui.dp(1), ui.separator);
        preview.setBackground(screen);
        LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.VERTICAL);
        bars.setPadding(ui.dp(10), ui.dp(14), ui.dp(10), 0);
        for (int index = 0; index < 4; index++) {
            View bar = new View(this);
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(dark ? 0xFF3A3A3C : 0xFFE5E5EA);
            fill.setCornerRadius(ui.dp(3));
            bar.setBackground(fill);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    index % 2 == 0 ? ViewGroup.LayoutParams.MATCH_PARENT : ui.dp(40), ui.dp(10));
            params.bottomMargin = ui.dp(8);
            bars.addView(bar, params);
        }
        preview.addView(bars);
        option.addView(preview, new LinearLayout.LayoutParams(ui.dp(84), ui.dp(150)));

        TextView name = ui.label(getString(dark ? R.string.settings_dark : R.string.settings_light), 15, ui.text, false);
        name.setPadding(0, ui.dp(10), 0, ui.dp(8));
        option.addView(name);

        ImageView radio = new ImageView(this);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        if (chosen) {
            circle.setColor(ui.accent);
            radio.setImageResource(R.drawable.ic_menu_check);
            radio.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            radio.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        } else {
            circle.setColor(Color.TRANSPARENT);
            circle.setStroke(ui.dp(1.5f), ui.secondary);
        }
        radio.setBackground(circle);
        option.addView(radio, new LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)));

        option.setContentDescription(name.getText());
        option.setOnClickListener(view -> {
            if (LunaTheme.isDark(this) == dark) return;
            LunaTheme.setDark(this, dark);
            markChanged();
            recreate(); // this screen switches theme right away too
        });
        return option;
    }

    // ---- Home Screen & Dock ----

    /** Home Screen and Dock: the reset layout action. */
    private void buildHomeScreen() {
        LinearLayout layout = ui.group();
        ui.addRow(layout, ui.actionRow(getString(R.string.settings_reset_layout), true, this::confirmReset),
                SettingsUi.inset(false));
        addGroup(null, layout, getString(R.string.settings_reset_layout_footer));
    }

    /** Asks before resetting the home screen layout, then resets it. */
    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_reset_confirm_title)
                .setMessage(R.string.settings_reset_layout_footer)
                .setNegativeButton(R.string.settings_cancel, null)
                .setPositiveButton(R.string.settings_reset_confirm, (dialog, which) -> {
                    new HomeLayoutStore(this).reset();
                    markChanged();
                })
                .show();
    }

    // ---- Wallpaper ----

    /** Wallpaper: current preview, choose / remove, and the recent wallpapers strip. */
    private void buildWallpaper() {
        WallpaperStore store = new WallpaperStore(this);
        LinearLayout previewGroup = ui.group();
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        ImageView preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable placeholder = new GradientDrawable();
        placeholder.setColor(getColor(R.color.home_background));
        placeholder.setCornerRadius(ui.dp(8));
        preview.setBackground(placeholder);
        preview.setClipToOutline(true);
        frame.addView(preview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(260)));
        if (store.hasWallpaper()) {
            store.load(bitmap -> {
                if (!isDestroyed()) preview.setImageBitmap(bitmap);
            });
        } else {
            TextView none = ui.label(getString(R.string.settings_no_wallpaper), 15, 0xFFFFFFFF, false);
            frame.addView(none, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        }
        previewGroup.addView(frame);
        addGroup(null, previewGroup, null);

        LinearLayout actions = ui.group();
        ui.addRow(actions, ui.actionRow(getString(R.string.settings_choose_wallpaper), false, this::pickWallpaper),
                SettingsUi.inset(false));
        if (store.hasWallpaper()) {
            ui.addRow(actions, ui.actionRow(getString(R.string.wallpaper_remove), true, () -> {
                store.clear();
                markChanged();
                select(WALLPAPER, false);
            }), SettingsUi.inset(false));
        }
        addGroup(null, actions, null);

        // Recently used wallpapers: tap one to use it again; hold one to forget it.
        LinearLayout recentGroup = ui.group();
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(this);
        strip.setPadding(ui.dp(16), ui.dp(16), ui.dp(4), ui.dp(16));
        scroller.addView(strip);
        recentGroup.addView(scroller);
        store.loadRecents(recents -> {
            if (isDestroyed() || section != WALLPAPER || recents.isEmpty()) return;
            for (WallpaperStore.Recent recent : recents) strip.addView(recentThumbnail(store, recent));
            int index = detail.indexOfChild(recentGroup);
            if (index < 0) addGroup(getString(R.string.settings_recent_wallpapers), recentGroup, null);
        });
    }

    /** A rounded thumbnail; the wallpaper in use has a blue outline. */
    private View recentThumbnail(WallpaperStore store, WallpaperStore.Recent recent) {
        FrameLayout frame = new FrameLayout(this);
        int border = ui.dp(3);
        frame.setPadding(border, border, border, border);
        GradientDrawable outline = new GradientDrawable();
        outline.setCornerRadius(ui.dp(11));
        outline.setColor(Color.TRANSPARENT);
        if (recent.current) outline.setStroke(border, ui.accent);
        frame.setBackground(outline);

        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImageBitmap(recent.thumbnail);
        GradientDrawable corners = new GradientDrawable();
        corners.setCornerRadius(ui.dp(8));
        corners.setColor(getColor(R.color.home_background));
        image.setBackground(corners);
        image.setClipToOutline(true);
        frame.addView(image, new FrameLayout.LayoutParams(ui.dp(160), ui.dp(96)));

        frame.setContentDescription(getString(R.string.settings_wallpaper));
        frame.setOnClickListener(view -> {
            if (recent.current) return;
            store.useRecent(recent.file, () -> {
                markChanged();
                if (!isDestroyed() && section == WALLPAPER) select(WALLPAPER, false);
            });
        });
        frame.setOnLongClickListener(view -> {
            new IosContextMenu(this, view)
                    .addItem(R.drawable.ic_menu_uninstall, R.string.settings_remove_recent, true,
                            () -> store.removeRecent(recent.file, () -> {
                                if (!isDestroyed() && section == WALLPAPER) select(WALLPAPER, false);
                            }))
                    .show();
            return true;
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginEnd(ui.dp(12));
        frame.setLayoutParams(params);
        return frame;
    }

    /** Opens the photo picker for a new wallpaper. */
    @SuppressWarnings("deprecation") // Plain Activity has no ActivityResult API.
    private void pickWallpaper() {
        try {
            startActivityForResult(WallpaperController.createPickerIntent(), REQUEST_PICK_WALLPAPER);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.wallpaper_error, Toast.LENGTH_SHORT).show();
        }
    }

    /** Imports the picked photo as the new wallpaper. */
    @SuppressWarnings("deprecation")
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_LINK_SCAN) {
            String text = data == null ? null : data.getStringExtra(ScanActivity.EXTRA_TEXT);
            LinkInvite invite = resultCode != RESULT_OK || text == null ? null : LinkInvite.parse(text);
            if (invite != null) confirmLink(invite);
            return;
        }
        if (requestCode != REQUEST_PICK_WALLPAPER) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (resultCode != RESULT_OK || uri == null) return;
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int width = Math.max(metrics.widthPixels, metrics.heightPixels);
        int height = Math.min(metrics.widthPixels, metrics.heightPixels);
        new WallpaperStore(this).importImage(uri, width, height, wallpaper -> {
            if (isDestroyed()) return;
            if (wallpaper == null) {
                Toast.makeText(this, R.string.wallpaper_error, Toast.LENGTH_SHORT).show();
                return;
            }
            markChanged();
            if (section == WALLPAPER) select(WALLPAPER, false);
        });
    }

    // ---- Control Center ----

    /** Control Center: whether it is available (root) and how to open it. */
    private void buildControlCenter() {
        LinearLayout group = ui.group();
        String status = getString(ControlCenterController.isAvailable()
                ? R.string.settings_cc_available : R.string.settings_cc_requires_root);
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_status), status, null), SettingsUi.inset(false));
        addGroup(null, group, getString(R.string.settings_cc_footer));
    }

    // ---- AssistiveTouch ----

    /** AssistiveTouch: the floating button's switch. */
    private void buildAssistiveTouch() {
        LinearLayout group = ui.group();
        ui.addRow(group, ui.switchRow(0, 0, getString(R.string.assistive_touch),
                AssistiveTouchService.isButtonOn(this),
                on -> AssistiveTouchService.setButtonOn(this, on)), SettingsUi.inset(false));
        addGroup(null, group, getString(R.string.settings_assistive_footer));
    }

    // ---- Dynamic Island ----

    /** Dynamic Island: main switch, what it shows, and notification access. */
    private void buildDynamicIsland() {
        float inset = SettingsUi.inset(false);
        LinearLayout main = ui.group();
        ui.addRow(main, ui.switchRow(0, 0, getString(R.string.dynamic_island),
                DynamicIsland.isEnabled(this) && AssistiveTouchService.isEnabled(this), on -> {
                    DynamicIsland.setEnabled(this, on);
                    AssistiveTouchService.sync(this);
                }), inset);
        addGroup(null, main, getString(R.string.settings_island_footer));

        LinearLayout interruptions = ui.group();
        boolean headsUpDisabled = Settings.Global.getInt(getContentResolver(),
                "heads_up_notifications_enabled", 1) == 0;
        ui.addRow(interruptions, ui.switchRow(0, 0,
                getString(R.string.settings_island_disable_heads_up), headsUpDisabled,
                this::setHeadsUpNotificationsDisabled), inset);
        addGroup(null, interruptions, getString(R.string.settings_island_heads_up_footer));

        LinearLayout shows = ui.group();
        addIslandSwitch(shows, R.string.settings_island_media, DynamicIsland.KEY_MEDIA);
        addIslandSwitch(shows, R.string.settings_island_charging, DynamicIsland.KEY_CHARGING);
        addIslandSwitch(shows, R.string.airpods, DynamicIsland.KEY_AIRPODS);
        addIslandSwitch(shows, R.string.settings_island_notifications, DynamicIsland.KEY_NOTIFICATIONS);
        addGroup(getString(R.string.settings_island_show), shows, null);

        LinearLayout access = ui.group();
        boolean granted = MediaListenerService.hasAccess(this);
        ui.addRow(access, ui.row(0, 0, getString(R.string.settings_notification_access),
                getString(granted ? R.string.control_on : R.string.control_off), granted ? null
                        : () -> MediaListenerService.requestAccess(this, () -> {
                            if (!isDestroyed() && section == DYNAMIC_ISLAND) select(DYNAMIC_ISLAND, false);
                        })), inset);
        addGroup(null, access, getString(R.string.settings_notification_access_footer));
    }

    /** Standby mode trigger and appearance options. */
    private void buildStandbyMode() {
        LinearLayout enabled = ui.group();
        ui.addRow(enabled, ui.switchRow(0, 0, getString(R.string.settings_standby_enable),
                StandbyMode.isEnabled(this), on -> {
                    StandbyMode.setEnabled(this, on);
                    AssistiveTouchService.sync(this);
                    markChanged();
                }), SettingsUi.inset(false));
        addGroup(null, enabled, getString(R.string.settings_standby_footer));

        android.content.SharedPreferences prefs = StandbyMode.prefs(this);
        LinearLayout appearance = ui.group();
        ui.addRow(appearance, ui.switchRow(0, 0, getString(R.string.settings_standby_date),
                prefs.getBoolean(StandbyMode.KEY_SHOW_DATE, true), on -> saveStandbyOption(
                        StandbyMode.KEY_SHOW_DATE, on)), SettingsUi.inset(true));
        ui.addRow(appearance, ui.switchRow(0, 0, getString(R.string.settings_standby_battery),
                prefs.getBoolean(StandbyMode.KEY_SHOW_BATTERY, true), on -> saveStandbyOption(
                        StandbyMode.KEY_SHOW_BATTERY, on)), SettingsUi.inset(true));
        ui.addRow(appearance, ui.switchRow(0, 0, getString(R.string.settings_standby_large_clock),
                prefs.getBoolean(StandbyMode.KEY_LARGE_CLOCK, true), on -> saveStandbyOption(
                        StandbyMode.KEY_LARGE_CLOCK, on)), SettingsUi.inset(false));
        addGroup(getString(R.string.settings_standby_appearance), appearance, null);

        String[] colors = {
                getString(R.string.settings_standby_color_amber),
                getString(R.string.settings_standby_color_blue),
                getString(R.string.settings_standby_color_red),
                getString(R.string.settings_standby_color_purple),
                getString(R.string.settings_standby_color_white),
        };
        int selected = prefs.getInt(StandbyMode.KEY_CLOCK_COLOR, 0);
        LinearLayout colorGroup = ui.group();
        ui.addRow(colorGroup, ui.actionRow(getString(R.string.settings_standby_clock_color)
                        + ": " + colors[Math.max(0, Math.min(colors.length - 1, selected))], false, () -> {
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.settings_standby_clock_color)
                            .setSingleChoiceItems(colors, StandbyMode.prefs(this).getInt(
                                    StandbyMode.KEY_CLOCK_COLOR, 0), (dialog, which) -> {
                                StandbyMode.prefs(this).edit().putInt(
                                        StandbyMode.KEY_CLOCK_COLOR, which).apply();
                                AssistiveTouchService.sync(this);
                                markChanged();
                                dialog.dismiss();
                                if (section == STANDBY_MODE) select(STANDBY_MODE, false);
                            }).setNegativeButton(R.string.settings_cancel, null).show();
                }), SettingsUi.inset(false));
        addGroup(getString(R.string.settings_standby_customization), colorGroup, null);
    }

    /** Saves one standby appearance option and refreshes its running overlay. */
    private void saveStandbyOption(String key, boolean value) {
        StandbyMode.prefs(this).edit().putBoolean(key, value).apply();
        AssistiveTouchService.sync(this);
        markChanged();
    }

    /** Runs the system heads-up notification setting through root or an authorized Shizuku shell. */
    private void setHeadsUpNotificationsDisabled(boolean disabled) {
        Runnable write = () -> RootShell.run(
                "settings put global heads_up_notifications_enabled " + (disabled ? "0" : "1"),
                (success, output) -> {
                    if (!success) {
                        Toast.makeText(this, R.string.settings_island_heads_up_failed,
                                Toast.LENGTH_LONG).show();
                    }
                    if (!isFinishing() && section == DYNAMIC_ISLAND) select(DYNAMIC_ISLAND, false);
                });
        if (RootShell.isSuInstalled()) {
            write.run();
            return;
        }
        ShizukuShell.requestPermission(granted -> {
            if (granted) {
                write.run();
            } else {
                Toast.makeText(this, R.string.settings_island_heads_up_requires_privilege,
                        Toast.LENGTH_LONG).show();
                if (!isFinishing() && section == DYNAMIC_ISLAND) select(DYNAMIC_ISLAND, false);
            }
        });
    }

    /** One Dynamic Island content switch (now playing, charging or notifications). */
    private void addIslandSwitch(LinearLayout group, int titleRes, String key) {
        ui.addRow(group, ui.switchRow(0, 0, getString(titleRes), DynamicIsland.shows(this, key),
                on -> DynamicIsland.setShows(this, key, on)), SettingsUi.inset(false));
    }

    // ---- Default Home App ----

    /** Default Home App: the current home app and a shortcut to change it. */
    private void buildDefaultHome() {
        LinearLayout group = ui.group();
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_current_home), currentHomeLabel(), null),
                SettingsUi.inset(false));
        ui.addRow(group, ui.actionRow(getString(R.string.settings_choose_home), false, () -> {
            try {
                startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
            } catch (ActivityNotFoundException e) {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            }
        }), SettingsUi.inset(false));
        addGroup(null, group, getString(R.string.settings_default_home_footer));
    }

    /** The name of the current default home app, or a dash if none is chosen. */
    private String currentHomeLabel() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo info = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        if (info == null || info.activityInfo == null) return "—";
        if ("android".equals(info.activityInfo.packageName)) return "—"; // no default chosen yet
        return info.loadLabel(getPackageManager()).toString();
    }

    // ---- Apple devices ----

    /** Apple devices: AirPods and the AirPlay receiver, and the permissions they still need. */
    private void buildApple() {
        float inset = SettingsUi.inset(false);
        List<String> missing = missingApplePermissions();
        if (!missing.isEmpty()) {
            LinearLayout access = ui.group();
            ui.addRow(access, ui.actionRow(getString(R.string.settings_apple_allow), false,
                    () -> requestPermissions(missing.toArray(new String[0]), REQUEST_APPLE_PERMISSIONS)), inset);
            addGroup(null, access, getString(R.string.settings_apple_allow_footer));
        }

        LinearLayout airPods = ui.group();
        addAppleSwitch(airPods, R.string.settings_airpods_battery, ApplePrefs.AIRPODS, () -> AirPods.sync(this));
        addAppleSwitch(airPods, R.string.settings_airpods_ear, ApplePrefs.EAR_DETECTION, () -> { });
        addGroup(getString(R.string.airpods), airPods, getString(R.string.settings_airpods_footer));

        LinearLayout airPlay = ui.group();
        addAppleSwitch(airPlay, R.string.settings_airplay, ApplePrefs.AIRPLAY, () -> {
            if (AirPlayService.needsPermission(this)) select(APPLE, false); // shows the row that asks for it
            AirPlayService.sync(this);
        });
        ui.addRow(airPlay, ui.row(0, 0, getString(R.string.settings_airplay_name), ApplePrefs.airPlayName(this),
                this::editAirPlayName), inset);
        addAppleSwitch(airPlay, R.string.settings_airplay_code, ApplePrefs.AIRPLAY_CODE, this::restartAirPlay);
        addGroup(getString(R.string.settings_airplay_header), airPlay, getString(R.string.settings_airplay_footer));
    }

    /** The AirPlay server reads its name and whether to ask for a code only when it starts. */
    private void restartAirPlay() {
        stopService(new Intent(this, AirPlayService.class));
        AirPlayService.sync(this);
    }

    /** Asks for the name senders show in Screen Mirroring. */
    private void editAirPlayName() {
        EditText input = new EditText(this);
        input.setText(ApplePrefs.airPlayName(this));
        input.setSelectAllOnFocus(true);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        frame.addView(input);
        new AlertDialog.Builder(this)
                .setTitle(R.string.settings_airplay_name)
                .setMessage(R.string.settings_airplay_name_help)
                .setView(frame)
                .setPositiveButton(R.string.settings_save, (dialog, which) -> {
                    ApplePrefs.setAirPlayName(this, input.getText().toString());
                    restartAirPlay();
                    select(APPLE, false);
                })
                .setNegativeButton(R.string.settings_cancel, null).show();
    }

    /** One switch of the Apple section; applies it right away. */
    private void addAppleSwitch(LinearLayout group, int titleRes, String key, Runnable apply) {
        ui.addRow(group, ui.switchRow(0, 0, getString(titleRes), ApplePrefs.isOn(this, key), on -> {
            ApplePrefs.set(this, key, on);
            apply.run();
        }), SettingsUi.inset(false));
    }

    /** What the switched-on Apple features need and don't have yet. */
    private List<String> missingApplePermissions() {
        List<String> needed = new ArrayList<>();
        if (ApplePrefs.isOn(this, ApplePrefs.AIRPODS)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
                needed.add(Manifest.permission.BLUETOOTH_SCAN);
            } else {
                needed.add(Manifest.permission.ACCESS_FINE_LOCATION); // older Android: for Bluetooth scans
            }
        }
        if (ApplePrefs.isOn(this, ApplePrefs.AIRPLAY)) {
            if (AirPlayService.needsPermission(this)) needed.add(Manifest.permission.ACCESS_LOCAL_NETWORK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        needed.removeIf(permission -> checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED);
        return needed;
    }

    /** Starts what was waiting for a permission. */
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_LINK_PERMISSION) {
            LunaLink.sync(this);
            if (section == LINK) select(LINK, false);
        }
        if (requestCode != REQUEST_APPLE_PERMISSIONS) return;
        AirPods.sync(this);
        AirPlayService.sync(this);
        if (section == APPLE) select(APPLE, false);
    }

    // ---- LunaBoard ----

    /** Whether LunaBoard was the current keyboard when its page was built. */
    private boolean boardSelected;

    /** LunaBoard: turning the keyboard on, a field to try it, and its languages and options. */
    private void buildBoard() {
        float inset = SettingsUi.inset(false);
        BoardPrefs prefs = new BoardPrefs(this);
        boardSelected = LunaBoardModule.isSelected(this);
        LinearLayout setup = ui.group();
        ui.addRow(setup, ui.row(0, 0, getString(R.string.settings_board_enable),
                getString(LunaBoardModule.isEnabled(this) ? R.string.control_on : R.string.control_off),
                () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))), inset);
        ui.addRow(setup, ui.row(0, 0, getString(R.string.settings_board_select),
                getString(boardSelected ? R.string.settings_board_selected : R.string.settings_board_not_selected),
                () -> getSystemService(InputMethodManager.class).showInputMethodPicker()), inset);
        addGroup(null, setup, getString(R.string.settings_board_footer));

        LinearLayout trial = ui.group();
        EditText field = new EditText(this);
        field.setHint(R.string.settings_board_try_hint);
        field.setBackground(null);
        field.setTextSize(17);
        field.setTextColor(ui.text);
        field.setHintTextColor(ui.secondary);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        ui.addRow(trial, field, inset);
        addGroup(getString(R.string.settings_board_try), trial, null);

        LinearLayout languages = ui.group();
        for (Language language : Language.all()) {
            String name = language.name.equals(language.englishName)
                    ? language.name : language.name + "  ·  " + language.englishName;
            ui.addRow(languages, ui.switchRow(0, 0, name, prefs.languages().contains(language), on -> {
                if (!prefs.setLanguageOn(language, on)) select(BOARD, false); // the last one stays on
            }), inset);
        }
        addGroup(getString(R.string.settings_board_languages), languages, getString(R.string.settings_board_languages_footer));

        LinearLayout typing = ui.group();
        addBoardSwitch(typing, prefs, R.string.settings_board_capitalize, BoardPrefs.AUTO_CAPITALIZE);
        addBoardSwitch(typing, prefs, R.string.settings_board_correct, BoardPrefs.AUTO_CORRECT);
        addBoardSwitch(typing, prefs, R.string.settings_board_predictive, BoardPrefs.PREDICTIVE);
        addBoardSwitch(typing, prefs, R.string.settings_board_double_space, BoardPrefs.DOUBLE_SPACE);
        addBoardSwitch(typing, prefs, R.string.settings_board_flicks, BoardPrefs.FLICKS);
        addGroup(getString(R.string.settings_board_typing), typing, getString(R.string.settings_board_typing_footer));

        LinearLayout feedback = ui.group();
        addBoardSwitch(feedback, prefs, R.string.settings_board_sound, BoardPrefs.SOUND);
        addBoardSwitch(feedback, prefs, R.string.settings_board_haptics, BoardPrefs.HAPTICS);
        addGroup(getString(R.string.settings_board_feedback), feedback, null);

        LinearLayout appearance = ui.group();
        int[] themes = { R.string.settings_board_automatic, R.string.settings_light, R.string.settings_dark };
        for (int theme = 0; theme < themes.length; theme++) { // in the order of BoardPrefs.THEME_*
            int chosen = theme;
            ui.addRow(appearance, ui.checkRow(getString(themes[theme]), prefs.theme() == theme, () -> {
                prefs.setTheme(chosen);
                select(BOARD, false);
            }), inset);
        }
        addGroup(getString(R.string.settings_appearance), appearance, null);
    }

    /** One of LunaBoard's switches; the keyboard reads it the next time it opens. */
    private void addBoardSwitch(LinearLayout group, BoardPrefs prefs, int titleRes, String key) {
        ui.addRow(group, ui.switchRow(0, 0, getString(titleRes), prefs.isOn(key), on -> prefs.set(key, on)),
                SettingsUi.inset(false));
    }

    // ---- LunaLink ----

    /** The dialog with this device's code, and the code itself. */
    private AlertDialog linkCodeDialog;
    private LinkInvite linkInvite;

    /** LunaLink: the switch, ways to link a device, and the linked devices. */
    private void buildLink() {
        float inset = SettingsUi.inset(false);
        LinearLayout main = ui.group();
        ui.addRow(main, ui.switchRow(0, 0, getString(R.string.settings_link), LunaLink.isOn(this), on -> {
            LunaLink.setOn(this, on);
            select(LINK, false);
        }), inset);
        boolean needsPermission = LunaLink.isOn(this) && LunaLink.needsPermission(this);
        if (needsPermission) {
            ui.addRow(main, ui.actionRow(getString(R.string.settings_apple_allow), false, () -> requestPermissions(
                    new String[] { Manifest.permission.ACCESS_LOCAL_NETWORK }, REQUEST_LINK_PERMISSION)), inset);
        }
        addGroup(null, main, getString(needsPermission ? R.string.settings_link_permission_footer : R.string.settings_link_footer));
        LunaLink.listener = this::refreshLink;
        if (!LunaLink.isOn(this) || !LunaLink.isRunning()) { // the listener comes back here once it runs
            LunaLink.stopSearch();
            return;
        }

        LunaLink.startSearch(this);
        List<Peer> peers = LunaLink.peers();
        if (!peers.isEmpty()) {
            LinearLayout linked = ui.group();
            for (Peer peer : peers) {
                ui.addRow(linked, ui.row(0, 0, peer.getName(), getString(linkStateText(LunaLink.state(peer))),
                        () -> showLinkedDevice(peer)), inset);
            }
            addGroup(getString(R.string.settings_link_linked), linked, null);
        }

        LinearLayout add = ui.group();
        ui.addRow(add, ui.actionRow(getString(R.string.settings_link_show_code), false, this::showLinkCode), inset);
        ui.addRow(add, ui.actionRow(getString(R.string.settings_link_scan), false,
                () -> startActivityForResult(new Intent(this, ScanActivity.class), REQUEST_LINK_SCAN)), inset);
        addGroup(getString(R.string.settings_link_add), add, getString(R.string.settings_link_add_footer));

        LinearLayout nearby = ui.group();
        for (LunaLink.Nearby device : LunaLink.nearby()) {
            ui.addRow(nearby, ui.row(0, 0, device.name, null, () -> typeLinkCode(device)), inset);
        }
        if (nearby.getChildCount() == 0) {
            ui.addRow(nearby, ui.row(0, 0, getString(R.string.settings_link_searching), null, null), inset);
        }
        addGroup(getString(R.string.settings_link_nearby), nearby, getString(R.string.settings_link_nearby_footer));
        if (!linkChecked) {
            linkChecked = true;
            LunaLink.checkPeers();
        }
    }

    /** Whether the linked devices were asked since the page opened. */
    private boolean linkChecked;

    /** Something changed in LunaLink while its page is open. */
    private void refreshLink() {
        if (isFinishing() || section != LINK) return;
        if (linkCodeDialog != null && !LunaLink.isOffered(linkInvite)) linkCodeDialog.dismiss();
        select(LINK, false);
    }

    private void stopLink() {
        LunaLink.listener = null;
        LunaLink.stopSearch();
        linkChecked = false;
        if (linkCodeDialog != null) linkCodeDialog.dismiss();
    }

    private static int linkStateText(LunaLink.State state) {
        switch (state) {
            case CONNECTED: return R.string.settings_link_connected;
            case UNREACHABLE: return R.string.settings_link_unreachable;
            case UNLINKED: return R.string.settings_link_unlinked;
            default: return R.string.settings_link_checking;
        }
    }

    /** Shows a new one-time code, as a QR code and as text, until it's used, expires or is closed. */
    private void showLinkCode() {
        LinkInvite invite = LunaLink.showCode();
        if (invite == null) return;
        linkInvite = invite;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(ui.dp(24), ui.dp(20), ui.dp(24), 0);
        if (!invite.getAddresses().isEmpty()) {
            ImageView qr = new ImageView(this);
            BitmapDrawable picture = new BitmapDrawable(getResources(), QrCodes.picture(invite.toString()));
            picture.setFilterBitmap(false); // sharp squares
            qr.setImageDrawable(picture);
            qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
            qr.setContentDescription(getString(R.string.settings_link_qr));
            content.addView(qr, new LinearLayout.LayoutParams(ui.dp(220), ui.dp(220)));
        }
        TextView code = ui.label(LunaLink.forDisplay(invite.getCode()), 28, ui.text, true);
        code.setGravity(Gravity.CENTER);
        code.setPadding(0, ui.dp(14), 0, ui.dp(10));
        content.addView(code);
        TextView help = ui.label(getString(R.string.settings_link_code_help), 13, ui.secondary, false);
        help.setGravity(Gravity.CENTER);
        content.addView(help);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        Runnable expire = this::refreshLink;
        linkCodeDialog = new AlertDialog.Builder(this).setView(scroll)
                .setNegativeButton(R.string.settings_cancel, null).create();
        linkCodeDialog.setOnDismissListener(dialog -> {
            detail.removeCallbacks(expire);
            linkCodeDialog = null;
            LunaLink.cancelCode();
        });
        linkCodeDialog.show();
        detail.postDelayed(expire, LinkNode.OFFER_MILLIS + 500);
    }

    /** Asks for the code that a device nearby shows. */
    private void typeLinkCode(LunaLink.Nearby device) {
        EditText input = new EditText(this);
        input.setHint(R.string.settings_link_code_hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        FrameLayout frame = new FrameLayout(this);
        frame.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), 0);
        frame.addView(input);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.settings_link_with, device.name))
                .setMessage(R.string.settings_link_type_help)
                .setView(frame)
                .setPositiveButton(R.string.settings_link_action, (dialog, which) ->
                        LunaLink.link(device, input.getText().toString(), this::showLinkResult))
                .setNegativeButton(R.string.settings_cancel, null).show();
    }

    /** Says why linking failed; LunaLink itself announces a new link. */
    private void showLinkResult(LinkResult result) {
        if (result == LinkResult.OK) return;
        int text;
        switch (result) {
            case WRONG_CODE: text = R.string.settings_link_wrong_code; break;
            case NO_CODE: text = R.string.settings_link_no_code; break;
            case UNREACHABLE: text = R.string.settings_link_not_reached; break;
            default: text = R.string.settings_link_failed; break;
        }
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    /** What can be done with a linked device. */
    private void showLinkedDevice(Peer peer) {
        new AlertDialog.Builder(this)
                .setTitle(peer.getName())
                .setMessage(linkStateText(LunaLink.state(peer)))
                .setPositiveButton(R.string.settings_link_hello, (dialog, which) -> LunaLink.sayHello(peer, result ->
                        Toast.makeText(this, result == LinkResult.OK ? R.string.settings_link_hello_sent
                                : R.string.settings_link_not_reached, Toast.LENGTH_LONG).show()))
                .setNegativeButton(R.string.settings_link_unlink, (dialog, which) -> LunaLink.unlink(peer))
                .setNeutralButton(R.string.settings_cancel, null).show();
    }

    /** A scanned code links only after a question: it can come from anyone. */
    private void confirmLink(LinkInvite invite) {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.settings_link_with, invite.getName()))
                .setMessage(R.string.settings_link_confirm)
                .setPositiveButton(R.string.settings_link_action,
                        (dialog, which) -> LunaLink.link(invite, this::showLinkResult))
                .setNegativeButton(R.string.settings_cancel, null).show();
    }

    // ---- Luna modules ----

    /** The modules, each with what it still needs. */
    private void buildModules() {
        float inset = SettingsUi.inset(false);
        LinearLayout group = ui.group();
        for (LunaModuleApi module : LunaModules.start(this)) {
            ui.addRow(group, ui.row(0, 0, module.getModuleName(), getString(statusText(module.status())), null), inset);
        }
        addGroup(getString(R.string.settings_modules), group, getString(R.string.settings_modules_footer));
    }

    /** What to show for a module's status. */
    private static int statusText(ModuleStatus status) {
        if (status instanceof ModuleStatus.PermissionRequired) return R.string.settings_module_permission;
        return status instanceof ModuleStatus.Available ? R.string.settings_module_ready : R.string.settings_module_unavailable;
    }

    // ---- About ----

    /** About: Luna version, Android version, device model and font. */
    private void buildAbout() {
        LinearLayout group = ui.group();
        String version = "—";
        String built = "—";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName;
            // The version code is the build time in minutes (mainapp/build.gradle).
            built = DateUtils.formatDateTime(this, info.versionCode * DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR | DateUtils.FORMAT_SHOW_TIME);
        } catch (PackageManager.NameNotFoundException ignored) { }
        float inset = SettingsUi.inset(false);
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_name), getString(R.string.app_name), null), inset);
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_version), version, null), inset);
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_built), built, null), inset);
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_android), Build.VERSION.RELEASE, null), inset);
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_model), Build.MODEL, null), inset);
        ui.addRow(group, ui.row(0, 0, getString(R.string.settings_font), getString(R.string.settings_font_value), null), inset);
        addGroup(null, group, null);
    }
}
