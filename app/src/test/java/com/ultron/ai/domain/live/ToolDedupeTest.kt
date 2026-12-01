package com.ultron.ai.domain.live

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolDedupeTest {
    @Test fun sameCallTwiceIsBlockedWithinWindow() {
        val d = ToolDedupe(90_000)
        assertTrue(d.allow("CallContact(papa)", 0)); assertFalse(d.allow("CallContact(papa)", 5_000)); assertFalse(d.allow("CallContact(papa)", 80_000))
    }
    @Test fun otherTargetAndLaterRetryAreAllowed() {
        val d = ToolDedupe(90_000)
        assertTrue(d.allow("CallContact(papa)", 0)); assertTrue(d.allow("CallContact(mummy)", 1_000)); assertTrue(d.allow("CallContact(papa)", 100_000))
    }
    @Test fun toolCallIdHandledOnce() {
        val d = ToolDedupe(); assertTrue(d.firstTimeId("a")); assertFalse(d.firstTimeId("a")); assertTrue(d.firstTimeId("b")); assertTrue(d.firstTimeId(""))
    }
    @Test fun reusedIdLaterIsANewCall() { val d = ToolDedupe(); assertTrue(d.firstTimeId("c1", 0)); assertFalse(d.firstTimeId("c1", 5_000)); assertTrue(d.firstTimeId("c1", 20_000)) }
}
