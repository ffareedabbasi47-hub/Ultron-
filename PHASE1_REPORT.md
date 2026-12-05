# ULTRON Phase 1 — change record (controlled upgrade, no rewrite)

Backup of the untouched original: `ultron_backup_original/` (kept next to the project when delivered as zip).

## Modified files (14) / new files (5)
Modified: MicCapture, LiveSessionEngine, LiveSessionService, OverlayLight, PersonalWake, WakeWord, Mfcc, WakeMatcher,
SettingsRepository (+wakeFirst), HomeScreen (tap logic), AppRoot (no double ring), WakeEnroll (3 phrases UI), CoreSettingsScreens (reset step).
New: domain/wake/WakePhrase.kt, domain/live/EdgeLightMode.kt, domain/live/MicTapPolicy.kt, tests PhraseWakeMatcherTest, MicAndEdgeTest.

## Bugs found -> fixed
1. Service observer saw STOPPED while start was still loading settings -> service could stop itself / zombie mic ("ON->OFF"). Fix: STARTING claimed synchronously.
2. Stop during STARTING left an orphan recorder. Fix: re-check after mic.start, release.
3. MicCapture.recover() could re-open a recorder after Stop (duplicate AudioRecord). Fix: lock + running check, stop() flips flag first.
4. Rapid taps toggled start/stop. Fix: TapGuard (700 ms) + MicTapPolicy (ignore during STARTING); real permission re-checked on tap.
5. Cloud-call fallback set STOPPED (service shutdown). Fix: PAUSED + carried message.
6. Wake: one phrase only, no per-phrase reply, trailing command broke the match (global CMVN), own TTS could wake in AEC mode, no offline start without cloud key. Fixed (see below).
7. Overlay: ~120 path draws/frame, no state modes, alpha>0.8 can block touches on Android 12+, in-app + system ring doubled. Fixed.
8. Wake lock never re-acquired after its 4 h timeout. Fixed. Notification now shows "mic blocked by Android" when silenced.

## New behaviour
- Wake phrases: Hey ULTRON / Hello ULTRON -> "Yes Boss?", Wake up ULTRON -> "I'm awake, Boss." Offline MFCC+DTW on the user's own recordings
  (old "Hey Ultron" recordings migrate automatically). Per-phrase thresholds, ambiguity rule, cooldown, sensitivity slider.
- Wake-first option (default off): mic starts armed, nothing uploaded until the wake phrase. Without Gemini key/consent but with recordings: offline wake-only.
- Edge light modes: IDLE / LISTENING / USER_SPEECH / THINKING (breathing) / SPEAKING / WAKE burst; per-state FPS cap; stops when screen off.

## Honest limits
- Wake is speaker-dependent template matching, NOT a trained neural keyword spotter. Expect some misses/false triggers; accuracy must be measured on a phone.
- After the wake, the command still needs Gemini (existing design). Offline = wake only.
- Overlay cannot show on lock screen, secure/FLAG_SECURE screens, or where the OEM revokes the permission.
- Android does not allow hidden mic: notification stays; Android may silence the mic while another app/call uses it.

## Oppo / ColorOS survival test
1. Settings -> Battery -> ULTRON -> Allow background activity + Allow auto-launch; Settings in-app "Battery" -> Unrestricted.
2. Recents: lock ULTRON (pull-down/lock icon on the card).
3. Start mic, press Home, open YouTube 10 min, lock screen 15 min, say each wake phrase; check notification still "Microphone active/Armed".
4. If it dies: `adb shell dumpsys activity services com.ultron.ai` and Diagnostics screen log.

## Device checklist still TO DO on a real phone
Items 1-15 of the brief that need hardware: real one-tap/10-tap behaviour, 3 real-voice phrases, command after wake, TTS self-trigger, music/video,
app switching, lock/unlock, service survival, overlay over YouTube/games, permission revoke, airplane-mode wake, AI chat/avatar regression.

---
## Update 2 (user feedback round)

1. **Mic dabane ke baad light nahi**: armed/SLEEP state = `EdgeMode.OFF` (system overlay + in-app light). Light + ULTRON sirf wake word hit hone par (wake flash, phir normal modes). "Wake-first" default ON; iske liye user ki wake recordings (min 3 per phrase) chahiye, warna purana LISTENING behaviour (light ke saath) chalta hai. Mic phir bhi Android ke recording indicator (green dot) ke saath hi chalta hai: hidden mic nahi.
2. **3D models**: root cause `AvatarView.Bridge` me constructor lambda `onEvent` ka member function `onEvent` se shadow hona (infinite self-call, avatar ready event kabhi nahi pahunchta). Fix: lambda ka naam `deliverEvent`. Device par verify nahi hua.
3. **Phone switches** (`UltronAction.SetToggle`): Wi-Fi, hotspot, Bluetooth, airplane, mobile data, location, NFC = Settings screen/panel kholta hai, phir user-enabled Accessibility service se switch dabata hai aur state dobara padhke confirm karta hai. Torch = seedha CameraManager (koi permission/accessibility nahi). Airplane ON se pehle haan/nahi confirmation. Limits: Android 10+ par koi app ye switches seedha flip nahi kar sakta; Accessibility off ho to sirf screen khulti hai; OEM layout alag ho to "switch nahi mila" bolta hai; background se activity launch block ho to notification-tap route. Hotspot/mobile data me "single switch" guess band hai (galat switch na dabe).
   Extra settings screens: hotspot, airplane, data, location, battery, apps, storage, NFC, date, language, accessibility, security, network, DND. Voice-call tool `phone_toggle` bhi add.
4. **YouTube play**: query ka YouTube search page fetch karke pehla `videoId` nikalta hai aur `watch?v=` link kholta hai (app autoplay karta hai). Na mile to results page + clear message. Page structure badle to fallback chalega. Playback shuru hua ya nahi verify nahi hota.

Tests: pure logic 79 + 14 (parser/toggle/YouTube) pass. Android code compile/run nahi hua (sandbox me SDK nahi): pehle build karke test karo.

---
## Update 3 (Master Task, round 1)

**Audit (partial, honest):** GLB integrity ok for both models (header/length, buffers, embedded JPEG textures, no external refs). Mic pipeline: single AudioRecord, armed SLEEP keeps mic running when wake recordings exist (no stop/start per command). Echo: TtsEchoGate strict mode on wake path. Not yet reviewed: AssistantEngine, TurnController, full Manifest/dependency/lint audit. No bug was *reproduced* on a device (no device/SDK here).

**New actions** (typed, validated, parsed offline):
- `AdjustVolume` — AudioManager.adjustStreamVolume(MUSIC), verified by reading the volume back. Ringtone volume untouched.
- `SetBrightness` — needs WRITE_SETTINGS (user grants via Settings screen; ULTRON opens it). Value read back after writing. Turns auto-brightness off.
- `SetDnd` — needs notification-policy access (user grants). State read back from NotificationManager.
- `MediaControl` PAUSE/PLAY/NEXT/PREVIOUS/CLOSE_YOUTUBE — public media-key dispatch. Pause/play verified with AudioManager.isMusicActive. NEXT/PREVIOUS cannot be verified (Android does not report track change) and the reply says so. "YouTube band karo" = pause + Home; an app cannot kill another app.
- YouTube play: after opening the video waits 5 s and checks isMusicActive; reports playing only if audio became active, and says so when it cannot tell (audio already playing before / nothing detected).

Manifest: added WRITE_SETTINGS, ACCESS_NOTIFICATION_POLICY (both user-granted special accesses).
Tests: parser/validator 20 pass + 79 domain/wake/live pass. Android-side code compiled/run on device: NO.

---
## Update 4 (visual polish, overlay, capture)
- **Edge light colours** (`OverlayLight`): listening = cyan/blue comets, thinking = purple/blue, speaking/wake = multicolour ring (cyan, blue, purple, magenta, pink; brightness x0.8). Soft 300 ms fade-in, 350 ms fade-out; sleep = OFF. A new show() during a fade removes the old window first (never two).
- **Global overlay root cause (code review, not reproduced on device):** the "allow Display over other apps" dialog was shown only ONCE EVER (`overlay_asked` pref), so one dismissal disabled the edge light outside the app permanently. Now it is asked again each app run until granted. Overlay window config (TYPE_APPLICATION_OVERLAY / accessibility overlay, NOT_TOUCHABLE, alpha 0.8, single instance) was already correct. Limits: no overlay on lock screen, secure/FLAG_SECURE screens, or where an OEM blocks it.
- **3D size:** `SIZE_BOOST=1.15`, `FIT_MARGIN` 1.12→1.05 in `ultron-avatar.html`. Fit rule still keeps head-to-feet inside the screen, so when the fit rule (not the base distance) decides, the gain is ~7%, not 15%. Tune the two constants on the device. Models/textures untouched.
- **Screenshot blocked root cause:** `secureScreen` defaulted to true => FLAG_SECURE on the whole app. Now default false (new pref key `secure_screen_v2`, so an old saved "true" does not stick). The switch remains for users who want it.
- **Screenshot:** `ScreenshotSaver` (PixelCopy of ULTRON's own window → Pictures/ULTRON). **Recording:** `ScreenRecordService` (MediaProjection consent, mediaProjection foreground service + notification with Stop, MediaRecorder H.264 → Movies/ULTRON, optional MIC audio, device audio NOT recorded, 200 MB free-space check, projection/recorder/display released on stop/interrupt/task-removed). Buttons are in Menu → Privacy aur Permissions.
- Verified: JVM logic tests pass. NOT verified: any of the Android/OpenGL/overlay/capture behaviour (no SDK/device here) - run the device checklist.

---
## Update 5 (Critical Repair V2)
**1. Voice-mode conflict.** Root cause (code trace + pure-logic reproduction): `LiveSessionEngine.runStart` computed `armed = wakeOn && templatesReady && (...)`; with "Offline wake word" ON but NO recordings, `armed=false` silently selected the Gemini phone-call mode (`useCall`). Fix: single decision object `VoiceModePolicy` (ARMED / CALL / NORMAL / NEEDS_WAKE_SETUP). Wake ON + no recordings now starts nothing and tells the user (no fallback mode). Wake ON + recordings = ARMED (one AudioRecord, conversation engine only after a wake phrase). Wake OFF or "Wake-first" OFF = old behaviour unchanged. Tests: `VoiceModePolicyTest` (reproduces the old fallback case). Only one foreground mic service exists (`LiveSessionService`); `SttController` is the old per-button recogniser used by non-live screens (not removed).
**Wake word** is acoustic (MFCC+DTW on the user's own recordings, speaker-dependent), not STT text search; it is not a trained neural spotter, so false triggers/misses are possible. Not measured on real audio.
**2. Calling.** `CallContact/CallNumber/OpenDialer/EndCall`: Contacts lookup (`ContactMatcher`: never picks between different people, asks for full name; multiple numbers -> asks), spoken haan/nahi confirmation before every call, ACTION_CALL only if CALL_PHONE granted else ACTION_DIAL (reply says the call is NOT started yet), call state verified with TelecomManager.isInCall only if READ_PHONE_STATE granted. Hang up via TelecomManager.endCall (needs ANSWER_PHONE_CALLS). Permission button: Menu -> Privacy -> Calling. Dialer opening is never reported as a successful call.
**3. YouTube.** Results page is parsed into candidates (title, channel, length, age, views) and ranked (`YouTubeRanker`: topic match, recency only if "latest/new/news" is said, shorts penalised, mild views bonus). Spoken title/channel are real page data. Playback claim only if Android reports audio active afterwards. Scraping YouTube's public page can break if YouTube changes it (falls back to results page).
**4. 3D audit (both GLBs):** InfinityUltron.glb = 1 static mesh, 0 skins, 0 bones, 0 animation clips, 0 morph targets. UltronXPS.glb = 3 static meshes, same. => NO arms to lower, NO facial rig, NO lip-sync possible on these models, and they have no animation of their own. Not faked. Done instead: sharper rendering (pixel ratio cap 2 -> 3 within a 2.6 MP budget, anisotropic texture filtering; MSAA/mipmaps already existed) and honest whole-body motion on GLB models (breathing, weight shift, listening lean/tilt, thinking tilt, speaking nod driven by the speech envelope). Only the built-in procedural robot has a real jaw; its mouth follows an approximate speech envelope (TTS exposes no phonemes), not true visemes. For true lip sync/animated arms a rigged GLB (skeleton + blendshapes/ARKit visemes) must be supplied.
Tests: 87 JVM logic tests + 27 parser/call/YouTube tests pass. Nothing Android-side was compiled or run on a device.

---
## Update 6 (Personal Intelligence round 1)
Done (code + logic tests; NOT device-tested):
- **Call-aware silent mode** (`CallSilence` state machine + 1 s poller in `LiveSessionService`): call ringing/active (TelephonyManager state if READ_PHONE_STATE granted, else AudioManager MODE_IN_CALL/RINGTONE) => TTS stopped, engine paused (mic released: no call audio is ever captured, no wake reaction, no light). After the call: resumes ONLY if it was running before; if the user pressed Stop during the call it stays stopped. Resume re-opens the mic once (unavoidable: Android takes the mic during calls). Edge light stays OFF until a new wake word.
- **Alarms/timers** via the system Clock app (`AlarmClock` intents: survives reboot, correct timezone). Parser: subah/shaam/raat/AM/PM/24h, "10 minute baad", roz, weekdays. Ambiguous AM/PM => asks first. Verified with `AlarmManager.nextAlarmClock`; if an earlier alarm exists it says it cannot verify. Limits (Android): intent has no date => "kal 7:30" is refused when 7:30 would ring today; timers cannot be verified; other apps' alarms cannot be listed (only next alarm + opens Clock); dismiss only the NEXT alarm and only if the Clock app supports it.
- **Memory voice save**: "yaad rakhna ki ..." saves to the existing Room `memory` table, duplicate check, success spoken only after read-back from the DB. Existing Memories screen (edit/delete) untouched.
- **SMS / WhatsApp**: one contact resolver shared with calling (never picks between people/numbers), spoken preview + haan/nahi before sending. SMS: SmsManager when SEND_SMS granted, result per part from the sent-broadcast (RESULT_OK = handed to the radio, delivery is NOT claimed); else compose screen + optional Accessibility "Send" press. WhatsApp: wa.me link into the installed WhatsApp, then Accessibility "Send" press if enabled; WhatsApp gives no send result, so it says so.
NOT done yet (next round): media-aware audio focus audit/echo (Part 1), Fardeen owner protection + biometric/PIN (Part 4), manual memory fields (title/category/tags: needs a DB migration), unified Contact UI.

## Build fix (CI run #47)
Root cause: `val P = android.provider.ContactsContract.CommonDataKinds.Phone` - `Phone` is a class, not an object, so it cannot be stored in a variable and `P.CONTENT_URI` etc. do not resolve (8 compiler errors, DeviceActionRunner.kt:189-194). Fix: fully qualified `ContactsContract.CommonDataKinds.Phone.*`. Also made `toggleIntents` type-safe (was an `emptyArray()` inside a spread `when`, a likely second compile error). CI compile of the rest is still unverified.

---
## Update 7 (Real functionality restoration - local mode without Gemini key)
Audit finding (root cause of "needs Gemini key"): wake detection was already key-free (MFCC/DTW templates), BUT after the wake the spoken command AND the haan/nahi confirmations were transcribed ONLY by `GeminiTranscriber` (cloud). Without a key the user could wake ULTRON but not give any command.
Fix: `LocalTranscriber` (Android SpeechRecognizer fed with the already-captured utterance via `EXTRA_AUDIO_SOURCE`, Android 13+; single mic pipeline kept) is used whenever there is no Gemini key/consent (`transcribeAny`, both the command path and the confirmation path). Local commands (`CommandParser` -> `ActionValidator` -> `DeviceActionRunner`) already ran before any cloud check in `AssistantEngine.respond`. General-knowledge questions without a key now say honestly that advanced AI is not configured.
Limits: Android < 13 has no local transcription of captured audio (message says so); Google's recogniser may need internet or an offline language pack; en-IN Roman output suits Hinglish commands best (Devanagari output is not parsed); no on-device LLM exists in this build (none claimed).
Not device-tested. Calling / messaging / YouTube / alarm code is the v5-v7 code; the old APK the user tested before these versions did not contain them.

## Update 8 - Neural offline wake (ONNX) scaffold
Files: platform/live/OnnxWake.kt (new), domain/wake/WakeScoreGate.kt (new), LiveSessionEngine.kt, AppContainer.kt, gradle/libs.versions.toml, app/build.gradle.kts (+onnxruntime-android 1.19.2), assets/wake/README.md, test WakeScoreGateTest (6 tests).
Status: unit tests 89/89 OK (JVM harness). NOT compiled with Android SDK/ORT here (Maven/GitHub blocked in sandbox), NOT run on device, and NO hey_ultron.onnx exists - without the 3 model files the engine stays off and the older template matcher keeps working.
Mic ownership: one AudioRecord (MicCapture) always; frames are fed to OnnxWake only in SLEEP. No second reader exists. Live call/STT use the same recorder after wake.
Not done: separate Live-consent revoke UI, ColorOS battery guide screen, Live state-machine rename (existing LiveState kept), emulator/device tests.

## Update 9 - Gemini Live as the ONE primary AI (voice + typed chat)
Finding: LiveCall/LiveSessionEngine (Gemini Live WebSocket) were never deleted. Real causes: (1) wake-first default routed to the old STT->chat path, so Live never started after wake; (2) a failed call silently fell back to the old mode; (3) typed Chat went to TurnController/AssistantEngine (normal chat model); (4) Live transcripts were never saved to chat history.
Changes: LiveCall (+sendText, attach, Sink, muteAudio, history restore), LiveWire (+text, +history), LiveChat (new: typed->same Live session, transcripts->chat DB, honest errors), LiveTurnAssembler (new, pure), ChatViewModel.send -> liveChat (sendViaNormalChat = explicit user-chosen alternative only), TurnController (liveBusy/liveError), LiveSessionEngine (wake -> Live call, reuse running session, no silent fallback), AppContainer, AssistantEngine.touchConversation.
Tests: 95/95 JVM logic tests OK (assembler: one user+one assistant bubble, no duplicates, no invented text; wire: realtimeInput text, history not a turn). NOT verified: compile with Android SDK, real Gemini Live responses, realtimeInput text / clientContent history acceptance by the live model, device audio. Those need a CI build + phone.

## Update 10 - Visual/UX + capabilities
Found from the video: Text without explicit colour was BLACK on navy (no LocalContentColor provided) -> fixed globally in UltronTheme. Avatar box was 66% height so legs were hidden behind cards -> now spans header..nav (glass cards in front of the legs). Greeting 17sp / name 27sp semi-bold.
Themes: +Deep space, Cyber blue, Aurora, Silver glass (LIGHT palette with dark text; onPrimary chosen by luminance). Existing: Midnight navy, Deep purple, Ultron red, Emerald, Gold, Ice, AMOLED. NOT done: Custom theme/accent picker, character-scale + background-appearance settings, geometric/waveform background lines.
Web search: WebSearch.kt + WebSearchWire (Gemini Google Search grounding, user's own key, nothing hardcoded); Live tool web_search; sources written into chat as a local note; failures reported, "no sources" flagged.
Capability Registry: domain/Capabilities.kt (+ CapabilityEnv built from real permission/app/key checks in AppContainer); Live tool my_capabilities answers from it. WhatsApp package visibility added to manifest queries.
Tests: 103/103 JVM logic OK. NOT verified: Android compile, any on-device check, real search results, contrast measured by eye only on the video frames.

Fix (CI run 52): explicit types on liveCall/live/liveChat/webSearch/onnxWake/personalWake (recursive type inference error).

## Update 11 - Calling / WhatsApp / YouTube English commands
Root causes found in the parser: (1) "call my father" searched a contact literally named "my father" (possessive + relation words never matched "Papa"); (2) "WhatsApp ... message bhejo: <text>" and "Send WhatsApp message to my father: <text>" did not parse (colon form / 'whatsapp' before 'message'); (3) "Play a video about X" searched "a video about X".
Fix: ContactMatcher strips my/mere/..., expands relation groups (father/papa/dad/abbu..., mother/mummy/maa..., etc.), literal name first, never picks between different people. CommandParser: colon/saying message forms, `whatsapp <name>: <text>`, `play/show a video about X`.
Tests: 142/142 JVM logic (parser + domain) OK, 8 new in EnglishCommandTest. Not verified: Android compile (CI #52 failed before the v12 fix), any device behaviour.
Unchanged/blocked, stated plainly: lip-sync and arm pose need rigged models (both GLBs have 0 skins/bones/morph targets; whole-body motion only); neural wake needs a trained hey_ultron.onnx; full per-screen theme audit not done.

## Update 12 - Master repair: any-language commands, separate research engine
Root causes: (1) The Live model had NO tools for calling/WhatsApp/SMS/alarms/volume/brightness/DND/media/memory and its prompt said "you can only talk" -> it refused ("main call nahi laga sakta") in every language; only a Hinglish/English regex parser could execute those. (2) Live tool calls could not use the spoken yes/no confirmation (mic feeds Live, not the local listener), so a confirm would time out. (3) "Limit khatm": there is no hardcoded limit in the app; the text comes from a Gemini 429 (free-key Live/chat quota). Research used the same Gemini path.
Fix: LiveWire + AppContainer tools call_contact, call_number, send_message(whatsapp|sms), set_alarm, set_timer, device_control, remember (all validated; same runner); model must get a clear yes inside the Live conversation first, runner then runs with runPreConfirmed. Persona mode "live" lists the tools and forbids false refusals; reply language = user's language.
Research: domain/research/ResearchEngine (providers in order, quota -> next provider + 2 min rest, transient -> exponential backoff x2, 10 min cache, serialized duplicates, Unavailable if all fail), GeminiGroundingProvider + WikipediaProvider (keyless, independent of Gemini quota, en/hi). Third provider needing an API key (Brave/Tavily etc.) NOT added: no key-entry UI yet.
Tests: 151/151 JVM logic OK (9 new ResearchEngine tests: quota fallback, all-unavailable, backoff 600/1200 ms, cache, cooldown, wiki parse). NOT verified: Android compile, real Live tool calling, real Wikipedia/Gemini responses, any device test (wake, media, calls, WhatsApp, YouTube).
Still limited: tool-origin call/message resolves the real contact AFTER the model's yes (model names the contact the user said, runner may report ambiguity); neural wake still needs hey_ultron.onnx; static GLBs cannot lip-sync; capability statuses are available/not available (not the 6-state enum yet).

## Update 13 (v15) - execution-path repair of v14
Audit of the Live tool pipeline (declare -> toolCall parse -> map -> validate -> runner -> result -> toolResponse): found 4 real faults.
1. LiveWire marked EVERY tool parameter "required", so for set_alarm / device_control / my_capabilities the model was forced to invent values for parameters it did not have. Now a parameter whose description says "optional" is not required.
2. A tool-call argument that was a JSON object/array made parseCall throw (jsonPrimitive) and drop the whole message. Now read safely (numbers/booleans become strings, objects become empty).
3. No duplicate-call guard: same tool-call id could run twice (two calls/messages). Now executed once per id.
4. Runner exceptions were returned to the model as just "failed". Now "FAILED: <ExceptionType> <message>" (real error, no secrets).
Capability Registry: 6 states (AVAILABLE, NEEDS_PERMISSION, NEEDS_CONFIGURATION, TEMPORARILY_UNAVAILABLE (no internet), UNSUPPORTED (no telephony / WhatsApp not installed), ERROR (last Live failure from LiveCall.lastFailure)), derived from runtime facts.
Wake assets: assets/wake/ contains only README.md - melspectrogram.onnx, embedding_model.onnx, hey_ultron.onnx are NOT present anywhere on this machine; neural wake stays OFF, recording-based wake untouched.
SMS: "sent" (radio accepted) is reported; "delivered" is NOT requested/reported yet (delivery report arrives minutes later) - open item.
Build/test status: Android build NOT possible here (no SDK, Maven blocked). JVM tests 156/156 OK. Emulator tests: none. Physical-device tests: none. static_check (compile without Android jars) is too noisy (8000+ cascaded errors) to count as a build.

## Update 14 (v16)
WhatsApp root causes: (1) ActionValidator capped messages at 600 chars and the Live tool did body.take(600) = silent truncation; (2) CommandParser dropped ANY command >200 chars (long messages never reached the executor locally); (3) the parser lower-cased the message and stripped trailing punctuation; (4) a long text in a wa.me URL hits URL-length limits; (5) Send was tapped by label with no check of chat or text.
Fixes: max 4000 chars, longer is REFUSED (never cut); long input only accepted as a message command; message keeps the user's exact case/punctuation/newlines/Hindi; <=1500 chars via wa.me link, longer via ACTION_SEND EXTRA_TEXT + jid (full text, no URL limit); WhatsAppGuard presses Send only if the visible screen is WhatsApp, shows the contact name/number, the input box holds the EXACT message, and a Send button exists; otherwise the chat stays prepared for manual Send. Statuses are separate: PREPARED / SEND TAPPED (+ box emptied) ; sent/delivered/read are never claimed.
Live vs media: any focus loss while a Live call runs used to pause the call (YouTube/music starting took focus -> ULTRON went silent). Now ignored during a Live call (phone calls still handled by the telephony poller); focus request is GAIN_TRANSIENT_MAY_DUCK so other media is ducked, not paused. AEC/NS were already enabled in MicCapture.
Avatar: both GLBs are static meshes (0 skins/bones/morph targets) -> no real lip-sync/fingers possible. Arms-out pose fixed by a one-time mesh deformation at load (rotate each arm about the shoulder joint, smooth blend, normals rotated). Verified by actual WebGL render in headless Chromium (software GL): UltronXPS arm angle 48 deg -> 16 deg, Infinity 32 -> 16; no cracks seen. See ultron_v16_arm_pose_before_after.png. ?relax=0 disables.
Tests: 166/166 JVM logic OK. Android build NOT run here; no device tests.

## Update 15 (v17) - Live connection recovery
- Audit: OkHttp default connect/write timeout was 10 s; a Live failure was classified by nothing, never retried (call just stopped), and a missing setupComplete waited forever (read timeout 0). A bare SocketTimeoutException in OkHttp can be connect, write or ping/pong; the phase now decides.
- New `domain/live/LiveFailure.kt`: LiveFailureClassifier (phase-aware), LiveStatus (friendly texts), LiveRetryPolicy (4 tries, 1.5/3/6/12 s).
- `LiveCall`: connect/write 15 s, 15 s setup watchdog, single `fail()` path, technical detail only in diagnostics (`lastTechnical`), real network check, first-mic-chunk log.
- `LiveSessionEngine`: bounded reconnect, mic stays open, no duplicate session, no fallback to another AI; stops honestly after the last try.
- Tests: LiveFailureTest (8). Total 174/174 JVM. NOT built for Android, NOT device-tested.

## Update 16 (v18) - Live core restored to v14
User asked to return the Live system to its state 3 versions earlier (v14) because v17 failed. LiveCall, LiveSessionEngine, AndroidAudioSessionManager restored from v14; v17 failure classifier/reconnect removed. Only `lastFailure` kept so the Capability Registry compiles. LiveWire optional-param fix and WhatsApp work (v15/v16) kept.

## Update 17 (v19) - Live regression investigation on top of v17
Source comparison v9..v18 (md5 per file): endpoint, model, handshake, OkHttp client, audio pipeline unchanged in transport since v9; only setup payload grew (6 -> 15 tools, v11/v14) and v10 removed the silent fallback. Root cause NOT provable without device logs. v19 = v17 minus auto-reconnect, plus numbered stage logs (1 attempt, 2 connected, 3 setup size, 4 setupComplete, 5 first mic chunk, 6 first Gemini event, 7 audio out, 8 closed + classified cause) and mic-initialized log. Baselines kept: v14, v16, v17 zips (sha256 in chat).

## Update 18 (v20) - v14 Live core + observation-only stage logs
Setup payload v14 vs v19 compared (5611 vs 5693 bytes, same model/prompt/tools); no watchdog, no classifier, no retry, default OkHttp timeouts as in v14. Only numbered stage logs added.

## Update 18 (v20) - v14 Live core + observation-only stage logs
No watchdog, classifier, retry or timeout change. Stage logs 1-8 and mic-initialized only. Purpose: show on device where Live stops.

## Update 19 (v21)
No behaviour change: the typed-chat "not ready" message now names the last stage reached (e.g. "2 websocket connected" vs "1 connection attempt started") so the stop point is visible on screen without opening logs.

## Update 20 (v22)
Persona "live" mode: must call my_capabilities when asked about abilities/features, no claim of full device control, build_project listed. Live failure message now includes the last stage reached (shows whether the break happened before or after setupComplete).

## Update 21 (v23)
- Media never silences ULTRON: focus-loss events only log (v16 fix lost in the v14 revert, restored for all modes); focus request ducks instead of pausing.
- Wake always on: "Wake-first (armed start)" switch removed, engine always starts in wake mode; MainActivity auto-starts the visible wake service once per launch when mic permission + wake recording/model exist. Android forbids mic foreground-service start from boot/background.
- Call silence + auto-resume (CallSilence in LiveSessionService) unchanged and already unit-tested.

## Update 22 (v24) - YouTube direct play
Results-page fallback means the video id was not found. Parser now also reads lockupViewModel / escaped JSON / watch links; page is fetched in 3 shapes (mobile UA, desktop UA, m.youtube.com); the fallback message names the real reason (network, HTTP code, consent page, no id in page). Tests 172/172. Not verified against live YouTube (sandbox has no network).

## Update 23 (v25)
- Call loop: ToolDedupe (same call/message blocked 90 s, toolCall id handled once) restored in LiveCall + AppContainer.
- Battery: BatteryAlertPolicy (100 full, 45, 20, 10, 5) + BatteryMonitor (offline local TTS + notification); 45% tries Battery Saver via ToggleTarget.BATTERY_SAVER and reports only what PowerManager confirms.
- device_status Live tool + DeviceStatusReader (battery, saver, net, bluetooth, DND, volume, RAM, storage...).
- ULTRON mood (MoodEngine/MoodTracker) on Home instead of the user journal mood tile (journal still reachable by tap).
- Location: DeviceLocation + WeatherRepository location param; permission button on Mausam screen.
- IncomingCallAnnouncer: caller name/number (needs READ_CALL_LOG + READ_CONTACTS).
Tests 193/193 JVM; Android code NOT compiled here.

## Update 24 (v26) - avatar gestures + jaw lip-sync on the static GLBs
Both GLBs have no skeleton/morphs, so the vertex shader now blends per-vertex weights (shoulder, forearm, jaw) computed once at load from body-height fractions: arm swing/abduction/forearm flex per state (speaking beat gestures scaled by real audio amplitude, thinking = right hand raised, listening/idle = relaxed sway) and a front-faceplate jaw drop driven by the same mouth value that LiveCall computes from the Live output audio (RMS). No fingers, no phoneme shapes. Verified on headless software-WebGL renders only (both models); not on a phone GPU. ?gest=0 disables.

## Update 25 (v27)
- Wake: one button "Wake word chalu karo (hamesha background me)" (sets wakePersonal, starts the visible service). Detection still needs a phrase recording or the ONNX model: no untrained detector exists.
- Research: DuckDuckGo HTML provider added between Gemini grounding and Wikipedia (keyless; own rate limit reported as quota, engine moves on). Parser unit-tested; not run against live DDG.
- UI: quick actions/info cards/placeholder no longer clip (smaller type, ellipsis), per-card accent colours; new VIBRANT theme (default for unset installs); existing themes untouched.
- set_mood Live tool: ULTRON decides its own mood (held 3 min). Gestures: both arms now animate with equal amplitude, different phase.

## Update 26 (v28)
- Gestures: root cause = page auto-enabled "reduced motion" from the phone's OS `prefers-reduced-motion` (Android animations off / battery saver), which zeroes all gestures. OS flag no longer applies; only the in-app switch does. (Render-verified earlier on software WebGL; not on a phone.)
- Built-in ULTRON 3D framed 20% bigger (loaded GLBs unchanged: they are fit-clamped head-to-feet).
- Live tools added: screen_click, screen_type, screen_scroll, screen_read, screen_task -> existing UltronAction runner (needs Accessibility service on; honest error otherwise; risky labels still ask confirmation).
- Wake: after 90 s idle in a Live call, engine returns to armed wake (only if an on-phone detector exists). Not compiled/tested on device.
- Open: wake detector still needs recordings or hey_ultron.onnx; no honest zero-setup offline detector exists.

## Update 27 (v29)
- "Voice recognition error (13)" = ERROR_LANGUAGE_UNAVAILABLE (en-IN pack missing). LocalTranscriber retries once with en-US; else clear message to download the English pack. Not compiled/device-tested.

## Update 28 (v30)
- News: new Google News RSS provider (keyless, news-like queries only) between Gemini and DuckDuckGo (+GoogleNewsWireTest, 204 tests OK).
- Gestures: page gestures verified still active in renders (state images differ); amplitudes raised so they are visible (speaking/listening/idle). Phone not tested.

## Update 29 (v31)
- Self-hearing (vivo): Live call now never sends mic while ULTRON speaks plus 700 ms tail, even if the phone reports AEC enabled (it often does not cancel). Trade-off: no voice barge-in while it speaks. Not device-tested.

## Update 30 (v32)
- Echo gate now uses the real playback flag from LiveCall (AudioTrack head), tail 1200 ms. Not device-tested.

## Update 31 (v33)
- ULTRON Home: ESP32 Maya Home box control. domain/home/HomeWire (+tests), platform/home/HomeController (Bearer password auth, requests bound to the phone Wi-Fi network so mobile data stays for Gemini, success only when the box status confirms), ui/features/HomeControlScreen (name 4 switches, toggle, all on/off), Live tools home_switch/home_status, Home quick action, cleartext allowed ONLY for 192.168.4.1. Not compiled / not tested with a real box. Password stored in private app SharedPreferences.
- v34: ULTRON Home moved to the side menu right under Home (removed the Home-screen button).

## Update 32 (v35)
- 2nd call to same person: tool-call id dedupe was permanent (server reuses short ids) -> now only 15 s window (+test).
- Live no longer auto-sleeps after 90 s (removed); Live runs until the user stops it. Mic tap / new end_live tool end Live and return to armed wake mic when an on-phone detector exists (otherwise full stop). Wake detector still needs recordings or hey_ultron.onnx.
- Gestures: page now reports rig status (ok/skipped/failed) into diagnostics (avatar log) to find the phone-side cause. Not yet resolved.
- Home party moods: HomeScenes (chase/wave/blink/alternate/disco, min step 1.2 s, 30 min cap), tools home_scene / home_scene_stop, 222 tests OK. Not tested with a real box.

## Update 33 (v36)
- Memories forgotten: root cause = saved memories were never put into any AI prompt. Persona.memoryProvider (fed from DB Flow) now injects up to 40 saved memories into voice/live/typed prompts (+tests).
- 2nd call refusal: persona rule that every call request is new.
- Barge-in: while ULTRON speaks, mic is sent only when clearly louder than the learned echo (adaptive, no training); tail after speech 1200->400 ms. Not device-tested.
- Wake without recording/training: sleep-state short phrases are transcribed on-phone (Android 13+ SpeechRecognizer, no Gemini key), matched for Hey/Hello/Wake up Ultron; rate limit 1 run / 3 s; echo gate applied. Honest limits: Android 13+, recognizer may use internet if no offline pack, more battery, less accurate than a trained detector; after reboot/force-stop the app must be opened once (Android 14 forbids starting a mic service from background).
- v37: fix CI compile error (MainActivity coroutine `this` -> this@MainActivity).
- v38: ROOT CAUSE of "sun hi nahi raha": Home mic tap refused to start whenever wakePersonal was on and no personal recordings existed (HomeScreen.startLive), and engine policy returned NEEDS_WAKE_SETUP. Local-STT wake now counts as available; tap starts Live; auto start and end-of-Live use armed wake. Not device-tested.
- v39: from screenshot: offline recognizer language pack missing (error 12/13 for en-IN and en-US) so local wake/commands never heard anything. LocalTranscriber now falls back to the regular Google recognizer (needs internet; audio to Google speech, not Gemini) and remembers it. Not device-tested.
- v40: new selectable theme "Clay (soft 3D, light)" (Palette.clay: puffy surfaces, soft coloured shadow, bright rim). Selectable in Settings theme list; no existing theme changed. Not compiled/visually checked on a phone.
- v41: Clay theme redone as DARK claymorphism after the user's reference video (navy, raised puffy cards, deep shadow, light rim). Settings -> Theme -> "Clay (soft 3D navy)". Not compiled / not viewed on phone.

## Update 34 (v42)
- Listening restored to v35 (reverted v36-v39 wake/echo/local-STT/startLive changes: LiveSessionEngine, LiveCall, MainActivity, LocalTranscriber, WakeEnroll, HomeScreen). Kept: memory injection into prompts (Persona.memoryProvider).
- Clay theme closer to reference video: radius 30dp, raised vertical-gradient fill, deep shadow, light rim; inset (sunken) composer; bottom bar uses clay surface. Layout/UX untouched. Not compiled/phone-checked.
- v43: echo gate rebuilt so it cannot stick: it follows real speaker output timestamps (LiveCall.lastOutMs/outLevel, ~0.45 s window) instead of the sticky speaking flag; adaptive barge-in kept. Previous gate (v32-v35) could leave the mic muted if the speaking flag stayed true. Not device-tested.
- v44: leaner Live setup: screen_* tools only when Accessibility is on, home_* only when switches are saved, end_live only with wake; default tool list back to ~19 (was 27). Persona says to use only tools present. Not device-tested.
- v45: CI fix: optionalTools init moved after liveCall/home declarations (AppContainer init order).
- v46: EVIDENCE from screenshot: Live died "+40307ms ... SocketTimeoutException (phase: before setupComplete)". Timeline matches phone being joined to the ESP32 Wi-Fi (no internet): traffic routed to a network without internet. New platform/net/InternetNetwork: shared OkHttp client now uses a validated internet network (mobile data / normal Wi-Fi) per connection (socketFactory + DNS). HomeController still binds ESP requests to Wi-Fi. Not device-tested.
- v47: CI fix: Dns is a Kotlin interface (no SAM lambda) -> object : Dns; SocketFactory.getDefault() qualified.
- v48: failure message now lists every stage reached ("Stages paar hue: 1 2 3 ...") and logs setup size. Analysis: +40307 ms = 2 x 20 s OkHttp ping interval => the websocket most likely OPENED and the server then stayed silent (no pong, no setupComplete); the earlier "ESP32 Wi-Fi has no internet" theory is therefore weak. Builds v44-v46 failed CI, so the failing APK was <= v43 (27 tools); lean tool setup (v44+) is still untested on the phone.
- v49: Diagnostics screen has a top button "Poori report COPY karo": app/phone/network (wifi/mobile, validated)/permissions/wake/mic/Live stage trail/failure + last 150 log lines to the clipboard. No keys/passwords/chats.
- v50: Diagnostics "Live model check" button: asks Gemini whether the Live model exists for the key and lists live models (evidence for the 40 s silent-setup failure).
