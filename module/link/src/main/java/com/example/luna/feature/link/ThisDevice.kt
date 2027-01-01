package com.example.luna.feature.link

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.example.luna.common.Peer
import java.io.File
import org.json.JSONObject

/** What this device tells and shares: battery and network always; files and the screen only when switched on. */
internal class ThisDevice(private val context: Context) : LinkHost {
    override fun status(): JSONObject {
        val battery = context.getSystemService(BatteryManager::class.java)
        val (network, signal) = network()
        return JSONObject()
            .put("battery", battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).put("charging", battery.isCharging)
            .put("network", network).put("signal", signal)
            .put("model", if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL else "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}")
            .put("tablet", context.resources.configuration.smallestScreenWidthDp >= 600)
            .put("files", files() != null).put("screen", sharesScreen())
    }

    @Suppress("DEPRECATION") // the newer signal level needs Android 11
    private fun network(): Pair<String, Int> {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val now = manager.activeNetwork?.let(manager::getNetworkCapabilities) ?: return "none" to -1
        return when {
            now.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> {
                val strength = if (Build.VERSION.SDK_INT >= 29) now.signalStrength else NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED
                "wifi" to if (strength == Int.MIN_VALUE) -1 else WifiManager.calculateSignalLevel(strength, 5)
            }
            now.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile" to -1
            now.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "cable" to -1
            else -> "none" to -1
        }
    }

    @Suppress("DEPRECATION") // the whole shared storage, which the user allowed
    override fun files(): File? =
        if (LunaConnect.sharesFiles(context) && canUseFiles(context)) Environment.getExternalStorageDirectory() else null

    private fun sharesScreen() = LunaConnect.sharesScreen(context) && LunaConnect.input != null

    override fun shareScreen(peer: Peer, connection: LinkConnection, begin: () -> Unit): Boolean {
        val input = LunaConnect.input ?: return false
        return LunaConnect.sharesScreen(context) && ScreenShare.run(context, peer, connection, input, begin)
    }

    companion object {
        fun canUseFiles(context: Context): Boolean =
            if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
            else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

        /** Android 11+: the page where the user allows it. */
        fun filesPage(context: Context): Intent? = if (Build.VERSION.SDK_INT < 30) null
            else Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))
    }
}
