package com.ultron.ai.domain.mood

import org.junit.Assert.assertEquals
import org.junit.Test

class UltronMoodTest {
    private fun s(b: Int? = 70, ch: Boolean = false, on: Boolean = true, f: Int = 0, ok: Int = 0, busy: Boolean = false, idle: Long = 1) = MoodSignals(b, ch, on, f, ok, busy, idle)
    @Test fun defaultIsOptimal() = assertEquals(UltronMood.OPTIMAL, MoodEngine.moodFor(s()))
    @Test fun lowBatteryExhausts() = assertEquals(UltronMood.EXHAUSTED, MoodEngine.moodFor(s(b = 10)))
    @Test fun chargingLowIsNotExhausted() = assertEquals(UltronMood.OPTIMAL, MoodEngine.moodFor(s(b = 10, ch = true)))
    @Test fun manyFailuresAngry() = assertEquals(UltronMood.ANGRY, MoodEngine.moodFor(s(f = 4)))
    @Test fun someFailuresIrritated() = assertEquals(UltronMood.IRRITATED, MoodEngine.moodFor(s(f = 2, ok = 1)))
    @Test fun failuresOutweighedBySuccessIsNotIrritated() = assertEquals(UltronMood.OPTIMAL, MoodEngine.moodFor(s(f = 2, ok = 5)))
    @Test fun offlineShown() = assertEquals(UltronMood.OFFLINE, MoodEngine.moodFor(s(on = false)))
    @Test fun busyFocused() = assertEquals(UltronMood.FOCUSED, MoodEngine.moodFor(s(busy = true)))
    @Test fun fullChargeCharged() = assertEquals(UltronMood.CHARGED, MoodEngine.moodFor(s(b = 100, ch = true)))
    @Test fun longIdleCalm() = assertEquals(UltronMood.CALM, MoodEngine.moodFor(s(idle = 45)))
}

class MoodTrackerTest {
    @org.junit.Test fun countsOnlyLastTenMinutes() {
        val t = MoodTracker(0)
        t.record(false, 0); t.record(false, 100_000); t.record(true, 700_000)
        val s = t.signals(700_000, 80, false, true, false)
        org.junit.Assert.assertEquals(1, s.recentFailures); org.junit.Assert.assertEquals(1, s.recentSuccesses)
    }
    @org.junit.Test fun idleMinutesFromLastEvent() {
        val t = MoodTracker(0); t.record(true, 60_000)
        org.junit.Assert.assertEquals(9L, t.signals(600_000, 80, false, true, false).idleMinutes)
    }
}

class MoodChoiceTest {
    @org.junit.Test fun namesParse() {
        org.junit.Assert.assertEquals(UltronMood.ANGRY, parseMoodName("Gussa")); org.junit.Assert.assertEquals(UltronMood.OPTIMAL, parseMoodName("normal"))
        org.junit.Assert.assertNull(parseMoodName("dancing"))
    }
    @org.junit.Test fun chosenMoodHoldsThenExpires() {
        val t = MoodTracker(0); t.choose(UltronMood.ANGRY, 1000, 60_000)
        org.junit.Assert.assertEquals(UltronMood.ANGRY, t.effective(30_000, UltronMood.OPTIMAL))
        org.junit.Assert.assertEquals(UltronMood.OPTIMAL, t.effective(70_000, UltronMood.OPTIMAL))
    }
}
