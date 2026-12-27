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
}
