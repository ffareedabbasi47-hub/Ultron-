package com.ultron.ai.platform.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.ultron.ai.domain.home.HomeSwitch
import com.ultron.ai.domain.home.HomeWire
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class HomeResult(val ok: Boolean, val message: String)

/**
 * Controls the ESP32 "Maya Home" relay box over its own Wi-Fi (default http://192.168.4.1). Requests are bound to the phone's
 * Wi-Fi network, so mobile data (Gemini) keeps working while the phone is joined to the box's no-internet Wi-Fi.
 * Every result reflects a real HTTP answer from the box; nothing is assumed.
 */
class HomeController(private val context: Context, private val http: OkHttpClient, private val scope: kotlinx.coroutines.CoroutineScope) {
    private val prefs = context.getSharedPreferences("ultron_home", Context.MODE_PRIVATE)
    private val _switches = MutableStateFlow(HomeWire.decode(prefs.getString("switches", null)))
    val switches: StateFlow<List<HomeSwitch>> = _switches
    private val _states = MutableStateFlow<Map<Int, Boolean>>(emptyMap())
    val states: StateFlow<Map<Int, Boolean>> = _states

    var host: String
        get() = prefs.getString("host", HomeWire.DEFAULT_HOST)?.takeIf(HomeWire::isSafeHost) ?: HomeWire.DEFAULT_HOST
        set(v) { prefs.edit().putString("host", v.trim().takeIf(HomeWire::isSafeHost) ?: HomeWire.DEFAULT_HOST).apply() }
    /** The box password (private app storage, never logged). Empty = not set. */
    var password: String
        get() = prefs.getString("pw", "") ?: ""
        set(v) { prefs.edit().putString("pw", v).apply() }

    fun saveSwitches(list: List<HomeSwitch>) {
        val clean = list.filter { it.relay in 1..HomeWire.RELAYS && it.name.isNotBlank() }.distinctBy { it.relay }.sortedBy { it.relay }
        prefs.edit().putString("switches", HomeWire.encode(clean)).apply(); _switches.value = clean
    }

    private fun client(): OkHttpClient {
        val b = http.newBuilder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(8, TimeUnit.SECONDS)
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val wifi = cm?.allNetworks?.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
            if (wifi != null) b.socketFactory(wifi.socketFactory)
        } catch (_: Exception) { /* no network binding: plain client */ }
        return b.build()
    }

    private suspend fun call(url: String): HomeResult = withContext(Dispatchers.IO) {
        val pw = password
        if (pw.isEmpty()) return@withContext HomeResult(false, "Box ka password set nahi hai. Home Control screen me password daalo.")
        try {
            client().newCall(Request.Builder().url(url).header("Authorization", "Bearer $pw").build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                when {
                    r.code == 401 -> HomeResult(false, "Box ne password reject kiya. Password galat hai.")
                    !r.isSuccessful -> HomeResult(false, "Box ne error diya (HTTP ${r.code}).")
                    else -> { HomeWire.parseStates(body)?.let { _states.value = it }; HomeResult(true, body) }
                }
            }
        } catch (e: IOException) {
            HomeResult(false, "Box se connect nahi ho paya. Phone ko ESP32 ke Wi-Fi (Maya-Home) se jodo aur box on rakho.")
        }
    }

    suspend fun refresh(): HomeResult = call(HomeWire.statusUrl(host))

    /** True only if the box's own reply shows the relay in the requested state. */
    suspend fun set(relay: Int, on: Boolean): HomeResult {
        val r = call(HomeWire.switchUrl(host, relay, on))
        if (!r.ok) return r
        val now = _states.value[relay] ?: return HomeResult(false, "Box ka jawab samajh nahi aaya, state pakki nahi.")
        return if (now == on) HomeResult(true, if (on) "on" else "off") else HomeResult(false, "Box ne command liya par switch ${if (on) "on" else "off"} nahi dikha raha.")
    }

    suspend fun setAll(on: Boolean): HomeResult {
        val r = call(HomeWire.allUrl(host, on))
        if (!r.ok) return r
        val st = _states.value
        return if (st.isNotEmpty() && st.values.all { it == on }) HomeResult(true, if (on) "on" else "off") else HomeResult(false, "Box ne sab switch ${if (on) "on" else "off"} hone ki pushti nahi ki.")
    }

    /** Spoken/tool-facing name-based control. Unknown or ambiguous names are refused with the list of real names. */
    suspend fun controlByName(name: String, on: Boolean): String {
        if (sceneJob != null) { sceneJob?.cancelAndJoin(); sceneJob = null; _scene.value = null }
        val list = _switches.value
        if (list.isEmpty()) return "Koi switch save nahi hai. User ko Home Control screen me switch ke naam daalne ko bolo."
        if (HomeWire.normalize(name) in setOf("all", "sab", "saare", "sabhi", "everything")) {
            val r = setAll(on); return if (r.ok) "Sab switch ${if (on) "on" else "off"} ho gaye (box ne confirm kiya)." else "Nahi hua: ${r.message}"
        }
        val sw = HomeWire.match(name, list) ?: return "Switch \"$name\" pakka nahi mila. Saved naam: ${list.joinToString { it.name }}. Kuch kiya nahi."
        val r = set(sw.relay, on)
        return if (r.ok) "${sw.name} ${if (on) "on" else "off"} ho gaya (box ne confirm kiya)." else "${sw.name} nahi badla: ${r.message}"
    }

    @Volatile private var sceneJob: kotlinx.coroutines.Job? = null
    private val _scene = MutableStateFlow<String?>(null)
    val scene: StateFlow<String?> = _scene

    /** Start an animated party mood on the user's NAMED switches. Steps never faster than the safe minimum; auto-stops after 30 min or on repeated box errors. */
    fun startScene(sceneName: String, speed: String?): String {
        val list = _switches.value
        if (list.isEmpty()) return "Koi switch save nahi hai, mahol nahi ban sakta. Home Control me naam daalo."
        val sc = com.ultron.ai.domain.home.HomeScenes.parse(sceneName)
            ?: return "Mahol \"$sceneName\" nahi hai. Ye hain: " + com.ultron.ai.domain.home.HomeScenes.Scene.values().joinToString { it.key }
        val relays = list.map { it.relay }
        val frames = com.ultron.ai.domain.home.HomeScenes.frames(sc, relays)
        val step = com.ultron.ai.domain.home.HomeScenes.stepMs(speed)
        sceneJob?.cancel()
        _scene.value = sc.key
        sceneJob = scope.launch {
            var fails = 0; val t0 = System.currentTimeMillis(); var cur = emptySet<Int>(); var i = 0
            while (isActive && System.currentTimeMillis() - t0 < com.ultron.ai.domain.home.HomeScenes.MAX_RUN_MS && fails < 3) {
                val f = frames[i++ % frames.size]
                var ok = true
                for (rl in relays) { val want = rl in f; if (want != (rl in cur)) { if (!set(rl, want).ok) ok = false } }
                if (ok) { cur = f; fails = 0 } else fails++
                delay(step)
            }
            if (fails >= 3) { _scene.value = null; return@launch } // box unreachable: stop honestly (the screen shows the state)
            allOffQuiet(relays); _scene.value = null
        }
        return "${sc.label} shuru (${step / 1000.0}s ke step). Band karne ko bolo \"mahol band\"."
    }

    private suspend fun allOffQuiet(relays: List<Int>) { for (r in relays) set(r, false) }

    /** Stops the running mood and switches the named switches off. */
    suspend fun stopScene(): String {
        val job = sceneJob ?: return "Abhi koi mahol chal nahi raha."
        job.cancelAndJoin(); sceneJob = null; _scene.value = null
        val r = setAll(false)
        return if (r.ok) "Mahol band, sab switch off (box ne confirm kiya)." else "Mahol ruk gaya par switch off confirm nahi hue: ${r.message}"
    }

    suspend fun statusText(): String {
        val list = _switches.value
        if (list.isEmpty()) return "Koi switch save nahi hai."
        val r = refresh(); if (!r.ok) return "Status nahi mila: ${r.message}"
        val st = _states.value
        return list.joinToString { "${it.name}: ${if (st[it.relay] == true) "on" else "off"}" }
    }
}
