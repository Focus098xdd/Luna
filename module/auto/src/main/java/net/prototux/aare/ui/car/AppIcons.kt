package net.prototux.aare.ui.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.core.graphics.drawable.toBitmap

/** Every app icon's shape: a square with corners of 22 percent, like iOS. */
internal val AppIconShape = RoundedCornerShape(22)

/** A full square icon for [AppIconShape] to round, instead of the phone's own mask (often a circle). */
internal fun Drawable.toAppIcon(px: Int): Bitmap {
    val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.WHITE)
    if (this is AdaptiveIconDrawable) {
        // Its layers are drawn larger than the icon: the phone's mask normally cuts the rest off.
        val extra = (px * AdaptiveIconDrawable.getExtraInsetFraction()).toInt()
        listOfNotNull(background, foreground).forEach { it.setBounds(-extra, -extra, px + extra, px + extra); it.draw(canvas) }
        return out
    }
    val icon = toBitmap(px, px)
    if (icon.getPixel(0, 0) ushr 24 == 255) return icon // already a full square
    val inset = px / 10
    setBounds(inset, inset, px - inset, px - inset)
    draw(canvas)
    return out
}
