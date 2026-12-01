package com.ultron.ai.domain.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeWireTest {
    private val sw = listOf(HomeSwitch("Bedroom Light", 1), HomeSwitch("Fan", 2), HomeSwitch("Bedroom Fan", 3))
    @Test fun roundTrip() = assertEquals(sw, HomeWire.decode(HomeWire.encode(sw)))
    @Test fun badJsonIsEmpty() { assertTrue(HomeWire.decode("{oops").isEmpty()); assertTrue(HomeWire.decode(null).isEmpty()) }
    @Test fun invalidRelayDropped() = assertEquals(1, HomeWire.decode("""[{"name":"a","relay":9},{"name":"b","relay":2}]""").size)
    @Test fun exactBeatsPartial() = assertEquals(2, HomeWire.match("fan", sw)!!.relay)
    @Test fun uniquePartial() = assertEquals(1, HomeWire.match("light", sw)!!.relay)
    @Test fun ambiguousIsNull() = assertNull(HomeWire.match("bedroom", sw))
    @Test fun unknownIsNull() = assertNull(HomeWire.match("tv", sw))
    @Test fun urls() { assertEquals("http://192.168.4.1/bulb3/on", HomeWire.switchUrl("192.168.4.1", 3, true)); assertEquals("http://h/all/off", HomeWire.allUrl("h", false)) }
    @Test fun hostSafety() { assertTrue(HomeWire.isSafeHost("192.168.4.1")); assertFalse(HomeWire.isSafeHost("a/b")); assertFalse(HomeWire.isSafeHost("x y")) }
    @Test fun parsesFirmwareStatus() {
        val m = HomeWire.parseStates("""{"device":"x","relays":[{"id":1,"state":1},{"id":2,"state":0}],"bulbs":{"bulb1":true}}""")!!
        assertEquals(mapOf(1 to true, 2 to false), m); assertNull(HomeWire.parseStates("{}"))
    }
}
