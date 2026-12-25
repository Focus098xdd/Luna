# Make your own widget

A Luna widget is a small Android app of your own. You write one class that draws; Luna lists it in its widget gallery
and shows it on the home screen, next to Luna's own widgets.

Your code runs in your app, not in Luna: Luna asks it for a picture and tells it about taps. So a mistake in a widget
can't crash Luna, and a widget gets none of Luna's permissions.

## Quick start

The finished example is [`module/widget-sample`](../widget-sample), a widget that counts glasses of water. From the
Luna folder, with a device connected:

```sh
./gradlew :module:widget-sample:installDebug
```

Then in Luna: hold an empty place on the home screen → **Add Widget** → **Water**.

The easiest way to start your own is to change
[`WaterWidget.java`](../widget-sample/src/main/java/com/example/waterwidget/WaterWidget.java) and install it again.

## In a project of your own

You need Android Studio, and `minSdk` 26 or higher.

**1. Add the library.** Build it in the Luna folder:

```sh
./gradlew :module:widget:assembleRelease
```

Copy `module/widget/build/outputs/aar/widget-release.aar` into your app's `libs` folder, and add to its
`build.gradle`:

```groovy
dependencies {
    implementation files('libs/widget-release.aar')
}
```

**2. Write the widget.** Java or Kotlin, both work.

```java
public class HelloWidget extends LunaWidget {
    @Override protected void onDraw(WidgetCanvas c) {
        c.background(c.cardColor);
        c.text("Hello", 20, 50, c.width - 40, 28, c.textColor, true, Paint.Align.LEFT);
    }
}
```

```kotlin
class HelloWidget : LunaWidget() {
    override fun onDraw(c: WidgetCanvas) {
        c.background(c.cardColor)
        c.text("Hello", 20f, 50f, c.width - 40f, 28f, c.textColor, true, Paint.Align.LEFT)
    }
}
```

**3. Declare it** inside `<application>` in `AndroidManifest.xml`:

```xml
<provider
    android:name=".HelloWidget"
    android:authorities="${applicationId}.hello"
    android:description="@string/hello_description"
    android:exported="true"
    android:icon="@drawable/ic_hello"
    android:label="@string/hello">
    <intent-filter>
        <action android:name="io.github.focus098xdd.luna.action.WIDGET" />
    </intent-filter>
    <meta-data
        android:name="io.github.focus098xdd.luna.widget.sizes"
        android:value="small,medium" />
</provider>
```

| Part | What it does |
|---|---|
| `label`, `description`, `icon` | What Luna's gallery shows. The description must be a `@string` |
| `authorities` | A name no other app uses. `${applicationId}.` in front takes care of that |
| `exported="true"` | Lets Luna reach the widget. Other apps are refused by the library |
| `sizes` | Any of `small`, `medium`, `large`. Leave the `<meta-data>` out for all three |

**4. Install the app** and open Luna's widget gallery. The app needs no screen of its own (in Android Studio, set
Run → Edit Configurations → Launch to **Nothing**). For several widgets in one app, write a class and a `<provider>`
for each.

## Drawing

Everything is in **widget units**, never pixels. Luna scales the drawing to the device and rounds the corners.

| Size | Units (width × height) |
|---|---|
| `SMALL` | 240 × 240 |
| `MEDIUM` | 480 × 240 |
| `LARGE` | 480 × 552 |

Good values: 20 units of margin, 17 for small text, 20 to 28 for titles.

| In `WidgetCanvas` | What it is |
|---|---|
| `size`, `width`, `height` | Which size to draw. Use them to show more on a bigger widget |
| `cardColor`, `textColor`, `secondaryColor` | The colors of Luna's own widgets, right in light and dark |
| `dark` | True in Luna's dark theme, for choosing colors of your own |
| `preview` | True in the gallery: draw sample content if you have none yet |
| `id` | Stays the same for one placed widget, to keep settings per widget |
| `background(color)` | Fills the widget |
| `text(text, x, baseline, maxWidth, textSize, color, bold, align)` | One line, cut with "…" |
| `paragraph(text, area, textSize, color, bold)` | Several lines, cut with "…" |
| `icon(drawable, x, y, iconSize, color)` | A drawable of your app in one color, centered on (x, y) |
| `fill(color)`, `stroke(color, lineWidth)` | Paints for drawing shapes |
| `canvas` | Android's own [`Canvas`](https://developer.android.com/reference/android/graphics/Canvas), in the same units: circles, paths, bitmaps and everything else |

```java
c.canvas.drawCircle(120, 120, 60, c.fill(0xFFFF9500));
c.canvas.drawLine(20, 200, 220, 200, c.stroke(c.secondaryColor, 4));
```

## Taps

```java
@Override protected Intent onTap(String id, WidgetSize size, float x, float y) {
    if (x > size.width - 80 && y > size.height - 80) {
        // a button in the bottom right corner: change something; Luna asks for a new picture afterwards
        return null;
    }
    return new Intent(getContext(), MainActivity.class); // or open one of your screens
}
```

Open screens by returning the intent, not with `startActivity`: Android blocks that from the background. Holding the
widget always opens Luna's own menu.

## Keeping it up to date

Luna asks for a picture when the widget comes on screen and after a tap. For anything else:

- **On a timer**, while the widget is visible. At least 1000 (one second); use the longest time that works.

  ```java
  @Override protected long updateMillis() {
      return 60_000;
  }
  ```

- **When something changed**, from anywhere in your app:

  ```java
  LunaWidget.update(context, HelloWidget.class);
  ```

There are no animations: each update is one picture.

## Good to know

- `onDraw`, `onTap` and `updateMillis` run one at a time on a background thread. Reading a file is fine there. For
  downloads, show what you saved last, download in the background, and then call `LunaWidget.update`.
- Android can end your app at any time and Luna starts it again when needed. Save what must last, for example in
  `SharedPreferences`; don't keep it in a field.
- `getContext()` gives your app's context.
- Text is drawn in the device's font. For another one, draw on `canvas` with a `Paint` of your own.

## If it doesn't work

| What you see | What to check |
|---|---|
| Not in the gallery | The `<intent-filter>` action, `exported="true"`, and that the gallery was opened again after installing. Luna must be a version with custom widgets |
| "This widget isn't working now." | An error in your code. See it with `adb logcat -s LunaWidget` |
| "This widget's app isn't installed." | The app was removed, or the class was renamed: remove the widget and add it again |
| An old picture | Call `LunaWidget.update` after changing something |

## How it works inside

`LunaWidget` is a `ContentProvider` without data. Luna finds providers with the action above
(`WidgetCatalog.entries`), and `CustomWidgetView` calls `draw` and `tap` on them ([`WidgetContract`](src/main/java/io/github/focus098xdd/luna/widget/WidgetContract.java)
lists what goes back and forth). `update` is Android's `notifyChange`.
