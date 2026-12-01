package com.ultron.ai.domain.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeScenesTest {
    @Test fun parsesNames() { assertEquals(HomeScenes.Scene.DISCO, HomeScenes.parse("Party")); assertEquals(HomeScenes.Scene.CHASE, HomeScenes.parse("chase")); assertNull(HomeScenes.parse("xyz")) }
    @Test fun chaseOneAtATime() = assertEquals(listOf(setOf(1), setOf(3), setOf(4)), HomeScenes.frames(HomeScenes.Scene.CHASE, listOf(4, 1, 3)).let { listOf(it[0], it[1], it[2]) })
    @Test fun waveFillsThenEmpties() { val f = HomeScenes.frames(HomeScenes.Scene.WAVE, listOf(1, 2)); assertEquals(listOf(setOf(1), setOf(1, 2), setOf(1), emptySet<Int>()), f) }
    @Test fun alternateSplits() = assertEquals(listOf(setOf(1, 3), setOf(2, 4)), HomeScenes.frames(HomeScenes.Scene.ALTERNATE, listOf(1, 2, 3, 4)))
    @Test fun discoNeverRepeatsFrame() { val f = HomeScenes.frames(HomeScenes.Scene.DISCO, listOf(1, 2, 3)); assertTrue(f.zipWithNext().all { it.first != it.second }) }
    @Test fun emptyRelays() = assertTrue(HomeScenes.frames(HomeScenes.Scene.BLINK, emptyList()).isEmpty())
    @Test fun speedNeverBelowMin() = assertTrue(listOf("fast", "slow", null, "zzz").all { HomeScenes.stepMs(it) >= HomeScenes.MIN_STEP_MS })
}
