package io.github.focus098xdd.luna.maps;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;

import androidx.core.graphics.PathParser;

import java.util.Arrays;
import java.util.List;

/** What sort of place something is: its colour and its symbol, on the map and in lists. Glyphs are 24x24 Material paths. */
enum PlaceKind {
    FOOD(0xFFFF9500, "M11,9H9V2H7v7H5V2H3v7c0,2.12 1.66,3.84 3.75,3.97V22h2.5v-9.03C11.34,12.84 13,11.12 13,9V2h-2V9z"
            + "M16,6v8h2.5v8H21V2C18.24,2 16,4.24 16,6z",
            "restaurant", "fast_food", "food_court", "bar", "pub", "beer", "biergarten"),
    CAFE(0xFFFF9500, "M20,3L4,3v10c0,2.21 1.79,4 4,4h6c2.21,0 4,-1.79 4,-4v-3h2c1.11,0 2,-0.9 2,-2L22,5c0,-1.11 -0.89,-2 -2,-2z"
            + "M20,8h-2L18,5h2v3zM4,19h16v2L4,21z", "cafe", "ice_cream", "bakery"),
    SHOP(0xFFFFB800, "M19,6h-2c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6L5,6c-1.1,0 -1.99,0.9 -1.99,2L3,20c0,1.1 0.9,2 2,2h14"
            + "c1.1,0 2,-0.9 2,-2L21,8c0,-1.1 -0.9,-2 -2,-2zM12,3c1.66,0 3,1.34 3,3L9,6c0,-1.66 1.34,-3 3,-3z"
            + "M12,13c-2.76,0 -5,-2.24 -5,-5h2c0,1.66 1.34,3 3,3s3,-1.34 3,-3h2c0,2.76 -2.24,5 -5,5z",
            "shop", "grocery", "clothing_store", "alcohol_shop", "supermarket", "convenience", "mall", "marketplace",
            "department_store", "laundry", "hairdresser", "music", "furniture", "electronics"),
    STAY(0xFFAF52DE, "M7,13c1.66,0 3,-1.34 3,-3S8.66,7 7,7s-3,1.34 -3,3 1.34,3 3,3zM19,7h-8v7L3,14L3,5L1,5v15h2v-3h18v3h2v-9"
            + "c0,-2.21 -1.79,-4 -4,-4z", "lodging", "hotel", "hostel", "motel", "guest_house", "campsite", "camp_site"),
    HEALTH(0xFFFF3B30, "M9,3h6v6h6v6h-6v6h-6v-6h-6v-6h6z",
            "hospital", "pharmacy", "clinic", "doctors", "dentist", "veterinary"),
    SCHOOL(0xFFA2845E, "M5,13.18v4L12,21l7,-3.82v-4L12,17l-7,-3.82zM12,3L1,9l11,6 9,-4.91V17h2V9L12,3z",
            "school", "college", "university", "kindergarten", "library"),
    PARK(0xFF34C759, "M13,16.12c3.47,-0.41 6.17,-3.36 6.17,-6.95 0,-3.87 -3.13,-7 -7,-7s-7,3.13 -7,7c0,3.47 2.52,6.34 5.83,6.89"
            + "V20H5v2h14v-2h-6v-3.88z",
            "park", "garden", "golf", "nature_reserve", "zoo", "dog_park", "playground", "cemetery", "peak"),
    FUN(0xFFFF2D55, "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z",
            "attraction", "museum", "art_gallery", "cinema", "theatre", "stadium", "castle", "monument", "swimming",
            "theme_park", "viewpoint", "gallery", "arts_centre", "nightclub", "fitness_centre", "sports_centre"),
    TRANSIT(0xFF007AFF, "M12,2c-4,0 -8,0.5 -8,4v9.5C4,17.43 5.57,19 7.5,19L6,20.5v0.5h2.23l2,-2L14,19l2,2h2v-0.5L16.5,19"
            + "c1.93,0 3.5,-1.57 3.5,-3.5L20,6c0,-3.5 -3.58,-4 -8,-4zM7.5,17c-0.83,0 -1.5,-0.67 -1.5,-1.5S6.67,14 7.5,14"
            + "s1.5,0.67 1.5,1.5S8.33,17 7.5,17zM11,10L6,10L6,6h5v4zM16.5,17c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5"
            + "s1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM18,10h-5L13,6h5v4z",
            "railway", "station", "halt", "subway_entrance", "tram_stop", "bus", "bus_stop", "bus_station", "airport",
            "aerodrome", "aerialway", "ferry_terminal"),
    CAR(0xFF5AC8FA, "M18.92,6.01C18.72,5.42 18.16,5 17.5,5h-11c-0.66,0 -1.21,0.42 -1.42,1.01L3,12v8c0,0.55 0.45,1 1,1h1"
            + "c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-8l-2.08,-5.99zM6.5,16c-0.83,0 -1.5,-0.67 -1.5,-1.5"
            + "S5.67,13 6.5,13s1.5,0.67 1.5,1.5S7.33,16 6.5,16zM17.5,16c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5"
            + "s1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM5,11l1.5,-4.5h11L19,11L5,11z",
            "fuel", "parking", "car", "car_repair", "car_wash", "charging_station", "car_rental"),
    CIVIC(0xFF8E8E93, "M4,10v7h3v-7L4,10zM10,10v7h3v-7h-3zM2,22h19v-3L2,19v3zM16,10v7h3v-7h-3zM11.5,1L2,6v2h19L21,6l-9.5,-5z",
            "bank", "atm", "police", "fire_station", "town_hall", "townhall", "post", "post_office", "place_of_worship",
            "courthouse", "embassy", "office", "government"),
    /** Accidents, road works and the like, and closed roads: from iTIC, never from the map. */
    INCIDENT(0xFFFF6B00, "M1,21h22L12,2 1,21zM13,18h-2v-2h2v2zM13,14h-2v-4h2v4z"),
    CLOSED(0xFFD70015, "M3,9.5h18v5H3z"),
    OTHER(0xFF8E8E93, "M12,2C8.13,2 5,5.13 5,9c0,5.25 7,13 7,13s7,-7.75 7,-13c0,-3.87 -3.13,-7 -7,-7z"
            + "M12,11.5c-1.38,0 -2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5 2.5,1.12 2.5,2.5 -1.12,2.5 -2.5,2.5z");

    final int color;
    private final String glyph;
    /** The OpenStreetMap / OpenMapTiles classes of this kind. */
    final List<String> classes;

    PlaceKind(int color, String glyph, String... classes) {
        this.color = color;
        this.glyph = glyph;
        this.classes = Arrays.asList(classes);
    }

    /** The kind an OpenStreetMap or OpenMapTiles class belongs to. */
    static PlaceKind of(String osmClass) {
        for (PlaceKind kind : values()) {
            if (kind.classes.contains(osmClass)) return kind;
        }
        return OTHER;
    }

    /** A round badge: the white symbol on the kind's colour, with a thin rim. */
    Bitmap badge(int size) {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float middle = size / 2f;
        paint.setColor(Color.WHITE);
        canvas.drawCircle(middle, middle, middle, paint);
        paint.setColor(color);
        canvas.drawCircle(middle, middle, middle * 0.92f, paint);
        drawGlyph(canvas, paint, middle, middle, size * 0.58f);
        return bitmap;
    }

    /** The marker of the chosen place: a large badge with a point at the bottom centre. */
    Bitmap pin(int width) {
        int height = Math.round(width * 1.22f);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        float middle = width / 2f;
        for (int layer = 0; layer < 2; layer++) {
            float inset = layer == 0 ? 0 : width * 0.05f;
            paint.setColor(layer == 0 ? Color.WHITE : this == OTHER ? 0xFFFF3B30 : color);
            Path tail = new Path();
            tail.moveTo(middle - width * 0.2f + inset, width * 0.9f - inset);
            tail.lineTo(middle, height - inset * 1.6f);
            tail.lineTo(middle + width * 0.2f - inset, width * 0.9f - inset);
            tail.close();
            canvas.drawPath(tail, paint);
            canvas.drawCircle(middle, middle, middle - inset, paint);
        }
        drawGlyph(canvas, paint, middle, middle, width * 0.55f);
        return bitmap;
    }

    private void drawGlyph(Canvas canvas, Paint paint, float cx, float cy, float size) {
        Path path = PathParser.createPathFromPathData(glyph);
        path.setFillType(Path.FillType.EVEN_ODD);
        Matrix matrix = new Matrix();
        matrix.setScale(size / 24f, size / 24f);
        matrix.postTranslate(cx - size / 2f, cy - size / 2f);
        path.transform(matrix);
        paint.setColor(Color.WHITE);
        canvas.drawPath(path, paint);
    }
}
