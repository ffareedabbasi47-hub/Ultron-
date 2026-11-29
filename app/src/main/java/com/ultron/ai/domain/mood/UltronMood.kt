package com.ultron.ai.domain.mood

/** Names the model may use for its own mood (English or Hinglish). Unknown names are rejected, never guessed. */
fun parseMoodName(name: String): UltronMood? = when (name.trim().lowercase().replace(' ', '_')) {
    "angry", "gussa", "gussa_me" -> UltronMood.ANGRY
    "annoyed", "irritated", "naraaz", "upset" -> UltronMood.IRRITATED
    "normal", "optimal", "happy", "khush", "theek" -> UltronMood.OPTIMAL
    "calm", "shaant" -> UltronMood.CALM
    "focused", "focus" -> UltronMood.FOCUSED
    "tired", "exhausted", "thaka" -> UltronMood.EXHAUSTED
    "charged", "energetic", "taaza" -> UltronMood.CHARGED
    else -> null
}

enum class UltronMood(val label: String, val line: String) {
    OPTIMAL("Optimal", "Sab system theek"),
    CALM("Shaant", "Aaram se sun raha"),
    FOCUSED("Focus", "Kaam par laga"),
    IRRITATED("Naraaz", "Kaam fail hue"),
    ANGRY("Gussa", "Bahut galtiyan"),
    EXHAUSTED("Thaka hua", "Battery kam hai"),
    CHARGED("Taaza", "Poori energy"),
    OFFLINE("Akela", "Internet nahi hai"),
}

/** Real signals only (nothing random): battery, charging, network, how the last commands went, how long since the user spoke. */
data class MoodSignals(
    val batteryPercent: Int?,
    val charging: Boolean,
    val online: Boolean,
    val recentFailures: Int,   // failed commands in the last 10 minutes
    val recentSuccesses: Int,  // succeeded commands in the last 10 minutes
    val busy: Boolean,         // thinking / speaking / listening to a command now
    val idleMinutes: Long,     // since the last user interaction
)

/** Pure, deterministic and unit-tested. The mood is ULTRON's own state, derived from the signals above; it is not the user's mood. */
object MoodEngine {
    fun moodFor(s: MoodSignals): UltronMood = when {
        s.batteryPercent != null && s.batteryPercent <= 15 && !s.charging -> UltronMood.EXHAUSTED
        s.recentFailures >= 4 -> UltronMood.ANGRY
        s.recentFailures >= 2 && s.recentFailures > s.recentSuccesses -> UltronMood.IRRITATED
        !s.online -> UltronMood.OFFLINE
        s.busy -> UltronMood.FOCUSED
        s.charging && (s.batteryPercent ?: 0) >= 95 -> UltronMood.CHARGED
        s.idleMinutes >= 30 -> UltronMood.CALM
        else -> UltronMood.OPTIMAL
    }
}

/** Counts command outcomes in the last 10 minutes and the time since the last one. Only real results are recorded. */
class MoodTracker(private val startMs: Long = System.currentTimeMillis()) {
    private val events = ArrayDeque<Pair<Long, Boolean>>()
    @Volatile private var lastMs = startMs

    private var chosen: UltronMood? = null
    private var chosenUntil = 0L

    /** ULTRON (the Live model) may decide its own mood; it holds for [holdMs] and then the signal-derived mood takes over again. */
    @Synchronized fun choose(mood: UltronMood, nowMs: Long, holdMs: Long = 3 * 60_000L) { chosen = mood; chosenUntil = nowMs + holdMs }

    @Synchronized fun effective(nowMs: Long, derived: UltronMood): UltronMood = chosen?.takeIf { nowMs < chosenUntil } ?: derived

    @Synchronized fun record(success: Boolean, nowMs: Long) { events.addLast(nowMs to success); lastMs = nowMs; trim(nowMs) }

    private fun trim(nowMs: Long) { while (events.isNotEmpty() && nowMs - events.first().first > WINDOW_MS) events.removeFirst() }

    @Synchronized fun signals(nowMs: Long, battery: Int?, charging: Boolean, online: Boolean, busy: Boolean): MoodSignals {
        trim(nowMs)
        return MoodSignals(battery, charging, online, events.count { !it.second }, events.count { it.second }, busy, (nowMs - lastMs) / 60_000)
    }

    private companion object { const val WINDOW_MS = 10 * 60_000L }
}
