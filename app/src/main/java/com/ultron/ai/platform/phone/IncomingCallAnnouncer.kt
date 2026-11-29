package com.ultron.ai.platform.phone

import android.Manifest
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.ultron.ai.core.diagnostics.DiagnosticsLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Says who is calling while the phone rings. The number comes from Android's phone-state broadcast, which only includes it when
 * READ_CALL_LOG (and READ_PHONE_STATE) are granted; the name comes from the user's own contacts (READ_CONTACTS). If Android
 * gives no number, ULTRON says exactly that. Announced once per ring; nothing is stored.
 */
class IncomingCallAnnouncer(
    private val app: Application,
    private val diagnostics: DiagnosticsLog,
    private val scope: CoroutineScope,
    private val speak: (String) -> Unit,
) {
    private var announced = false
    private var waitJob: Job? = null

    fun start() {
        val rx = object : BroadcastReceiver() {
            @Suppress("DEPRECATION")
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
                when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                    TelephonyManager.EXTRA_STATE_RINGING -> onRinging(intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER))
                    else -> { announced = false; waitJob?.cancel() } // answered / ended: re-arm for the next call
                }
            }
        }
        try { ContextCompat.registerReceiver(app, rx, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED) }
        catch (e: Exception) { diagnostics.log("phone", "caller receiver failed ${e.javaClass.simpleName}") }
    }

    private fun granted(p: String) = ContextCompat.checkSelfPermission(app, p) == PackageManager.PERMISSION_GRANTED

    private fun onRinging(number: String?) {
        if (announced) return
        if (!number.isNullOrBlank()) { announced = true; waitJob?.cancel(); say(number); return }
        // Android sends the ring twice: first without the number. Wait briefly for the second before saying it is unknown.
        waitJob?.cancel()
        waitJob = scope.launch {
            delay(1500)
            if (!announced) { announced = true; say(null) }
        }
    }

    private fun say(number: String?) {
        val text = when {
            number == null -> "Koi call aa rahi hai. Android ne number nahi diya" + if (!granted(Manifest.permission.READ_CALL_LOG)) ", call log ki permission nahi mili." else "."
            else -> (nameFor(number)?.let { "$it ki call aa rahi hai." } ?: "${number.filter { it.isDigit() || it == '+' }.toList().joinToString(" ")} number se call aa rahi hai.")
        }
        diagnostics.log("phone", "incoming call announced (name resolved=${number != null && nameFor(number) != null})")
        speak(text)
    }

    private fun nameFor(number: String): String? {
        if (!granted(Manifest.permission.READ_CONTACTS)) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            app.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) { null }
    }
}
