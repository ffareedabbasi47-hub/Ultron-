package com.ultron.ai

import android.app.Application
import com.ultron.ai.core.diagnostics.DiagnosticsLog
import com.ultron.ai.core.diagnostics.LatencyStats
import com.ultron.ai.core.security.SecureStore
import com.ultron.ai.data.ai.AIProvider
import com.ultron.ai.data.ai.GeminiDirectProvider
import com.ultron.ai.data.ai.AssistantEngine
import com.ultron.ai.data.db.UltronDatabase
import com.ultron.ai.data.settings.SettingsRepository
import com.ultron.ai.data.weather.WeatherRepository
import com.ultron.ai.domain.IdentityResponder
import com.ultron.ai.domain.SmallTalk
import com.ultron.ai.platform.actions.DeviceActionRunner
import com.ultron.ai.platform.reminders.ReminderScheduler
import com.ultron.ai.platform.vision.OcrEngine
import com.ultron.ai.platform.voice.SttController
import com.ultron.ai.platform.voice.TtsController
import com.ultron.ai.data.ai.TurnController
import com.ultron.ai.data.avatar.AvatarRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Manual dependency container (small app: no DI framework needed). */
class AppContainer(private val app: Application) {
    val diagnostics = DiagnosticsLog()
    val latency = LatencyStats()
    val secure = SecureStore(app)
    val settings = SettingsRepository(app, secure)
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    init { appScope.launch(Dispatchers.IO) { settings.migrateRemovedBackend() } }

    /** True if the encrypted DB had to be recreated because its Keystore key was lost. */
    @Volatile var databaseWasReset = false
    val db: UltronDatabase = UltronDatabase.open(app, secure) {
        databaseWasReset = true
        diagnostics.log("db", "keystore key lost: local database was recreated")
    }

    /** No logging interceptor is installed: request/response bodies are never logged. */
    val internet = com.ultron.ai.platform.net.InternetNetwork(app)
    val http: OkHttpClient = OkHttpClient.Builder().socketFactory(internet.socketFactory).dns(internet.dns).build()

    val geminiDirect = GeminiDirectProvider(settings, http, diagnostics)
    /** The one online provider: Google Gemini, called directly with the user's own API key. */
    val provider: AIProvider = geminiDirect
    val cloudVoice = com.ultron.ai.platform.voice.CloudVoice(settings, http, diagnostics, appScope)
    val tts = TtsController(app, diagnostics, latency, cloudVoice)
    val stt = SttController(app, diagnostics)
    val reminders = ReminderScheduler(app, db.reminders())
    val screenControl: com.ultron.ai.domain.ScreenControl = com.ultron.ai.platform.accessibility.AccessibilityScreenControl()
    val broker = com.ultron.ai.platform.actions.ConfirmationBroker()
    val actions = DeviceActionRunner(app, db.memory(), reminders, tts, screenControl, broker)
    val identity = IdentityResponder(BuildConfig.CREATOR_NAME)
    val engine = AssistantEngine(db.conversations(), provider, settings, identity, SmallTalk(BuildConfig.CREATOR_NAME), actions, latency, diagnostics)
    val oneShot = com.ultron.ai.data.ai.GeminiOneShot(settings, http, diagnostics)
    init {
        actions.agent = com.ultron.ai.platform.actions.ScreenAgent(
            screenControl, oneShot, broker,
            openApp = { name -> actions.run(com.ultron.ai.domain.UltronAction.OpenApp(name)) },
            speak = { t -> val k = tts.beginSpeech(0L); tts.enqueue(k, t); tts.endSpeech(k) },
            diagnostics = diagnostics,
            screenConsent = { settings.settings.first().let { com.ultron.ai.domain.ConsentPolicy.canSendScreenText(it.cloudConsent, it.screenCloudConsent, settings.geminiKey() != null) } },
        )
    }
    /** Second agent: the voice agent hands coding jobs to it; it saves finished projects to the user's folder. */
    val builder = com.ultron.ai.platform.builder.BuilderAgent(
        app, appScope, settings, oneShot, db.workDocs(), com.ultron.ai.platform.builder.BuilderStore(app), diagnostics,
    ) { job -> notifyBuilder(job) }
    init { actions.builder = builder }

    private fun notifyBuilder(job: com.ultron.ai.platform.builder.BuildJob) {
        val ok = job.stage == com.ultron.ai.platform.builder.BuildStage.DONE
        val line = if (ok) "Builder ne kaam poora kar diya. ${job.files.size} files, ${job.where}." else "Builder fail hua: ${job.message}"
        try {
            val nm = app.getSystemService(android.app.NotificationManager::class.java)
            nm.createNotificationChannel(android.app.NotificationChannel("builder", "Builder agent", android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val pi = android.app.PendingIntent.getActivity(app, 7, android.content.Intent(app, MainActivity::class.java), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(9000 + (job.id % 1000).toInt(), androidx.core.app.NotificationCompat.Builder(app, "builder")
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(if (ok) "Project ready" else "Builder fail")
                .setContentText(line).setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(line))
                .setContentIntent(pi).setAutoCancel(true).build())
        } catch (_: Exception) { /* notification permission may be off: the Builder screen still shows the result */ }
        if (!liveCall.isActive) { val k = tts.beginSpeech(0L); tts.enqueue(k, line); tts.endSpeech(k) }
    }
    val deviceLocation = com.ultron.ai.platform.location.DeviceLocation(app)
    val weather = WeatherRepository(settings, http, diagnostics, location = { deviceLocation.place() })
    val ocr = OcrEngine(app)
    val avatars = AvatarRepository(app, http, diagnostics)

    /** Text handed from another screen (Home composer, Scan) to the Chat screen. */
    val pendingPrompt = MutableStateFlow<PendingPrompt?>(null)
    /** Set by the dock mic; Home consumes it and toggles listening there. */
    val micRequest = MutableStateFlow(false)
    /** Set by the assistant gesture / ASSIST intent: start live (never toggles it off). */
    val liveStartRequest = MutableStateFlow(false)
    /** Incremented when Home is tapped while already on Home: scroll to top. */
    val homeReselect = MutableStateFlow(0)

    /** Real, app-wide assistant state shown by the core animation on every screen. */
    val assistantState = MutableStateFlow(AssistantState.IDLE)

    val turns = TurnController(engine, tts, stt, settings, diagnostics, appScope, assistantState)

    init {
        appScope.launch { geminiDirect.prewarm() }
        // Revoking cloud consent cancels in-flight chat and blocks new requests (providers also check at call time).
        appScope.launch {
            var wasOn: Boolean? = null
            settings.settings.map { it.cloudConsent }.distinctUntilChanged().collect { on ->
                if (wasOn == true && !on) { turns.cancel(); liveStt.close() }
                if (wasOn != true && on) geminiDirect.prewarm()
                wasOn = on
            }
        }
    }

    val mic = com.ultron.ai.platform.live.MicCapture(app, diagnostics)
    val transcriber = com.ultron.ai.platform.live.GeminiTranscriber(settings, http, diagnostics)
    val liveStt = com.ultron.ai.platform.live.LiveTranscriber(settings, http, diagnostics, appScope)
    /** The one live-conversation owner (see LiveSessionEngine). */
    val personalWake: com.ultron.ai.platform.live.PersonalWake = com.ultron.ai.platform.live.PersonalWake(app, mic, diagnostics)
    val onnxWake: com.ultron.ai.platform.live.OnnxWake = com.ultron.ai.platform.live.OnnxWake(app, diagnostics)
    val webSearch: com.ultron.ai.platform.live.WebSearch = com.ultron.ai.platform.live.WebSearch(settings, http, diagnostics)
    /** Research is independent of the Live session: Google Search grounding first, Wikipedia as the second, keyless provider. */
    val research: com.ultron.ai.domain.research.ResearchEngine = com.ultron.ai.domain.research.ResearchEngine(
        listOf(com.ultron.ai.platform.live.GeminiGroundingProvider(webSearch), com.ultron.ai.platform.live.GoogleNewsProvider(http), com.ultron.ai.platform.live.DuckDuckGoProvider(http), com.ultron.ai.platform.live.WikipediaProvider(http)),
    )
    /** Real facts about this phone for the Capability Registry. */
    /** Real connectivity (an active network that reports internet capability). True when the check itself is unavailable. */
    fun networkIsUp(): Boolean = try {
        (app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)?.let { cm ->
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        } ?: true
    } catch (_: Exception) { true }

    suspend fun capabilityEnv(): com.ultron.ai.domain.CapabilityEnv {
        val s = settings.settings.first()
        fun granted(p: String) = androidx.core.content.ContextCompat.checkSelfPermission(app, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val wa = listOf("com.whatsapp", "com.whatsapp.w4b").any { pkg -> try { app.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false } }
        return com.ultron.ai.domain.CapabilityEnv(
            micPermission = granted(android.Manifest.permission.RECORD_AUDIO), cloudConsent = s.cloudConsent, geminiKey = settings.geminiKey() != null,
            liveCallEnabled = s.liveCall, wakeReady = personalWake.ready(com.ultron.ai.domain.wake.WakePhrase.HEY) || onnxWake.hasModelFiles(),
            contactsPermission = granted(android.Manifest.permission.READ_CONTACTS), callPermission = granted(android.Manifest.permission.CALL_PHONE),
            smsPermission = granted(android.Manifest.permission.SEND_SMS), whatsappInstalled = wa,
            networkAvailable = (app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)?.let { cm -> cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true } ?: true,
            liveLastError = liveCall.lastFailure,
            accessibilityOn = screenControl.isEnabled(), telephony = app.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY),
        )
    }

    val deviceStatus = com.ultron.ai.platform.battery.DeviceStatusReader(app)

    /** Offline battery alerts (spoken with the phone's own voice); Battery Saver is switched only through the user-enabled accessibility service. */
    val batteryMonitor = com.ultron.ai.platform.battery.BatteryMonitor(
        app, deviceStatus, diagnostics,
        speak = { text -> val k = tts.beginSpeech(0L); tts.enqueue(k, text); tts.endSpeech(k) },
        enableSaver = { actions.run(com.ultron.ai.domain.UltronAction.SetToggle(com.ultron.ai.domain.ToggleTarget.BATTERY_SAVER, true)).success },
        scope = appScope,
    )
    private val callerAnnouncer = com.ultron.ai.platform.phone.IncomingCallAnnouncer(app, diagnostics, appScope) { text -> val k = tts.beginSpeech(0L); tts.enqueue(k, text); tts.endSpeech(k) }
    init { callerAnnouncer.start() }
    @Volatile private var memorySnapshot: List<String> = emptyList()
    init {
        // Saved memories feed every AI prompt (voice, live, typed) so they are remembered in new chats.
        appScope.launch { db.memory().observeAll().collect { rows -> memorySnapshot = rows.map { it.text } } }
        com.ultron.ai.domain.Persona.memoryProvider = { memorySnapshot }
    }
    val home = com.ultron.ai.platform.home.HomeController(app, http, appScope)
    val moodTracker = com.ultron.ai.domain.mood.MoodTracker()
    init { actions.onOutcome = { ok -> moodTracker.record(ok, System.currentTimeMillis()) }; batteryMonitor.start() }

    private val toolDedupe = com.ultron.ai.domain.live.ToolDedupe()

    /** Phone-call style conversation (Gemini Live). Local actions requested by the model go through the same validated runner. */
    val liveCall: com.ultron.ai.platform.live.LiveCall = com.ultron.ai.platform.live.LiveCall(
        appScope, settings, http, diagnostics,
        runTool = { name, args ->
            val action: com.ultron.ai.domain.UltronAction? = when (name) {
                "open_app" -> args["name"]?.takeIf { it.isNotBlank() }?.let { com.ultron.ai.domain.UltronAction.OpenApp(it.take(60)) }
                "youtube_search" -> args["query"]?.takeIf { it.isNotBlank() }?.let { com.ultron.ai.domain.UltronAction.YouTubeSearch(it.take(120)) }
                "phone_toggle" -> {
                    val t = when (args["name"]?.lowercase()?.replace(" ", "_")) {
                        "wifi", "wi-fi" -> com.ultron.ai.domain.ToggleTarget.WIFI
                        "hotspot" -> com.ultron.ai.domain.ToggleTarget.HOTSPOT
                        "bluetooth" -> com.ultron.ai.domain.ToggleTarget.BLUETOOTH
                        "airplane" -> com.ultron.ai.domain.ToggleTarget.AIRPLANE
                        "mobile_data" -> com.ultron.ai.domain.ToggleTarget.MOBILE_DATA
                        "location" -> com.ultron.ai.domain.ToggleTarget.LOCATION
                        "nfc" -> com.ultron.ai.domain.ToggleTarget.NFC
                        "torch", "flashlight" -> com.ultron.ai.domain.ToggleTarget.TORCH
                        "battery_saver", "battery saver", "power_saving" -> com.ultron.ai.domain.ToggleTarget.BATTERY_SAVER
                        else -> null
                    }
                    val on = when (args["state"]?.lowercase()) { "on" -> true; "off" -> false; else -> null }
                    if (t != null && on != null) com.ultron.ai.domain.UltronAction.SetToggle(t, on) else null
                }
                "call_contact" -> args["name"]?.trim()?.takeIf { it.isNotEmpty() }?.let { com.ultron.ai.domain.UltronAction.CallContact(it.take(40)) }
                "call_number" -> args["number"]?.let { com.ultron.ai.domain.ContactMatcher.normalizeNumber(it) }?.let { com.ultron.ai.domain.UltronAction.CallNumber(it) }
                "send_message" -> {
                    val n = args["name"]?.trim().orEmpty(); val b = args["body"]?.trim().orEmpty()
                    if (n.isEmpty() || b.isEmpty()) null else com.ultron.ai.domain.UltronAction.SendMessage(n.take(40), b, args["channel"]?.lowercase()?.contains("whats") == true)
                }
                "set_alarm" -> {
                    val inMin = args["in_minutes"]?.toIntOrNull()
                    val h = args["hour"]?.toIntOrNull(); val m = args["minute"]?.toIntOrNull() ?: 0
                    if (inMin != null) com.ultron.ai.domain.UltronAction.SetAlarm(0, 0, false, inMin.coerceIn(1, 1440), emptyList(), false)
                    else if (h != null && h in 0..23 && m in 0..59) com.ultron.ai.domain.UltronAction.SetAlarm(h, m, false, null, emptyList(), args["tomorrow"]?.lowercase() == "true")
                    else null
                }
                "set_timer" -> args["seconds"]?.toIntOrNull()?.takeIf { it in 1..86400 }?.let { com.ultron.ai.domain.UltronAction.SetTimer(it) }
                "device_control" -> {
                    val v = args["value"]?.lowercase().orEmpty()
                    when (args["kind"]?.lowercase()) {
                        "volume_up" -> com.ultron.ai.domain.UltronAction.AdjustVolume(true)
                        "volume_down" -> com.ultron.ai.domain.UltronAction.AdjustVolume(false)
                        "brightness" -> v.toIntOrNull()?.takeIf { it in 1..100 }?.let { com.ultron.ai.domain.UltronAction.SetBrightness(it) }
                        "dnd" -> if (v == "on" || v == "off") com.ultron.ai.domain.UltronAction.SetDnd(v == "on") else null
                        "media" -> when (v) {
                            "play" -> com.ultron.ai.domain.MediaCmd.PLAY; "pause" -> com.ultron.ai.domain.MediaCmd.PAUSE
                            "next" -> com.ultron.ai.domain.MediaCmd.NEXT; "previous" -> com.ultron.ai.domain.MediaCmd.PREVIOUS
                            "close_youtube" -> com.ultron.ai.domain.MediaCmd.CLOSE_YOUTUBE; else -> null
                        }?.let { com.ultron.ai.domain.UltronAction.MediaControl(it) }
                        else -> null
                    }
                }
                "screen_click" -> args["label"]?.trim()?.takeIf { it.isNotEmpty() }?.let { com.ultron.ai.domain.UltronAction.Click(it.take(60)) }
                "screen_type" -> args["text"]?.takeIf { it.isNotEmpty() }?.let { com.ultron.ai.domain.UltronAction.TypeText(it.take(500)) }
                "screen_scroll" -> com.ultron.ai.domain.UltronAction.Scroll(args["direction"]?.lowercase() != "up")
                "screen_read" -> com.ultron.ai.domain.UltronAction.ReadScreen
                "screen_task" -> args["goal"]?.trim()?.takeIf { it.isNotEmpty() }?.let { com.ultron.ai.domain.UltronAction.ScreenTask(it.take(300)) }
                "remember" -> args["text"]?.trim()?.takeIf { it.isNotEmpty() }?.let { com.ultron.ai.domain.UltronAction.Remember(it.take(500)) }
                "build_project" -> args["brief"]?.takeIf { it.isNotBlank() }?.let { com.ultron.ai.domain.UltronAction.BuildProject(it.take(600)) }
                "set_reminder" -> args["text"]?.takeIf { it.isNotBlank() }?.let {
                    com.ultron.ai.domain.UltronAction.SetReminder(it.take(120), (args["minutes"]?.toIntOrNull() ?: 10).coerceIn(1, 1440))
                }
                else -> null
            }
            if (name == "web_search") {
                val q = args["query"]?.trim().orEmpty()
                if (q.isEmpty()) "No query." else when (val o = research.research(q)) {
                    is com.ultron.ai.domain.research.ResearchResult.Answer -> {
                        liveChat.addNote(com.ultron.ai.platform.live.WebSearch.format(o.result, o.provider)) // sources visible in Chat
                        "WEB RESULT via ${o.provider}${if (o.cached) " (cached)" else ""} (from the internet, tell the user it is from the web): " + o.result.summary + if (o.result.sources.isEmpty()) " [no sources returned: say it is unverified]" else ""
                    }
                    is com.ultron.ai.domain.research.ResearchResult.Unavailable ->
                        "SEARCH FAILED, no provider worked: " + o.attempts.joinToString("; ") { "${it.provider} -> ${it.outcome}" } + ". Tell the user honestly that no research happened and why. Never invent results."
                }
            } else if (name == "home_switch") {
                val st = args["state"]?.lowercase()
                if (st != "on" && st != "off") "state 'on' ya 'off' do." else home.controlByName(args["name"].orEmpty(), st == "on")
            } else if (name == "end_live") {
                appScope.launch { kotlinx.coroutines.delay(1500); live.endLiveToWake() } // let the goodbye finish first
                "Live ending now; wake word stays armed if available."
            } else if (name == "home_scene") {
                home.startScene(args["scene"].orEmpty(), args["speed"])
            } else if (name == "home_scene_stop") {
                home.stopScene()
            } else if (name == "home_status") {
                home.statusText()
            } else if (name == "my_capabilities") {
                val st = com.ultron.ai.domain.CapabilityRegistry.evaluate(capabilityEnv())
                com.ultron.ai.domain.CapabilityRegistry.describe(st, com.ultron.ai.domain.CapabilityRegistry.focusFor(args["topic"].orEmpty()))
            } else if (name == "set_mood") (com.ultron.ai.domain.mood.parseMoodName(args["mood"].orEmpty())?.let { moodTracker.choose(it, System.currentTimeMillis()); "mood set to ${it.label} for 3 minutes" } ?: "unknown mood; use angry, annoyed, normal, calm, focused, tired or charged") else if (name == "device_status") deviceStatus.summary() else if (name == "stop_listening") "ok" else if (action == null) "not supported or invalid arguments" else if (action is com.ultron.ai.domain.UltronAction.CallContact || action is com.ultron.ai.domain.UltronAction.CallNumber || action is com.ultron.ai.domain.UltronAction.SendMessage || action is com.ultron.ai.domain.UltronAction.SetAlarm) (if (!toolDedupe.allow(action.toString(), System.currentTimeMillis())) "ALREADY DONE a moment ago. Do NOT repeat it; tell the user it was already done." else actions.runPreConfirmed(action).message) else actions.run(action).message
        },
        onMouth = { cloudVoice.pushExternalMouth(it) },
        onFirstAudioMs = { latency.recordFirstAudio(it) },
    )
    init {
        liveCall.optionalTools = {
            buildSet {
                if (screenControl.isEnabled()) add("screen")
                if (home.switches.value.isNotEmpty()) add("home")
                add("wake")
            }
        }
    }
    val live: com.ultron.ai.platform.live.LiveSessionEngine = com.ultron.ai.platform.live.LiveSessionEngine(app, appScope, settings, mic, transcriber, turns, engine, tts, cloudVoice, diagnostics, broker, personalWake, liveStt, liveCall, com.ultron.ai.voice.AndroidAudioSessionManager(app), com.ultron.ai.platform.live.LocalTranscriber(app), onnxWake)
    val liveChat: com.ultron.ai.platform.live.LiveChat = com.ultron.ai.platform.live.LiveChat(appScope, liveCall, settings, db.conversations(), engine, turns, diagnostics) { live.voiceCallActive }
}

data class PendingPrompt(val text: String, val autoSend: Boolean, val study: Boolean = false)

enum class AssistantState { IDLE, LISTENING, THINKING, SPEAKING, ERROR, OFFLINE }
