package com.example.luna.feature.apple

import android.content.Context
import android.os.Build
import android.provider.Settings

/** The switches of Luna Settings → Apple devices. */
object ApplePrefs {
    const val AIRPODS = "airpods"
    const val EAR_DETECTION = "ear_detection"
    const val AIRPLAY = "airplay"
    const val AIRPLAY_CODE = "airplay_code"

    private const val AIRPLAY_NAME = "airplay_name"
    /** A network service name holds 63 bytes, and AirPlay puts 13 of its own before this one. */
    private const val MAX_NAME_BYTES = 50

    private fun prefs(context: Context) = context.getSharedPreferences("luna_apple", Context.MODE_PRIVATE)

    /** Everything is on by default except AirPlay, which opens a server to the network. */
    @JvmStatic fun isOn(context: Context, key: String) = prefs(context).getBoolean(key, key != AIRPLAY)

    @JvmStatic fun set(context: Context, key: String, on: Boolean) = prefs(context).edit().putBoolean(key, on).apply()

    /** The name iPhones, iPads and Macs show: the chosen one, or else the device's. */
    @JvmStatic fun airPlayName(context: Context): String = fitName(prefs(context).getString(AIRPLAY_NAME, null)
        ?: Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) ?: Build.MODEL)

    /** Blank goes back to the device's name. */
    @JvmStatic fun setAirPlayName(context: Context, name: String) =
        prefs(context).edit().putString(AIRPLAY_NAME, fitName(name).ifEmpty { null }).apply()

    /** [name] on one line, cut to what fits without splitting a character. */
    internal fun fitName(name: String): String {
        val line = name.replace(Regex("\\s+"), " ").trim()
        var end = 0
        var bytes = 0
        while (end < line.length) {
            val next = line.offsetByCodePoints(end, 1)
            bytes += line.substring(end, next).toByteArray().size
            if (bytes > MAX_NAME_BYTES) break
            end = next
        }
        return line.substring(0, end).trim()
    }
}
