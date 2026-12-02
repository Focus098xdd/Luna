package io.github.focus098xdd.luna;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.ViewFlipper;

import java.util.ArrayList;
import java.util.List;

/** Builds the paged home grid, dock, page indicator, and status widget. */
public final class HomeScreenController {
    private static final int PAGE_SIZE = 24;
    private static final int COLUMN_COUNT = 6;
    private static final int ROW_COUNT = 4;

    private final Activity activity;
    private final LauncherAppRepository appRepository;
    private final LauncherIconPreferences iconPreferences;
    private final List<LauncherApp> apps;

    private View root;
    private ViewFlipper pages;
    private LinearLayout pageDots;
    private BatteryWifiView batteryWifi;

    public HomeScreenController(Activity activity, LauncherAppRepository appRepository,
                                LauncherIconPreferences iconPreferences, List<LauncherApp> apps) {
        this.activity = activity;
        this.appRepository = appRepository;
        this.iconPreferences = iconPreferences;
        this.apps = new ArrayList<>(apps);
    }

    public View createView() {
        root = activity.getLayoutInflater().inflate(R.layout.home_screen, null, false);
        pages = root.findViewById(R.id.home_pages);
        pageDots = root.findViewById(R.id.page_dots);
        batteryWifi = root.findViewById(R.id.battery_wifi);
        configureLayout();
        rebuildPages();
        populateDock(root.findViewById(R.id.app_dock));
        return root;
    }

    public void refreshBatteryWifi() {
        if (batteryWifi != null) batteryWifi.refresh();
    }

    public void refreshIcons() {
        if (pages == null || root == null) return;
        rebuildPages();
        populateDock(root.findViewById(R.id.app_dock));
    }

    public void changePage(boolean forward) {
        int nextPage = pages.getDisplayedChild() + (forward ? 1 : -1);
        if (nextPage < 0 || nextPage >= pages.getChildCount()) return;

        pages.setInAnimation(createPageAnimation(forward ? 1f : -1f, 0f, true));
        pages.setOutAnimation(createPageAnimation(0f, forward ? -1f : 1f, false));
        pages.setDisplayedChild(nextPage);
        updatePageDots(nextPage);
    }

    private void configureLayout() {
        float scale = designScale();
        pages.setPadding(designPx(80), designPx(60), designPx(100), 0);

        FrameLayout.LayoutParams dotsParams = (FrameLayout.LayoutParams) pageDots.getLayoutParams();
        dotsParams.bottomMargin = designPx(145);
        pageDots.setLayoutParams(dotsParams);

        LinearLayout dock = root.findViewById(R.id.app_dock);
        FrameLayout.LayoutParams dockParams = new FrameLayout.LayoutParams(
                designPx(740), designPx(100), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        dockParams.bottomMargin = designPx(20);
        dock.setLayoutParams(dockParams);
        int dockPadding = designPx(10);
        dock.setPadding(dockPadding, dockPadding, dockPadding, dockPadding);

        batteryWifi.setDesignScale(scale);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(
                designPx(70), designPx(70), Gravity.TOP | Gravity.END);
        statusParams.topMargin = designPx(55);
        statusParams.rightMargin = designPx(15);
        batteryWifi.setLayoutParams(statusParams);

        TextClock clock = root.findViewById(R.id.time);
        FrameLayout.LayoutParams clockParams = (FrameLayout.LayoutParams) clock.getLayoutParams();
        clockParams.gravity = Gravity.TOP | Gravity.END;
        clockParams.width = dp(56);
        clockParams.height = dp(24);
        clockParams.topMargin = designPx(24);
        clockParams.rightMargin = statusParams.rightMargin + (statusParams.width - clockParams.width) / 2;
        clock.setLayoutParams(clockParams);
    }

    private void rebuildPages() {
        pages.removeAllViews();
        int pageCount = Math.max(1, (apps.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
            LinearLayout page = new LinearLayout(activity);
            page.setOrientation(LinearLayout.VERTICAL);
            int firstApp = pageIndex * PAGE_SIZE;
            int endApp = Math.min(firstApp + PAGE_SIZE, apps.size());

            for (int rowIndex = 0; rowIndex < ROW_COUNT; rowIndex++) {
                LinearLayout row = new LinearLayout(activity);
                row.setGravity(Gravity.TOP);
                int firstInRow = firstApp + rowIndex * COLUMN_COUNT;
                for (int column = 0; column < COLUMN_COUNT; column++) {
                    int appIndex = firstInRow + column;
                    View cell = appIndex < endApp ? createAppIcon(apps.get(appIndex)) : new View(activity);
                    row.addView(cell, new LinearLayout.LayoutParams(0, iconSizePx(), 1));
                }
                page.addView(row, new LinearLayout.LayoutParams(-1, designPx(130)));
            }
            pages.addView(page, new ViewFlipper.LayoutParams(-1, -1));
        }
        createPageDots(pageCount);
    }

    private AppIconView createAppIcon(LauncherApp app) {
        AppIconView icon = new AppIconView(activity);
        icon.setIconDrawable(appRepository.loadIcon(app));
        icon.setRenderedIconSizePx(iconSizePx());
        icon.setMaskShape(iconPreferences.getMaskShape(),
                designPx(iconPreferences.getCornerRadiusDesignPx()));
        icon.setContentDescription(app.label);
        icon.setOnClickListener(view -> appRepository.launch(activity, app));
        return icon;
    }

    private void createPageDots(int count) {
        pageDots.removeAllViews();
        pageDots.setVisibility(count > 1 ? View.VISIBLE : View.GONE);
        for (int index = 0; index < count; index++) {
            View dot = new View(activity);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    dp(index == 0 ? 13 : 5), dp(5));
            params.leftMargin = dp(3);
            params.rightMargin = dp(3);
            dot.setBackgroundColor(index == 0 ? Color.WHITE : 0x66FFFFFF);
            pageDots.addView(dot, params);
        }
    }

    private void updatePageDots(int selectedPage) {
        for (int index = 0; index < pageDots.getChildCount(); index++) {
            View dot = pageDots.getChildAt(index);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) dot.getLayoutParams();
            params.width = dp(index == selectedPage ? 13 : 5);
            dot.setLayoutParams(params);
            dot.setBackgroundColor(index == selectedPage ? Color.WHITE : 0x66FFFFFF);
        }
    }

    private void populateDock(LinearLayout dock) {
        dock.removeAllViews();
        List<LauncherApp> choices = getDockApps();
        int count = Math.min(choices.size(), 8);
        for (int index = 0; index < count; index++) {
            if (index == 7 && count == 8) addDockDivider(dock);
            LauncherApp app = choices.get(index);
            AppIconView icon = createAppIcon(app);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(iconSizePx(), iconSizePx());
            params.leftMargin = designPx(index == 7 && count == 8 ? 0 : 10);
            params.rightMargin = designPx(index == 6 && count == 8 ? 0 : 10);
            dock.addView(icon, params);
        }
    }

    private List<LauncherApp> getDockApps() {
        List<LauncherApp> choices = new ArrayList<>();
        addPreferred(choices, "phone", "dialer");
        addPreferred(choices, "message", "sms");
        addPreferred(choices, "chrome", "browser", "internet");
        addPreferred(choices, "camera");
        for (LauncherApp app : apps) {
            if (choices.size() >= 8) break;
            if (!choices.contains(app) && !app.packageName.equals(activity.getPackageName())) {
                choices.add(app);
            }
        }
        return choices;
    }

    private void addPreferred(List<LauncherApp> choices, String... terms) {
        for (String term : terms) {
            for (LauncherApp app : apps) {
                if (choices.contains(app) || app.packageName.equals(activity.getPackageName())) continue;
                String searchable = (app.label + " " + app.packageName).toLowerCase(java.util.Locale.ROOT);
                if (searchable.contains(term)) {
                    choices.add(app);
                    break;
                }
            }
        }
    }

    private void addDockDivider(LinearLayout dock) {
        View divider = new View(activity);
        divider.setBackgroundColor(0x66FFFFFF);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(designPx(3), designPx(80));
        params.setMargins(designPx(8), 0, designPx(8), 0);
        dock.addView(divider, params);
    }

    private Animation createPageAnimation(float fromX, float toX, boolean entering) {
        AnimationSet animation = new AnimationSet(true);
        animation.setDuration(240);
        animation.setFillAfter(false);
        animation.setInterpolator(entering ? new DecelerateInterpolator() : new AccelerateInterpolator());
        animation.addAnimation(new TranslateAnimation(Animation.RELATIVE_TO_PARENT, fromX,
                Animation.RELATIVE_TO_PARENT, toX, Animation.RELATIVE_TO_PARENT, 0f,
                Animation.RELATIVE_TO_PARENT, 0f));
        animation.addAnimation(entering ? new AlphaAnimation(0f, 1f) : new AlphaAnimation(1f, 0f));
        return animation;
    }

    private int iconSizePx() {
        return designPx(iconPreferences.getSizeDesignPx());
    }

    private float designScale() {
        return activity.getResources().getDisplayMetrics().widthPixels / 1200f;
    }

    private int designPx(float value) {
        return Math.round(value * designScale());
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
