package com.example.luna.feature.link

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter

object QrCodes {
    /** The code with its white margin, one cell per module. */
    internal fun create(text: String): BitMatrix =
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))

    /** The code as a picture, one pixel per module: scale it up without smoothing. Always dark on white, for cameras. */
    @JvmStatic fun picture(text: String): Bitmap {
        val code = create(text)
        val pixels = IntArray(code.width * code.height) { if (code[it % code.width, it / code.width]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, code.width, code.height, Bitmap.Config.ARGB_8888)
    }

    /** The text of a QR code in a camera picture's brightness values, or null. */
    internal fun read(brightness: ByteArray, rowStride: Int, width: Int, height: Int): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(PlanarYUVLuminanceSource(brightness, rowStride, height, 0, 0, width, height, false))), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (e: ReaderException) {
        null
    }
}
