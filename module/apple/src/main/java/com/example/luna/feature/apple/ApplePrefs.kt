package com.example.luna.feature.apple

import android.content.Context

/** The switches of Luna Settings → Apple devices. */
object ApplePrefs {
    const val AIRPODS = "airpods"
    const val EAR_DETECTION = "ear_detection"
    const val AIRPLAY = "airplay"
    const val AIRPLAY_CODE = "airplay_code"

    private fun prefs(context: Context) = context.getSharedPreferences("luna_apple", Context.MODE_PRIVATE)

    /** Everything is on by default except AirPlay, which opens a server to the network. */
    @JvmStatic fun isOn(context: Context, key: String) = prefs(context).getBoolean(key, key != AIRPLAY)

    @JvmStatic fun set(context: Context, key: String, on: Boolean) = prefs(context).edit().putBoolean(key, on).apply()
}
