package io.github.focus098xdd.luna;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private final List<AppEntry> apps = new ArrayList<>();
    private LinearLayout page;
    private LinearLayout content;
    private TextView clock;
    private TextView date;
    private boolean drawerOpen;
    private String currentFilter = "";
    private int white = Color.WHITE;
    private int muted = Color.rgb(224, 231, 245);
    private int gap;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        gap = dp(8);
        Window w = getWindow();
        w.setStatusBarColor(Color.rgb(28, 38, 65));
        w.setNavigationBarColor(Color.rgb(24, 34, 58));
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        loadApps();
        showHome();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (page != null && !drawerOpen) updateClock();
    }

    private void loadApps() {
        Intent query = new Intent(Intent.ACTION_MAIN, null);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm = getPackageManager();
        List<ResolveInfo> matches = pm.queryIntentActivities(query, 0);
        apps.clear();
        for (ResolveInfo info : matches) {
            String pkg = info.activityInfo.packageName;
            String label = info.loadLabel(pm).toString();
            apps.add(new AppEntry(label, pkg, info));
        }
        Collections.sort(apps, (a, b) -> a.label.compareToIgnoreCase(b.label));
    }

    private void showHome() {
        drawerOpen = false;
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(12), dp(22), dp(12));

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        date = text("", 15, muted, false);
        clock = text("", 54, white, true);
        clock.setLetterSpacing(-0.045f);
        titles.addView(date);
        titles.addView(clock);
        heading.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView status = text("◉  ◔", 17, white, true);
        status.setGravity(Gravity.CENTER);
        status.setBackground(glass(0x30ffffff, dp(24)));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(dp(76), dp(40));
        statusLp.gravity = Gravity.TOP;
        heading.addView(status, statusLp);
        page.addView(heading);
        updateClock();

        LinearLayout weather = new LinearLayout(this);
        weather.setGravity(Gravity.CENTER_VERTICAL);
        weather.setPadding(dp(18), dp(14), dp(18), dp(14));
        weather.setBackground(glass(0x25ffffff, dp(25)));
        LinearLayout wxIcon = new LinearLayout(this);
        wxIcon.setGravity(Gravity.CENTER);
        TextView sun = text("✦", 29, Color.rgb(255, 224, 161), true);
        wxIcon.addView(sun);
        weather.addView(wxIcon, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout wxText = new LinearLayout(this);
        wxText.setOrientation(LinearLayout.VERTICAL);
        TextView temp = text("Your day", 20, white, true);
        TextView place = text("Keep the things you love close.", 13, muted, false);
        wxText.addView(temp);
        wxText.addView(place);
        LinearLayout.LayoutParams wxTextLp = new LinearLayout.LayoutParams(0, -2, 1);
        wxTextLp.leftMargin = dp(12);
        weather.addView(wxText, wxTextLp);
        TextView hiLo = text("✧", 20, 0xffffe0a1, true);
        hiLo.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        weather.addView(hiLo);
        LinearLayout.LayoutParams weatherLp = new LinearLayout.LayoutParams(-1, dp(83));
        weatherLp.topMargin = dp(4);
        page.addView(weather, weatherLp);

        TextView search = text("⌕     Search", 16, 0xffeff3fc, false);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setPadding(dp(17), 0, dp(17), 0);
        search.setBackground(glass(0x24ffffff, dp(24)));
        search.setOnClickListener(v -> showDrawer());
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(48));
        searchLp.topMargin = dp(13);
        page.addView(search, searchLp);

        LinearLayout section = new LinearLayout(this);
        section.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text("Your apps", 19, white, true);
        section.addView(label, new LinearLayout.LayoutParams(0, dp(48), 1));
        TextView all = text("All apps   ›", 14, 0xffd8e2ff, true);
        all.setOnClickListener(v -> showDrawer());
        section.addView(all);
        LinearLayout.LayoutParams sectionLp = new LinearLayout.LayoutParams(-1, dp(48));
        sectionLp.topMargin = dp(8);
        page.addView(section, sectionLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setFillViewport(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        addAppGrid(content, apps.subList(0, Math.min(12, apps.size())));
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(makeDock());
        setContentView(new Wallpaper(this, page));
    }

    private void showDrawer() {
        drawerOpen = true;
        currentFilter = "";
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(14), dp(22), dp(12));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹", 34, white, false);
        back.setGravity(Gravity.CENTER);
        bar.addView(back, new LinearLayout.LayoutParams(dp(38), dp(42)));
        back.setOnClickListener(v -> showHome());
        TextView title = text("App Library", 25, white, true);
        bar.addView(title);
        page.addView(bar);

        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(white);
        search.setHintTextColor(0xffd0d8e8);
        search.setHint("Search apps");
        search.setTextSize(16);
        search.setPadding(dp(17), 0, dp(17), 0);
        search.setBackground(glass(0x2bffffff, dp(22)));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(49));
        searchLp.topMargin = dp(12);
        page.addView(search, searchLp);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(-1, 0, 1);
        scLp.topMargin = dp(13);
        page.addView(scroll, scLp);
        scroll.addView(content);
        renderDrawerApps("");
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderDrawerApps(s.toString()); }
            @Override public void afterTextChanged(Editable s) { }
        });
        setContentView(new Wallpaper(this, page));
        search.requestFocus();
    }

    private void renderDrawerApps(String filter) {
        if (content == null) return;
        content.removeAllViews();
        List<AppEntry> shown = new ArrayList<>();
        String q = filter.toLowerCase(Locale.ROOT).trim();
        for (AppEntry app : apps) if (app.label.toLowerCase(Locale.ROOT).contains(q)) shown.add(app);
        addAppGrid(content, shown);
    }

    private void addAppGrid(LinearLayout target, List<AppEntry> entries) {
        int columns = 4;
        for (int i = 0; i < entries.size(); i += columns) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.TOP);
            for (int j = 0; j < columns; j++) {
                if (i + j < entries.size()) row.addView(appTile(entries.get(i + j)), new LinearLayout.LayoutParams(0, dp(102), 1));
                else row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(102), 1));
            }
            target.addView(row);
        }
        if (entries.isEmpty()) {
            TextView none = text("No apps found", 15, muted, false);
            none.setGravity(Gravity.CENTER);
            target.addView(none, new LinearLayout.LayoutParams(-1, dp(96)));
        }
    }

    private View appTile(AppEntry app) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        ImageView icon = new ImageView(this);
        try { icon.setImageDrawable(app.info.loadIcon(getPackageManager())); }
        catch (Exception ignored) { icon.setImageResource(android.R.drawable.sym_def_app_icon); }
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        iconLp.bottomMargin = dp(5);
        tile.addView(icon, iconLp);
        TextView name = text(app.label, 11, white, false);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(1);
        tile.addView(name, new LinearLayout.LayoutParams(-1, dp(20)));
        tile.setOnClickListener(v -> launch(app));
        return tile;
    }

    private View makeDock() {
        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER);
        dock.setPadding(dp(10), dp(9), dp(10), dp(9));
        dock.setBackground(glass(0x38ffffff, dp(30)));
        List<AppEntry> choices = new ArrayList<>();
        addPreferred(choices, new String[]{"phone", "dialer"});
        addPreferred(choices, new String[]{"message", "sms"});
        addPreferred(choices, new String[]{"chrome", "browser", "internet"});
        addPreferred(choices, new String[]{"camera"});
        for (AppEntry app : choices) {
            ImageView icon = new ImageView(this);
            try { icon.setImageDrawable(app.info.loadIcon(getPackageManager())); }
            catch (Exception ignored) { icon.setImageResource(android.R.drawable.sym_def_app_icon); }
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setContentDescription(app.label);
            icon.setOnClickListener(v -> launch(app));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
            lp.leftMargin = dp(3); lp.rightMargin = dp(3);
            dock.addView(icon, lp);
        }
        LinearLayout.LayoutParams dockLp = new LinearLayout.LayoutParams(-1, dp(72));
        dockLp.topMargin = dp(4);
        return dock;
    }

    private void addPreferred(List<AppEntry> picks, String[] words) {
        for (String word : words) {
            for (AppEntry app : apps) {
                if (picks.contains(app) || app.packageName.equals(getPackageName())) continue;
                String text = (app.label + " " + app.packageName).toLowerCase(Locale.ROOT);
                if (text.contains(word)) { picks.add(app); return; }
            }
        }
    }

    private void launch(AppEntry app) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(app.packageName);
            if (intent != null) startActivity(intent);
        } catch (ActivityNotFoundException ignored) { }
    }

    private void updateClock() {
        Date now = new Date();
        if (clock != null) clock.setText(new SimpleDateFormat("h:mm", Locale.getDefault()).format(now));
        if (date != null) date.setText(new SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(now));
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value); v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return v;
    }

    private GradientDrawable glass(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(radius);
        d.setStroke(dp(1), 0x24ffffff);
        return d;
    }

    private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + 0.5f); }

    private static class AppEntry {
        final String label, packageName;
        final ResolveInfo info;
        AppEntry(String label, String packageName, ResolveInfo info) { this.label = label; this.packageName = packageName; this.info = info; }
    }

    private class Wallpaper extends FrameLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final View child;
        Wallpaper(Activity context, View child) {
            super(context); this.child = child;
            setWillNotDraw(false);
            addView(child, new FrameLayout.LayoutParams(-1, -1));
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            paint.setShader(new android.graphics.LinearGradient(0, 0, w * .8f, h,
                    new int[]{0xff101b37, 0xff20294a, 0xff35375c}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(new RadialGradient(w * .84f, h * .19f, w * .76f,
                    new int[]{0x775d83c9, 0x005d83c9}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(new RadialGradient(w * .04f, h * .78f, w * .67f,
                    new int[]{0x554e79ad, 0x004e79ad}, null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
    }
}
