package com.ultron.ai.platform.battery

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ultron.ai.domain.battery.BatteryAlert
import com.ultron.ai.domain.battery.BatteryAlertKind
import com.ultron.ai.domain.battery.BatteryAlertPolicy
import com.ultron.ai.core.diagnostics.DiagnosticsLog
import kotlinx.coroutines.launch

/**
 * Battery alerts that work offline: the phone's own battery broadcast + local TTS + a notification. Alerts are not spoken during a
 * real phone call (notification only). The 45% alert asks [enableSaver] to turn Battery Saver on and then reports what
 * Android's PowerManager really says; it never claims "on" without that confirmation.
 */
class BatteryMonitor(
    private val app: Application,
    private val reader: DeviceStatusReader,
    private val diagnostics: DiagnosticsLog,
    private val speak: (String) -> Unit,
    private val enableSaver: suspend () -> Boolean,
    private val scope: kotlinx.coroutines.CoroutineScope,
) {
    private val policy = BatteryAlertPolicy()
    private var started = false

    fun start() {
        if (started) return
        started = true
        val rx = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { check() }
        }
        try { ContextCompat.registerReceiver(app, rx, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED) }
        catch (e: Exception) { diagnostics.log("battery", "receiver failed ${e.javaClass.simpleName}") }
    }

    private fun inRealCall(): Boolean = try {
        app.getSystemService(AudioManager::class.java)?.mode.let { it == AudioManager.MODE_IN_CALL || it == AudioManager.MODE_RINGTONE }
    } catch (_: Exception) { false }

    private fun check() {
        val b = reader.battery() ?: return
        val alert = policy.onReading(b.percent, b.charging) ?: return
        diagnostics.log("battery", "alert ${alert.kind} at ${b.percent}% charging=${b.charging}")
        notify(alert)
        if (inRealCall()) return
        if (alert.kind == BatteryAlertKind.SAVER_45) {
            if (reader.powerSaveOn() == true) { speak(alert.text + " Battery saver pehle se on hai."); return }
            speak(alert.text + " Battery saver on karne ki koshish kar raha hu.")
            scope.launch {
                enableSaver()
                kotlinx.coroutines.delay(900)
                when (reader.powerSaveOn()) {
                    true -> speak("Battery saver on ho gaya.")
                    false -> speak("Battery saver khud on nahi ho paya. Settings khol di hai, ek tap se on kar lo.")
                    null -> speak("Battery saver ki sthiti Android se pata nahi chali.")
                }
            }
        } else speak(alert.text)
    }

    private fun notify(a: BatteryAlert) {
        try {
            val nm = app.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH) == null) nm.createNotificationChannel(NotificationChannel(CH, "ULTRON battery alerts", NotificationManager.IMPORTANCE_HIGH))
            nm.notify(NOTIF_BASE + a.kind.ordinal, NotificationCompat.Builder(app, CH).setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
                .setContentTitle("ULTRON: battery").setContentText(a.text).setAutoCancel(true).build())
        } catch (_: Exception) { /* notification permission denied: the spoken alert still happens */ }
    }

    private companion object { const val CH = "ultron_battery"; const val NOTIF_BASE = 4200 }
}
