package io.github.focus098xdd.luna.widget;

/** What Luna and a widget say to each other. Only Luna and {@link LunaWidget} need this. */
public final class WidgetContract {
    public static final String LUNA_PACKAGE = "io.github.focus098xdd.luna";
    /** The intent filter action that makes a provider a Luna widget. */
    public static final String ACTION = "io.github.focus098xdd.luna.action.WIDGET";
    /** Manifest meta-data: the sizes the widget comes in, such as "small,medium". All three without it. */
    public static final String META_SIZES = "io.github.focus098xdd.luna.widget.sizes";

    /** Asks for a picture. Answers PICTURE and UPDATE_MILLIS, or ERROR. */
    public static final String DRAW = "draw";
    /** Reports a tap. Answers OPEN if the tap opens something, or ERROR. */
    public static final String TAP = "tap";

    public static final String ID = "id";
    public static final String SIZE = "size";
    /** The picture's width in pixels; the height follows from the size. */
    public static final String WIDTH = "width";
    public static final String DARK = "dark";
    public static final String PREVIEW = "preview";
    public static final String X = "x";
    public static final String Y = "y";

    public static final String PICTURE = "picture";
    public static final String UPDATE_MILLIS = "updateMillis";
    public static final String OPEN = "open";
    public static final String ERROR = "error";

    private WidgetContract() { }
}
