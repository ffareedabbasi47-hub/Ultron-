package com.ultron.ai.platform.battery

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings

/** Real phone facts read from Android system services. A value Android refuses to give is reported as "pata nahi", never guessed. */
class DeviceStatusReader(private val ctx: Context) {
    data class Battery(val percent: Int, val charging: Boolean, val tempC: Float?)

    fun battery(): Battery? = try {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val temp = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        if (level < 0 || scale <= 0) null
        else Battery(level * 100 / scale, status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL, if (temp == Int.MIN_VALUE) null else temp / 10f)
    } catch (_: Exception) { null }

    fun powerSaveOn(): Boolean? = try { ctx.getSystemService(PowerManager::class.java)?.isPowerSaveMode } catch (_: Exception) { null }

    fun online(): Boolean = try {
        (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.let { cm ->
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } ?: false
    } catch (_: Exception) { false }

    private fun <T> safe(block: () -> T): T? = try { block() } catch (_: Exception) { null }

    /** One compact, factual summary for the Live model (and the user). */
    fun summary(): String {
        val b = battery()
        val lines = ArrayList<String>()
        lines.add("Battery: " + (b?.let { "${it.percent}% (${if (it.charging) "charging" else "not charging"})" + (it.tempC?.let { t -> ", ${"%.1f".format(t)} C" } ?: "") } ?: "pata nahi"))
        lines.add("Battery saver: " + (powerSaveOn()?.let { if (it) "on" else "off" } ?: "pata nahi"))
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = safe { cm?.getNetworkCapabilities(cm.activeNetwork) }
        val net = when {
            caps == null -> "koi internet nahi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi se connected"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data se connected"
            else -> "connected"
        }
        lines.add("Internet: $net")
        lines.add("Bluetooth: " + (safe { android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled }?.let { if (it) "on" else "off" } ?: "pata nahi (adapter/permission)"))
        lines.add("Airplane mode: " + (safe { Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON) == 1 }?.let { if (it) "on" else "off" } ?: "pata nahi"))
        lines.add("Location: " + (safe { ctx.getSystemService(android.location.LocationManager::class.java)?.isLocationEnabled }?.let { if (it) "on" else "off" } ?: "pata nahi"))
        lines.add("Do not disturb: " + (safe { ctx.getSystemService(NotificationManager::class.java)?.currentInterruptionFilter }?.let { if (it == NotificationManager.INTERRUPTION_FILTER_ALL) "off" else "on" } ?: "pata nahi"))
        lines.add("Screen: " + (safe { ctx.getSystemService(PowerManager::class.java)?.isInteractive }?.let { if (it) "on" else "off" } ?: "pata nahi"))
        val am = ctx.getSystemService(AudioManager::class.java)
        val vol = safe { am?.let { (it.getStreamVolume(AudioManager.STREAM_MUSIC) * 100) / it.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) } }
        lines.add("Media volume: " + (vol?.let { "$it%" } ?: "pata nahi") + ", media playing: " + (safe { am?.isMusicActive }?.let { if (it) "haan" else "nahi" } ?: "pata nahi"))
        lines.add("Brightness: " + (safe { Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255 }?.let { "$it%" } ?: "pata nahi"))
        val mem = safe { ActivityManager.MemoryInfo().also { ctx.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) } }
        lines.add("RAM: " + (mem?.let { "${it.availMem / 1_048_576} MB free of ${it.totalMem / 1_048_576} MB" + if (it.lowMemory) " (LOW MEMORY)" else "" } ?: "pata nahi"))
        lines.add("Storage: " + (safe { StatFs(Environment.getDataDirectory().path).let { "${it.availableBytes / 1_073_741_824} GB free of ${it.totalBytes / 1_073_741_824} GB" } } ?: "pata nahi"))
        lines.add("Uptime: " + "${SystemClock.elapsedRealtime() / 3_600_000} hours since boot")
        return lines.joinToString("\n")
    }
}
