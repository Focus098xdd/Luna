package io.github.focus098xdd.luna.widget;

/** The sizes a widget can have on Luna's home screen, in the units you draw with. */
public enum WidgetSize {
    SMALL(240, 240),
    MEDIUM(480, 240),
    LARGE(480, 552);

    public final int width;
    public final int height;

    WidgetSize(int width, int height) {
        this.width = width;
        this.height = height;
    }
}
