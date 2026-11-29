package com.ultron.ai.domain.battery

enum class BatteryAlertKind { FULL, SAVER_45, LOW_20, CRITICAL_10, FINAL_5 }

data class BatteryAlert(val kind: BatteryAlertKind, val text: String)

/**
 * Spoken battery alerts, offline (the text goes to the phone's own TTS). Each alert fires ONCE per discharge/charge cycle:
 *  - FULL at 100% while charging (re-armed once the level drops below 95% or the charger is removed)
 *  - 45 / 20 / 10 / 5 % while NOT charging (re-armed when the level climbs back above the threshold or the phone charges).
 * If several thresholds were skipped (app started at 8%), only the most severe is spoken. Pure and unit-tested.
 */
class BatteryAlertPolicy {
    private val fired = HashSet<Int>()
    private var fullFired = false

    fun onReading(level: Int, charging: Boolean): BatteryAlert? {
        if (level !in 0..100) return null
        if (charging) {
            fired.clear()
            if (level < 95) fullFired = false
            if (level >= 100 && !fullFired) { fullFired = true; return BatteryAlert(BatteryAlertKind.FULL, "Battery full ho gayi hai, sau percent. Charger hata do.") }
            return null
        }
        fullFired = false
        fired.removeAll { level > it }
        val crossed = listOf(5, 10, 20, 45).filter { level <= it && it !in fired }
        if (crossed.isEmpty()) return null
        fired.addAll(crossed)
        return when (crossed.first()) { // list is ascending: first = most severe
            5 -> BatteryAlert(BatteryAlertKind.FINAL_5, "Battery ka alert: sirf paanch percent bacha hai. Abhi charger lagao.")
            10 -> BatteryAlert(BatteryAlertKind.CRITICAL_10, "Battery bilkul khatam hone wali hai. Charger laga lo, warna baad me pachtana hoga.")
            20 -> BatteryAlert(BatteryAlertKind.LOW_20, "Battery down ho rahi hai, bees percent. Charger connect kar lo.")
            else -> BatteryAlert(BatteryAlertKind.SAVER_45, "Battery paintalis percent par aa gayi hai.")
        }
    }
}
