package io.github.focus098xdd.luna.widgets;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.InputType;
import android.text.format.DateFormat;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.IosContextMenu;

import java.text.DateFormatSymbols;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Weather widget on a sky-coloured card (blue by day, navy at night, greyer when overcast).
 * Small: city, temperature, condition and today's high / low. Medium: adds the next six
 * hours. Large: adds the next five days with their temperature ranges. Data comes from
 * {@link WeatherStore}; tapping an unset widget offers location weather, then refreshes it.
 */
final class WeatherWidgetView extends WidgetView {
    private static final int LOCATION_PERMISSION_REQUEST = 7304;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int FAINT = 0xB3FFFFFF;
    private static final int SUN = 0xFFFFD60A;
    private static final int RAIN = 0xFF7FD4FF;
    private static final int HOURS = 6;
    private static final int DAYS = 5;

    private final WeatherStore store;
    private final Runnable onChange = this::invalidate;
    private final Path path = new Path();
    private final Path cut = new Path();
    private final RectF rect = new RectF();
    private Shader sky;
    private int skyTop;
    private float skyHeight;

    /** A weather widget of the given size. */
    WeatherWidgetView(Context context, WidgetCatalog.Size size) {
        super(context, size);
        store = WeatherStore.get(context);
    }

    /** Follows the store and fetches a fresh forecast if the saved one is old. */
    @Override void onStart() {
        store.addListener(onChange);
        if (!preview) store.refresh(false);
    }

    /** Stops following the store. */
    @Override void onStop() {
        store.removeListener(onChange);
    }

    /** Looks for a fresh forecast every five minutes (the store only fetches when it is stale). */
    @Override long tickInterval() {
        return preview ? 0 : 5 * 60_000L;
    }

    /** Refreshes a stale forecast and redraws (the "now" hour moves on). */
    @Override void onTick() {
        store.refresh(false);
        invalidate();
    }

    /** A tap starts location weather or refreshes the existing forecast. */
    @Override void onTap(float x, float y) {
        if (store.city() == null || store.isTrackingLocation()) {
            useCurrentLocation();
        } else {
            store.refresh(true);
        }
    }

    /** Adds "Change City" to the long-press menu. */
    @Override public void addMenuItems(IosContextMenu menu) {
        menu.addItem(R.drawable.ic_settings_grid, R.string.weather_use_location, false, this::useCurrentLocation);
        menu.addItem(R.drawable.ic_menu_settings, R.string.weather_change_city, false, this::askCity);
    }

    /** Requests approximate location only after the user chooses to use their location. */
    private void useCurrentLocation() {
        Context context = getContext();
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            store.useCurrentLocation(context);
            return;
        }
        store.beginLocationTracking();
        if (context instanceof Activity) {
            ((Activity) context).requestPermissions(
                    new String[] { Manifest.permission.ACCESS_COARSE_LOCATION }, LOCATION_PERMISSION_REQUEST);
        }
    }

    /** Asks for a city name and looks it up. */
    private void askCity() {
        Context context = getContext();
        EditText input = new EditText(context);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setSingleLine(true);
        input.setHint(R.string.weather_city_hint);
        if (store.city() != null) input.setText(store.city());
        FrameLayout frame = new FrameLayout(context);
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        frame.setPadding(pad, pad / 2, pad, 0);
        frame.addView(input);
        new AlertDialog.Builder(context)
                .setTitle(R.string.weather_city_title)
                .setView(frame)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    store.setCity(name, found -> {
                        if (!found) Toast.makeText(context, R.string.weather_city_not_found, Toast.LENGTH_SHORT).show();
                    });
                })
                .show();
    }

    /** A made-up sunny afternoon for the gallery preview when no city is set. */
    private static WeatherStore.Forecast sample(long nowSeconds) {
        WeatherStore.Forecast forecast = new WeatherStore.Forecast();
        forecast.utcOffset = TimeZone.getDefault().getOffset(nowSeconds * 1000L) / 1000;
        forecast.temperature = 24;
        forecast.code = 1;
        forecast.day = true;
        int[] codes = { 1, 2, 3, 61, 2, 0, 1 };
        long hour = nowSeconds - nowSeconds % 3600;
        forecast.hourTime = new long[HOURS];
        forecast.hourTemperature = new double[HOURS];
        forecast.hourCode = new int[HOURS];
        forecast.hourDay = new boolean[HOURS];
        for (int index = 0; index < HOURS; index++) {
            forecast.hourTime[index] = hour + index * 3600L;
            forecast.hourTemperature[index] = 24 - index;
            forecast.hourCode[index] = codes[index];
            forecast.hourDay[index] = true;
        }
        long day = nowSeconds - (nowSeconds + forecast.utcOffset) % 86400;
        forecast.dayTime = new long[DAYS];
        forecast.dayCode = new int[DAYS];
        forecast.dayHigh = new double[DAYS];
        forecast.dayLow = new double[DAYS];
        for (int index = 0; index < DAYS; index++) {
            forecast.dayTime[index] = day + index * 86400L;
            forecast.dayCode[index] = codes[index + 1];
            forecast.dayHigh[index] = 26 - index % 3;
            forecast.dayLow[index] = 15 + index % 2;
        }
        return forecast;
    }

    /** Draws the sky, then the forecast (or a prompt while there is no city or no data). */
    @Override protected void onDraw(Canvas canvas) {
        long now = System.currentTimeMillis() / 1000L;
        String city = store.city();
        WeatherStore.Forecast forecast = store.forecast();
        if (city == null && preview) {
            city = getContext().getString(R.string.weather_sample_city);
            forecast = sample(now);
        }
        float width = getWidth();
        float height = getHeight();
        WeatherCondition condition = forecast == null ? WeatherCondition.CLEAR : WeatherCondition.fromCode(forecast.code);
        boolean day = forecast == null || forecast.day;
        drawSky(canvas, condition, day);

        if (city == null) {
            drawWeatherIcon(canvas, WeatherCondition.PARTLY_CLOUDY, true, width / 2f, height / 2f - 26 * u, 64 * u);
            font(17, WHITE, true, Paint.Align.CENTER);
            drawLine(canvas, getContext().getString(R.string.weather_choose_city), width / 2f,
                    height / 2f + 44 * u, width - 30 * u);
            return;
        }
        font(20, WHITE, true, Paint.Align.LEFT);
        drawLine(canvas, city, 20 * u, 40 * u, (size == WidgetCatalog.Size.SMALL ? width : width * 0.55f) - 40 * u);
        if (forecast == null) {
            font(60, WHITE, false, Paint.Align.LEFT);
            drawLine(canvas, "—°", 18 * u, 104 * u, width);
            font(16, FAINT, true, Paint.Align.LEFT);
            drawLine(canvas, getContext().getString(store.isLoading() ? R.string.weather_updating
                    : R.string.weather_no_connection), 20 * u, 144 * u, width - 40 * u);
            return;
        }

        int today = forecast.dayIndex(now);
        String range = getContext().getString(R.string.weather_high_low,
                Math.round(forecast.dayHigh[today]), Math.round(forecast.dayLow[today]));
        String label = getContext().getString(condition.labelRes);
        font(60, WHITE, false, Paint.Align.LEFT);
        drawLine(canvas, degrees(forecast.temperature), 18 * u, 104 * u, width);
        if (size == WidgetCatalog.Size.SMALL) {
            drawWeatherIcon(canvas, condition, day, 36 * u, height - 80 * u, 32 * u);
            font(16, WHITE, true, Paint.Align.LEFT);
            drawLine(canvas, label, 20 * u, height - 44 * u, width - 40 * u);
            drawLine(canvas, range, 20 * u, height - 22 * u, width - 40 * u);
            return;
        }
        drawWeatherIcon(canvas, condition, day, width - 38 * u, 34 * u, 32 * u);
        font(16, WHITE, true, Paint.Align.RIGHT);
        drawLine(canvas, label, width - 20 * u, 74 * u, width * 0.4f);
        drawLine(canvas, range, width - 20 * u, 96 * u, width * 0.4f);

        // The next six hours.
        int first = forecast.hourIndex(now);
        float step = (width - 24 * u) / HOURS;
        boolean twentyFour = DateFormat.is24HourFormat(getContext());
        for (int index = 0; index < HOURS && first + index < forecast.hourTime.length; index++) {
            int hour = first + index;
            float cx = 12 * u + step * (index + 0.5f);
            font(14, FAINT, true, Paint.Align.CENTER);
            drawLine(canvas, index == 0 ? getContext().getString(R.string.weather_now)
                    : hourLabel(forecast.hourTime[hour] + forecast.utcOffset, twentyFour), cx, 136 * u, step);
            drawWeatherIcon(canvas, WeatherCondition.fromCode(forecast.hourCode[hour]), forecast.hourDay[hour],
                    cx, 162 * u, 28 * u);
            font(17, WHITE, true, Paint.Align.CENTER);
            drawLine(canvas, degrees(forecast.hourTemperature[hour]), cx + 2 * u, 204 * u, step);
        }
        if (size != WidgetCatalog.Size.LARGE) return;

        // The next five days, each with its range on a bar spanning the days' extremes.
        fill(0x40FFFFFF);
        canvas.drawRect(20 * u, 222 * u, width - 20 * u, 222 * u + Math.max(1f, u), paint);
        int count = Math.min(DAYS, forecast.dayTime.length - today);
        double lowest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        for (int index = 0; index < count; index++) {
            lowest = Math.min(lowest, forecast.dayLow[today + index]);
            highest = Math.max(highest, forecast.dayHigh[today + index]);
        }
        double span = Math.max(1, highest - lowest);
        float rowHeight = (height - 240 * u) / DAYS;
        String[] names = DateFormatSymbols.getInstance(Locale.getDefault()).getShortWeekdays();
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        for (int index = 0; index < count; index++) {
            int dayIndex = today + index;
            float cy = 232 * u + rowHeight * (index + 0.5f);
            calendar.setTimeInMillis((forecast.dayTime[dayIndex] + forecast.utcOffset) * 1000L);
            font(20, WHITE, true, Paint.Align.LEFT);
            float baseline = cy - (text.descent() + text.ascent()) / 2f;
            drawLine(canvas, index == 0 ? getContext().getString(R.string.weather_today)
                    : names[calendar.get(Calendar.DAY_OF_WEEK)], 24 * u, baseline, 120 * u);
            drawWeatherIcon(canvas, WeatherCondition.fromCode(forecast.dayCode[dayIndex]), true, 176 * u, cy, 28 * u);
            font(20, FAINT, true, Paint.Align.RIGHT);
            drawLine(canvas, degrees(forecast.dayLow[dayIndex]), 266 * u, baseline, 60 * u);
            float barLeft = 286 * u;
            float barRight = width - 90 * u;
            float barHeight = 6 * u;
            rect.set(barLeft, cy - barHeight / 2f, barRight, cy + barHeight / 2f);
            fill(0x33000000);
            canvas.drawRoundRect(rect, barHeight, barHeight, paint);
            float from = barLeft + (barRight - barLeft) * (float) ((forecast.dayLow[dayIndex] - lowest) / span);
            float to = barLeft + (barRight - barLeft) * (float) ((forecast.dayHigh[dayIndex] - lowest) / span);
            rect.set(from, cy - barHeight / 2f, Math.max(to, from + barHeight), cy + barHeight / 2f);
            fill(SUN);
            canvas.drawRoundRect(rect, barHeight, barHeight, paint);
            font(20, WHITE, true, Paint.Align.RIGHT);
            drawLine(canvas, degrees(forecast.dayHigh[dayIndex]), width - 24 * u, baseline, 60 * u);
        }
    }

    /** "24°". */
    private static String degrees(double temperature) {
        return Math.round(temperature) + "°";
    }

    /** The hour of a local time in seconds: "14" on a 24-hour clock, else "2PM". */
    private static String hourLabel(long localSeconds, boolean twentyFour) {
        int hour = (int) ((localSeconds % 86400 + 86400) % 86400 / 3600);
        if (twentyFour) return String.format(Locale.ROOT, "%02d", hour);
        return (hour % 12 == 0 ? 12 : hour % 12) + (hour < 12 ? "AM" : "PM");
    }

    /** Fills the card with the sky for the condition: blue by day, navy at night, greyer if overcast. */
    private void drawSky(Canvas canvas, WeatherCondition condition, boolean day) {
        boolean overcast = condition.isOvercast();
        int top = day ? (overcast ? 0xFF55708E : 0xFF1F74DE) : (overcast ? 0xFF1B2233 : 0xFF0A1030);
        int bottom = day ? (overcast ? 0xFF93A9BF : 0xFF6DB7F7) : (overcast ? 0xFF465066 : 0xFF2C3A6B);
        if (sky == null || skyTop != top || skyHeight != getHeight()) {
            sky = new LinearGradient(0, 0, 0, getHeight(), top, bottom, Shader.TileMode.CLAMP);
            skyTop = top;
            skyHeight = getHeight();
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(WHITE);
        paint.setShader(sky);
        fillCard(canvas);
        paint.setShader(null);
    }

    // ---- Condition icons, drawn in a box of side s (px) centred on (cx, cy) ----

    /** The icon for a condition, by day or night. */
    private void drawWeatherIcon(Canvas canvas, WeatherCondition condition, boolean day, float cx, float cy, float s) {
        switch (condition) {
            case CLEAR:
            case MOSTLY_CLEAR:
                drawSunOrMoon(canvas, day, cx, cy, s * 0.30f);
                break;
            case PARTLY_CLOUDY:
                drawSunOrMoon(canvas, day, cx + s * 0.16f, cy - s * 0.14f, s * 0.20f);
                drawCloud(canvas, cx - s * 0.06f, cy + s * 0.10f, s * 0.82f);
                break;
            case FOG:
                stroke(WHITE, 0f);
                paint.setStrokeWidth(s * 0.10f);
                for (int line = -1; line <= 1; line++) {
                    float inset = line == 0 ? 0f : s * 0.10f;
                    canvas.drawLine(cx - s * 0.36f + inset, cy + line * s * 0.24f,
                            cx + s * 0.36f - inset, cy + line * s * 0.24f, paint);
                }
                break;
            case DRIZZLE:
            case RAIN:
                drawCloud(canvas, cx, cy - s * 0.12f, s * 0.9f);
                stroke(RAIN, 0f);
                paint.setStrokeWidth(s * 0.07f);
                for (int drop = -1; drop <= 1; drop++) {
                    float x = cx + drop * s * 0.22f;
                    canvas.drawLine(x + s * 0.04f, cy + s * 0.22f, x - s * 0.04f, cy + s * 0.42f, paint);
                }
                break;
            case SNOW:
                drawCloud(canvas, cx, cy - s * 0.12f, s * 0.9f);
                fill(WHITE);
                for (int flake = -1; flake <= 1; flake++) {
                    canvas.drawCircle(cx + flake * s * 0.22f, cy + s * 0.33f, s * 0.055f, paint);
                }
                break;
            case THUNDERSTORM:
                drawCloud(canvas, cx, cy - s * 0.12f, s * 0.9f);
                fill(SUN);
                path.rewind();
                path.moveTo(cx + s * 0.06f, cy + s * 0.14f);
                path.lineTo(cx - s * 0.12f, cy + s * 0.34f);
                path.lineTo(cx - s * 0.01f, cy + s * 0.34f);
                path.lineTo(cx - s * 0.07f, cy + s * 0.52f);
                path.lineTo(cx + s * 0.13f, cy + s * 0.28f);
                path.lineTo(cx + s * 0.02f, cy + s * 0.28f);
                path.close();
                canvas.drawPath(path, paint);
                break;
            case CLOUDY:
            default:
                drawCloud(canvas, cx, cy, s);
                break;
        }
    }

    /** A yellow sun with rays (day) or a white crescent moon (night) of the given radius. */
    private void drawSunOrMoon(Canvas canvas, boolean day, float cx, float cy, float radius) {
        if (day) {
            fill(SUN);
            canvas.drawCircle(cx, cy, radius * 0.72f, paint);
            stroke(SUN, 0f);
            paint.setStrokeWidth(radius * 0.20f);
            for (int ray = 0; ray < 8; ray++) {
                double angle = Math.toRadians(ray * 45);
                float sin = (float) Math.sin(angle);
                float cos = (float) Math.cos(angle);
                canvas.drawLine(cx + sin * radius * 1.05f, cy - cos * radius * 1.05f,
                        cx + sin * radius * 1.32f, cy - cos * radius * 1.32f, paint);
            }
            return;
        }
        path.rewind();
        path.addCircle(cx, cy, radius, Path.Direction.CW);
        cut.rewind();
        cut.addCircle(cx + radius * 0.45f, cy - radius * 0.30f, radius * 0.85f, Path.Direction.CW);
        path.op(cut, Path.Op.DIFFERENCE);
        fill(WHITE);
        canvas.drawPath(path, paint);
    }

    /** A white cloud about {@code s} wide centred on (cx, cy). */
    private void drawCloud(Canvas canvas, float cx, float cy, float s) {
        fill(WHITE);
        canvas.drawCircle(cx - s * 0.20f, cy + s * 0.02f, s * 0.17f, paint);
        canvas.drawCircle(cx + s * 0.02f, cy - s * 0.08f, s * 0.24f, paint);
        canvas.drawCircle(cx + s * 0.24f, cy + s * 0.05f, s * 0.15f, paint);
        rect.set(cx - s * 0.37f, cy + s * 0.02f, cx + s * 0.39f, cy + s * 0.20f);
        canvas.drawRoundRect(rect, s * 0.09f, s * 0.09f, paint);
    }
}
