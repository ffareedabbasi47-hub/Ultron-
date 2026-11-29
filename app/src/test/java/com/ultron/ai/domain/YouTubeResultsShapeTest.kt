package com.ultron.ai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeResultsShapeTest {
    @Test fun lockupViewModelShape() = assertEquals("abcdefghijk", YouTubeResults.firstVideoId("x{\"lockupViewModel\":{\"contentId\":\"abcdefghijk\",\"a\":1}}"))
    @Test fun escapedJsonShape() = assertEquals("abcdefghijk", YouTubeResults.firstVideoId("x\\\"videoId\\\":\\\"abcdefghijk\\\""))
    @Test fun watchLinkShape() = assertEquals("abcdefghijk", YouTubeResults.firstVideoId("<a href=\"/watch?v=abcdefghijk\">"))
    @Test fun oldShapeStillWins() = assertEquals("AAAAAAAAAAA", YouTubeResults.firstVideoId("\"videoRenderer\":{\"videoId\":\"AAAAAAAAAAA\",\"x\":{\"lockupViewModel\":{\"contentId\":\"BBBBBBBBBBB\""))
    @Test fun nothingIsInvented() = assertNull(YouTubeResults.firstVideoId("<html>consent</html>"))
    @Test fun diagnosisIsHonest() {
        assertEquals("network/timeout", YouTubeResults.diagnose(null, null))
        assertEquals("HTTP 429", YouTubeResults.diagnose(429, null))
        assertEquals("YouTube consent page", YouTubeResults.diagnose(200, "<html>consent.youtube.com</html>"))
    }
}
