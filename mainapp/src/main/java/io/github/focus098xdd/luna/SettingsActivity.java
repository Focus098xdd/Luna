package io.github.focus098xdd.luna;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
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
import com.example.luna.feature.board.LunaBoardModule;
import com.example.luna.feature.key.Gesture;
import com.example.luna.feature.key.LunaKeyService;

import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.apps.LauncherAppRepository;
import io.github.focus098xdd.luna.controlcenter.ControlCenterController;
import io.github.focus098xdd.luna.glass.LiquidGlass;
import io.github.focus098xdd.luna.home.HomeLayoutStore;
import io.github.focus098xdd.luna.keys.KeyAction;
import io.github.focus098xdd.luna.keys.PowerHold;
import io.github.focus098xdd.luna.overlay.DynamicIsland;
import io.github.focus098xdd.luna.overlay.StandbyMode;
import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.system.RootShell;
import io.github.focus098xdd.luna.system.ShizukuShell;
import io.github.focus098xdd.luna.system.Updater;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.IosContextMenu;
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.ui.LunaTheme;
import io.github.focus098xdd.luna.wallpaper.WallpaperController;
import io.github.focus098xdd.luna.wallpaper.WallpaperStore;
import io.github.focus098xdd.lunaboard.keyboard.Language;
import io.github.focus098xdd.lunaboard.settings.BoardPrefs;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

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
    private static final int BOARD = 12;
    private static final int HIDE_APPS = 13;
    private static final int KEYS = 14;
    /** The manifest alias behind the keyboard's settings button in Android. */
    /** Opens the page of LunaKeyService. */
    public static final String EXTRA_KEYS = "keys";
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

    @Override protected void onDestroy() {
        if (isFinishing()) Updater.listener = null; // it holds this screen
        super.onDestroy();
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
        if (state != null) section = state.getInt(STATE_SECTION, APPEARANCE);
        boolean toBoard = state == null && getComponentName().getClassName().equals(BOARD_ALIAS);
        boolean toKeys = state == null && getIntent().getBooleanExtra(EXTRA_KEYS, false);
        if (toBoard) section = BOARD;
        if (toKeys) section = KEYS;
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
        if (phone && !toBoard && !toKeys) showSections(); // a phone starts on the list of sections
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
                || ((section == BOARD || section == KEYS) && (!phone || detailShown))) {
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

    /** Android's list of accessibility services: Luna's is added to it a moment after a switch asks for that. */
    private final ContentObserver accessibility = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) {
            if (section == KEYS && (!phone || detailShown)) select(KEYS, false);
        }
    };

    @Override protected void onStart() {
        super.onStart();
        getContentResolver().registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, accessibility);
    }

    @Override protected void onStop() {
        super.onStop();
        getContentResolver().unregisterContentObserver(accessibility);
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
                new int[] { APPEARANCE, HOME_SCREEN, HIDE_APPS, WALLPAPER });
        addSidebarGroup(column,
                new int[] { CONTROL_CENTER, DYNAMIC_ISLAND, ASSISTIVE_TOUCH, KEYS, STANDBY_MODE });
        addSidebarGroup(column,
                new int[] { BOARD, APPLE, MODULES });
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
            case BOARD: return R.string.settings_board;
            case HIDE_APPS: return R.string.settings_hide_apps;
            case KEYS: return R.string.settings_keys;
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
            case BOARD: return R.drawable.ic_settings_keyboard;
            case HIDE_APPS: return R.drawable.ic_settings_hide;
            case KEYS: return R.drawable.ic_settings_buttons;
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
            case BOARD: return GRAY;
            case HIDE_APPS: return DARK_GRAY;
            case KEYS: return INDIGO;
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
            case BOARD: buildBoard(); break;
            case HIDE_APPS: buildHideApps(); break;
            case KEYS: buildKeys(); break;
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
        new IosDialog(this)
                .title(getString(R.string.settings_reset_confirm_title))
                .message(R.string.settings_reset_layout_footer)
                .cancel()
                .button(R.string.settings_reset_confirm, IosDialog.Style.DESTRUCTIVE, () -> {
                    new HomeLayoutStore(this).reset();
                    markChanged();
                }).show();
    }

    // ---- Hide Apps ----

    /** Hide Apps: a switch for every app; the home screen compares its apps when it comes back. */
    private void buildHideApps() {
        LauncherAppRepository repository = new LauncherAppRepository(this);
        Set<String> hidden = repository.hiddenApps();
        LinearLayout group = ui.group();
        List<LauncherApp> apps = repository.getInstalledApps();
        // Hiding Luna Settings would hide the way back.
        apps.removeIf(app -> app.activityInfo.name.equals(SettingsActivity.class.getName()));
        List<ImageView> icons = new ArrayList<>();
        for (LauncherApp app : apps) {
            LinearLayout row = (LinearLayout) ui.switchRow(0, 0, app.label, hidden.contains(app.key()),
                    on -> repository.setHidden(app, on));
            ImageView icon = new ImageView(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(29), ui.dp(29));
            params.setMarginEnd(ui.dp(12));
            row.addView(icon, 0, params);
            icons.add(icon);
            ui.addRow(group, row, SettingsUi.inset(true));
        }
        addGroup(null, group, getString(R.string.settings_hide_apps_footer));
        new Thread(() -> { // a hundred icons take a moment
            for (int i = 0; i < apps.size() && !isDestroyed(); i++) {
                Drawable picture = repository.loadIcon(apps.get(i));
                ImageView icon = icons.get(i);
                runOnUiThread(() -> icon.setImageDrawable(picture));
            }
        }, "app-icons").start();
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
        if (requestCode != REQUEST_PICK_WALLPAPER) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (resultCode != RESULT_OK || uri == null) return;
        new WallpaperStore(this).importImage(uri, wallpaper -> {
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

        LinearLayout place = ui.group();
        int side = DynamicIsland.maxX(this);
        addIslandSlider(place, R.string.settings_island_size, DynamicIsland.KEY_SIZE, 70, 150, 100, "%d%%");
        addIslandSlider(place, R.string.settings_island_x, DynamicIsland.KEY_X, -side, side, 0, "%+d");
        addIslandSlider(place, R.string.settings_island_y, DynamicIsland.KEY_Y, -20, 100, 0, "%+d");
        ui.addRow(place, ui.actionRow(getString(R.string.settings_island_reset), false, () -> {
            DynamicIsland.prefs(this).edit().remove(DynamicIsland.KEY_SIZE).remove(DynamicIsland.KEY_X)
                    .remove(DynamicIsland.KEY_Y).apply();
            select(DYNAMIC_ISLAND, false);
        }), inset);
        addGroup(getString(R.string.settings_island_place), place, getString(R.string.settings_island_place_footer));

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
        addIslandSwitch(shows, R.string.settings_island_calls, DynamicIsland.KEY_CALLS);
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

    /** One number of the island's size or place; the island follows the finger. */
    private void addIslandSlider(LinearLayout group, int title, String key, int min, int max, int usual, String format) {
        SharedPreferences prefs = DynamicIsland.prefs(this);
        ui.addRow(group, ui.sliderRow(getString(title), min, max, prefs.getInt(key, usual),
                value -> value == 0 ? "0" : String.format(Locale.getDefault(), format, value),
                value -> prefs.edit().putInt(key, value).apply()), SettingsUi.inset(false));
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
                    IosDialog dialog = new IosDialog(this);
                    LinearLayout choices = ui.group();
                    for (int i = 0; i < colors.length; i++) {
                        int color = i;
                        ui.addRow(choices, ui.checkRow(colors[i], i == selected, () -> {
                            dialog.dismiss();
                            StandbyMode.prefs(this).edit().putInt(StandbyMode.KEY_CLOCK_COLOR, color).apply();
                            AssistiveTouchService.sync(this);
                            markChanged();
                            if (section == STANDBY_MODE) select(STANDBY_MODE, false);
                        }), SettingsUi.inset(false));
                    }
                    dialog.title(getString(R.string.settings_standby_clock_color)).view(choices).cancel().show();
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
        IosDialog dialog = new IosDialog(this);
        dialog.title(getString(R.string.settings_airplay_name))
                .message(R.string.settings_airplay_name_help)
                .input(null, ApplePrefs.airPlayName(this), InputType.TYPE_TEXT_FLAG_CAP_WORDS)
                .cancel()
                .button(R.string.settings_save, IosDialog.Style.STRONG, () -> {
                    ApplePrefs.setAirPlayName(this, dialog.text());
                    restartAirPlay();
                    select(APPLE, false);
                }).show();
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

    // ---- LunaKeyService ----

    /** LunaKeyService: its switch, and for each button what pressing and holding it does. */
    private void buildKeys() {
        boolean on = LunaKeyService.isOn(this) && AssistiveTouchService.isEnabled(this);
        LinearLayout main = ui.group();
        ui.addRow(main, ui.switchRow(0, 0, getString(R.string.settings_keys), on, wanted -> {
            LunaKeyService.setOn(this, wanted);
            AssistiveTouchService.sync(this);
            select(KEYS, false);
        }), SettingsUi.inset(false));
        addGroup(null, main, getString(R.string.settings_keys_footer));
        if (!LunaKeyService.isOn(this)) return;

        LinearLayout camera = ui.group();
        if (PowerHold.isAvailable()) {
            ui.addRow(camera, needsShell()
                    ? ui.row(0, 0, getString(R.string.settings_keys_shutter), getString(R.string.settings_keys_needs_shell), askForShell())
                    : ui.switchRow(0, 0, getString(R.string.settings_keys_shutter), LunaKeyService.isShutter(this),
                            wanted -> LunaKeyService.setShutter(this, wanted)), SettingsUi.inset(false));
        } else {
            ui.addRow(camera, ui.row(0, 0, getString(R.string.settings_keys_shutter), getString(R.string.settings_keys_needs_android), null), SettingsUi.inset(false));
        }
        addGroup(getString(R.string.camera_app), camera, getString(R.string.settings_keys_shutter_footer));

        for (int button : LunaKeyService.buttons(this)) {
            boolean power = button == LunaKeyService.POWER;
            boolean volume = button == KeyEvent.KEYCODE_VOLUME_UP || button == KeyEvent.KEYCODE_VOLUME_DOWN;
            LinearLayout group = ui.group();
            addKeyRow(group, button, Gesture.PRESS, R.string.settings_keys_press);
            addKeyRow(group, button, Gesture.DOUBLE, R.string.settings_keys_double);
            addKeyRow(group, button, Gesture.TRIPLE, R.string.settings_keys_triple);
            addKeyRow(group, button, Gesture.HOLD, R.string.settings_keys_hold);
            if (!power && !volume) {
                ui.addRow(group, ui.actionRow(getString(R.string.settings_keys_remove), true, () -> {
                    LunaKeyService.remove(this, button);
                    select(KEYS, false);
                }), SettingsUi.inset(false));
            }
            addGroup(keyName(button), group, button == KeyEvent.KEYCODE_VOLUME_UP ? null : getString(
                    power ? R.string.settings_keys_power_footer
                            : volume ? R.string.settings_keys_volume_footer : R.string.settings_keys_other_footer));
        }

        LinearLayout more = ui.group();
        ui.addRow(more, ui.actionRow(getString(R.string.settings_keys_add), false, this::addKey), SettingsUi.inset(false));
        addGroup(null, more, getString(R.string.settings_keys_add_footer));
    }

    /** One gesture of a button and what it does; a tap chooses something else. */
    private static boolean needsShell() {
        return !RootShell.isSuInstalled() && !ShizukuShell.hasPermission();
    }

    /** What touching "Needs Shizuku" does; null for nothing: Shizuku isn't running. */
    private Runnable askForShell() {
        return !ShizukuShell.isBinderAvailable() ? null : () -> ShizukuShell.requestPermission(granted -> {
            LunaKeyService.refresh();
            if (!isDestroyed() && section == KEYS) select(KEYS, false);
        });
    }

    private void addKeyRow(LinearLayout group, int button, Gesture gesture, int titleRes) {
        // Without a shell, only the screen going off and on tells of the power button: enough for two presses.
        ui.addRow(group, button == LunaKeyService.POWER && gesture != Gesture.DOUBLE && needsShell()
                ? ui.row(0, 0, getString(titleRes), getString(R.string.settings_keys_needs_shell), askForShell())
                : ui.row(0, 0, getString(titleRes), KeyAction.title(this, LunaKeyService.action(this, button, gesture)),
                        () -> chooseKeyAction(button, gesture, titleRes)), SettingsUi.inset(false));
    }

    private void chooseKeyAction(int button, Gesture gesture, int titleRes) {
        String chosen = LunaKeyService.action(this, button, gesture);
        IosDialog dialog = new IosDialog(this);
        LinearLayout choices = ui.group();
        addKeyChoice(choices, dialog, button, gesture, null);
        for (KeyAction action : KeyAction.values()) {
            // Nobody can take the power button from Android.
            if (!action.isAvailable() || action == KeyAction.NOTHING && button == LunaKeyService.POWER) continue;
            addKeyChoice(choices, dialog, button, gesture, action.name());
        }
        boolean opensApp = chosen != null && KeyAction.of(chosen) == null;
        if (opensApp) addKeyChoice(choices, dialog, button, gesture, chosen);
        ui.addRow(choices, ui.actionRow(getString(R.string.key_open_app), false, () -> {
            dialog.dismiss();
            chooseKeyApp(button, gesture);
        }), SettingsUi.inset(false));
        dialog.title(keyName(button) + ": " + getString(titleRes)).view(choices).cancel().show();
    }

    private void chooseKeyApp(int button, Gesture gesture) {
        IosDialog dialog = new IosDialog(this);
        LinearLayout choices = ui.group();
        for (LauncherApp app : new LauncherAppRepository(this).getInstalledApps()) {
            addKeyChoice(choices, dialog, button, gesture, KeyAction.open(app));
        }
        dialog.title(getString(R.string.key_open_app)).view(choices).cancel().show();
    }

    /** One line of the list of things a button can do. */
    private void addKeyChoice(LinearLayout choices, IosDialog dialog, int button, Gesture gesture, String action) {
        boolean chosen = Objects.equals(action, LunaKeyService.action(this, button, gesture));
        ui.addRow(choices, ui.checkRow(KeyAction.title(this, action), chosen, () -> {
            dialog.dismiss();
            LunaKeyService.bind(this, button, gesture, action);
            select(KEYS, false);
        }), SettingsUi.inset(false));
    }

    /** Waits for the button the user wants to add. */
    private void addKey() {
        if (!LunaKeyService.isRunning()) {
            AssistiveTouchService.sync(this);
            return;
        }
        IosDialog dialog = new IosDialog(this);
        LunaKeyService.learn(button -> {
            dialog.dismiss();
            LunaKeyService.add(this, button);
            select(KEYS, false);
        });
        dialog.title(getString(R.string.settings_keys_waiting)).message(R.string.settings_keys_waiting_message)
                .cancel().onDismiss(() -> LunaKeyService.learn(null)).show();
    }

    private String keyName(int button) {
        if (button == LunaKeyService.POWER) return getString(R.string.settings_keys_power);
        if (button == KeyEvent.KEYCODE_VOLUME_UP) return getString(R.string.settings_keys_volume_up);
        if (button == KeyEvent.KEYCODE_VOLUME_DOWN) return getString(R.string.settings_keys_volume_down);
        if (button < 0) return getString(R.string.settings_keys_unknown, -button);
        // KEYCODE_MEDIA_PLAY_PAUSE: "Media Play Pause"
        StringBuilder name = new StringBuilder();
        for (String word : KeyEvent.keyCodeToString(button).replace("KEYCODE_", "").split("_")) {
            if (name.length() > 0) name.append(' ');
            name.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return name.toString();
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

        LinearLayout updates = ui.group();
        ui.addRow(updates, ui.switchRow(0, 0, getString(R.string.update_automatic), Updater.isAutomatic(this),
                on -> Updater.setAutomatic(this, on)), inset);
        LinearLayout check = (LinearLayout) ui.actionRow(getString(R.string.update_check), false, () -> Updater.checkNow(this));
        TextView status = ui.addValue(check, Updater.status());
        Updater.listener = () -> status.setText(Updater.status());
        ui.addRow(updates, check, inset);
        addGroup(getString(R.string.update_header), updates, getString(R.string.update_footer));
    }
}
