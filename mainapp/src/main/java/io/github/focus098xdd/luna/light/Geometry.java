package io.github.focus098xdd.luna.light;

/**
 * Crop, turn, flip and straighten. "Frame" is the whole photo after turning and straightening; the crop is a part
 * of it. Straightening zooms in just enough that the frame never shows an empty corner. Positions are 0..1 from
 * the top left.
 */
final class Geometry {
    /** Smallest side of the crop, as a part of the frame. */
    static final float MIN_CROP = 0.08f;

    /** Quarter turns clockwise. */
    int turns;
    /** Mirrored left to right. */
    boolean flip;
    /** Degrees clockwise, -45..45. */
    float angle;
    /** Left, top, right, bottom in the frame. */
    float[] crop = { 0, 0, 1, 1 };

    /** Width / height of the frame. */
    float frameRatio(float photoRatio) {
        return turns % 2 == 0 ? photoRatio : 1 / photoRatio;
    }

    /** Width / height of what is left after the crop. */
    float ratio(float photoRatio) {
        return frameRatio(photoRatio) * (crop[2] - crop[0]) / (crop[3] - crop[1]);
    }

    /**
     * From a position in the result to one in the photo: x = a[0]*u + a[1]*v + a[2], y = a[3]*u + a[4]*v + a[5].
     * @param whole the result is the whole frame, not the crop (while cropping)
     */
    float[] toPhoto(float photoRatio, boolean whole) {
        float[] origin = map(0, 0, photoRatio, whole);
        float[] right = map(1, 0, photoRatio, whole);
        float[] down = map(0, 1, photoRatio, whole);
        return new float[] { right[0] - origin[0], down[0] - origin[0], origin[0],
                right[1] - origin[1], down[1] - origin[1], origin[1] };
    }

    private float[] map(float u, float v, float photoRatio, boolean whole) {
        float ratio = frameRatio(photoRatio);
        // from the middle of the frame, whose height is 1
        float x = ((whole ? u : crop[0] + u * (crop[2] - crop[0])) - 0.5f) * ratio;
        float y = (whole ? v : crop[1] + v * (crop[3] - crop[1])) - 0.5f;
        double radians = Math.toRadians(angle);
        float cos = (float) Math.cos(radians);
        float sin = (float) Math.sin(radians);
        float zoom = cos + Math.abs(sin) * Math.max(ratio, 1 / ratio);
        float rx = (x * cos + y * sin) / zoom;
        float ry = (-x * sin + y * cos) / zoom;
        if (flip) rx = -rx;
        float px = turns == 0 ? rx : turns == 1 ? ry : turns == 2 ? -rx : -ry;
        float py = turns == 0 ? ry : turns == 1 ? -rx : turns == 2 ? -ry : rx;
        // the frame's height is the photo's height, or its width after a quarter turn
        float width = turns % 2 == 0 ? photoRatio : 1;
        float height = turns % 2 == 0 ? 1 : 1 / photoRatio;
        return new float[] { px / width + 0.5f, py / height + 0.5f };
    }

    static float[] apply(float[] a, float x, float y) {
        return new float[] { a[0] * x + a[1] * y + a[2], a[3] * x + a[4] * y + a[5] };
    }

    static float[] invert(float[] a) {
        float d = a[0] * a[4] - a[1] * a[3];
        return new float[] { a[4] / d, -a[1] / d, (a[1] * a[5] - a[4] * a[2]) / d,
                -a[3] / d, a[0] / d, (a[3] * a[2] - a[0] * a[5]) / d };
    }

    /** Turns a quarter clockwise; the crop keeps its place in the photo. */
    void turn() {
        turns = (turns + (flip ? 3 : 1)) & 3; // the mirror comes before the turns
        crop = new float[] { 1 - crop[3], crop[0], 1 - crop[1], crop[2] };
    }

    /** Mirrors what is seen, straightened and turned as it is. */
    void mirror() {
        flip = !flip;
        angle = -angle;
        crop = new float[] { 1 - crop[2], crop[1], 1 - crop[0], crop[3] };
    }

    /** The largest crop with this shape around the middle of the current one; {@code shape} is in frame units. */
    void fitCrop(float shape) {
        float width = Math.min(1, shape);
        float height = width / shape;
        float x = clamp((crop[0] + crop[2]) / 2, width / 2, 1 - width / 2);
        float y = clamp((crop[1] + crop[3]) / 2, height / 2, 1 - height / 2);
        crop = new float[] { x - width / 2, y - height / 2, x + width / 2, y + height / 2 };
    }

    /**
     * The crop after dragging it by (dx, dy).
     * @param sides which sides move: 1 left, 2 top, 4 right, 8 bottom; 0 moves all of it
     * @param shape width / height to keep in frame units, or 0 for any
     */
    static float[] drag(float[] from, int sides, float dx, float dy, float shape) {
        float[] to = from.clone();
        if (sides == 0) {
            dx = clamp(dx, -from[0], 1 - from[2]);
            dy = clamp(dy, -from[1], 1 - from[3]);
            return new float[] { from[0] + dx, from[1] + dy, from[2] + dx, from[3] + dy };
        }
        if ((sides & 1) != 0) to[0] = clamp(from[0] + dx, 0, from[2] - MIN_CROP);
        if ((sides & 4) != 0) to[2] = clamp(from[2] + dx, from[0] + MIN_CROP, 1);
        if ((sides & 2) != 0) to[1] = clamp(from[1] + dy, 0, from[3] - MIN_CROP);
        if ((sides & 8) != 0) to[3] = clamp(from[3] + dy, from[1] + MIN_CROP, 1);
        if (shape <= 0) return to;
        // Keep the shape: the opposite corner stays, and the room up to the frame's edge limits the size.
        boolean left = (sides & 1) != 0;
        boolean top = (sides & 2) != 0;
        float roomX = left ? from[2] : 1 - from[0];
        float roomY = top ? from[3] : 1 - from[1];
        boolean widthLeads = (sides & 5) != 0;
        float width = widthLeads ? to[2] - to[0] : (to[3] - to[1]) * shape;
        width = Math.min(Math.max(width, Math.max(MIN_CROP, MIN_CROP * shape)), Math.min(roomX, roomY * shape));
        float height = width / shape;
        if (left) to[0] = from[2] - width; else to[2] = (to[0] = from[0]) + width;
        if (top) to[1] = from[3] - height; else to[3] = (to[1] = from[1]) + height;
        return to;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
