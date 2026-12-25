package io.github.focus098xdd.luna.light;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Everything done to a photo. The photo itself is never changed: this is applied when it is drawn. */
final class Edit {
    /** The masks share the four channels of one texture. shortcut: four masks per photo, use a second texture for more. */
    static final int MAX_MASKS = 4;

    /** A part of the photo with adjustments of its own, added to the photo's. */
    static final class Mask {
        String name;
        /** Its picture in the photo's folder; never written again once saved, so undo can go back to it. */
        String file;
        boolean inverted;
        float[] values = new float[Adjust.COUNT];
    }

    float[] values = new float[Adjust.COUNT];
    Geometry geometry = new Geometry();
    final List<Mask> masks = new ArrayList<>();

    String toJson() {
        try {
            JSONObject json = new JSONObject();
            json.put("values", array(values));
            json.put("turns", geometry.turns);
            json.put("flip", geometry.flip);
            json.put("angle", geometry.angle);
            json.put("crop", array(geometry.crop));
            JSONArray list = new JSONArray();
            for (Mask mask : masks) {
                list.put(new JSONObject().put("name", mask.name).put("file", mask.file)
                        .put("inverted", mask.inverted).put("values", array(mask.values)));
            }
            return json.put("masks", list).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e); // only for NaN, which no slider gives
        }
    }

    static Edit fromJson(String text) throws JSONException {
        JSONObject json = new JSONObject(text);
        Edit edit = new Edit();
        read(json.getJSONArray("values"), edit.values);
        edit.geometry.turns = json.getInt("turns") & 3;
        edit.geometry.flip = json.getBoolean("flip");
        edit.geometry.angle = (float) json.getDouble("angle");
        read(json.getJSONArray("crop"), edit.geometry.crop);
        JSONArray list = json.getJSONArray("masks");
        for (int i = 0; i < Math.min(list.length(), MAX_MASKS); i++) {
            JSONObject item = list.getJSONObject(i);
            Mask mask = new Mask();
            mask.name = item.getString("name");
            mask.file = item.getString("file");
            mask.inverted = item.getBoolean("inverted");
            read(item.getJSONArray("values"), mask.values);
            edit.masks.add(mask);
        }
        return edit;
    }

    private static JSONArray array(float[] values) throws JSONException {
        JSONArray array = new JSONArray();
        for (float value : values) array.put(value);
        return array;
    }

    private static void read(JSONArray from, float[] to) throws JSONException {
        for (int i = 0; i < Math.min(from.length(), to.length); i++) to[i] = (float) from.getDouble(i);
    }

    /**
     * Lightroom's Auto button: slider values from how bright the photo is.
     * @param luma brightness (0..255) of a small copy's pixels
     */
    static void auto(int[] luma, float[] values) {
        int[] histogram = new int[256];
        for (int value : luma) histogram[value]++;
        float low = percentile(histogram, luma.length, 0.02f);
        float middle = percentile(histogram, luma.length, 0.5f);
        float high = percentile(histogram, luma.length, 0.98f);
        // half of the way to a middle grey, in stops of light (the picture's values are about light ^ 1/2.2)
        float stops = (float) (2.2 * Math.log(0.46 / Math.max(0.04, middle)) / Math.log(2)) * 0.5f;
        stops = Math.max(-1.5f, Math.min(1.5f, stops));
        values[Adjust.EXPOSURE.ordinal()] = Math.round(stops * 20) / 20f;
        float lift = (float) Math.pow(2, stops / 2.2);
        values[Adjust.HIGHLIGHTS.ordinal()] = -Math.round(range((high * lift - 0.8f) * 150, 0, 60));
        values[Adjust.SHADOWS.ordinal()] = Math.round(range((0.18f - low * lift) * 200, 0, 40));
        values[Adjust.WHITES.ordinal()] = Math.round(range((0.95f - high * lift) * 100, 0, 30));
        values[Adjust.BLACKS.ordinal()] = -Math.round(range((low * lift - 0.03f) * 150, 0, 30));
        values[Adjust.CONTRAST.ordinal()] = Math.round(range((0.75f - (high - low)) * 60, 0, 25));
        values[Adjust.VIBRANCE.ordinal()] = 15;
    }

    private static float percentile(int[] histogram, int count, float part) {
        int left = Math.round(count * part);
        for (int i = 0; i < 256; i++) {
            left -= histogram[i];
            if (left < 0) return i / 255f;
        }
        return 1f;
    }

    private static float range(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
