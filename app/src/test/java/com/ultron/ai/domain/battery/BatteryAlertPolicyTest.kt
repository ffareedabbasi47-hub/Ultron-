package com.ultron.ai.domain.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryAlertPolicyTest {
    @Test fun fullFiresOnceWhileCharging() {
        val p = BatteryAlertPolicy()
        assertNull(p.onReading(99, true)); assertEquals(BatteryAlertKind.FULL, p.onReading(100, true)?.kind); assertNull(p.onReading(100, true))
    }
    @Test fun fullRearmsAfterDrop() {
        val p = BatteryAlertPolicy(); p.onReading(100, true); p.onReading(90, false); p.onReading(95, true)
        assertEquals(BatteryAlertKind.FULL, p.onReading(100, true)?.kind)
    }
    @Test fun dischargeThresholdsFireOnceEach() {
        val p = BatteryAlertPolicy()
        assertNull(p.onReading(60, false))
        assertEquals(BatteryAlertKind.SAVER_45, p.onReading(45, false)?.kind); assertNull(p.onReading(44, false)); assertNull(p.onReading(30, false))
        assertEquals(BatteryAlertKind.LOW_20, p.onReading(20, false)?.kind)
        assertEquals(BatteryAlertKind.CRITICAL_10, p.onReading(10, false)?.kind)
        assertEquals(BatteryAlertKind.FINAL_5, p.onReading(5, false)?.kind); assertNull(p.onReading(4, false))
    }
    @Test fun noLowAlertWhileCharging() { assertNull(BatteryAlertPolicy().onReading(15, true)) }
    @Test fun skippedThresholdsSpeakOnlyMostSevere() {
        assertEquals(BatteryAlertKind.CRITICAL_10, BatteryAlertPolicy().onReading(8, false)?.kind)
    }
    @Test fun rearmsAfterCharging() {
        val p = BatteryAlertPolicy(); p.onReading(19, false); p.onReading(50, true)
        assertEquals(BatteryAlertKind.LOW_20, p.onReading(20, false)?.kind)
    }
}
