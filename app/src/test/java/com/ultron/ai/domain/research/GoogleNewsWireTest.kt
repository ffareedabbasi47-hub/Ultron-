package com.ultron.ai.domain.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleNewsWireTest {
    private val xml = """<rss><channel><item><title>Big event happens - The Hindu</title><link>https://news.example/a</link><source url="x">The Hindu</source></item>
        <item><title><![CDATA[Second &amp; story]]></title><link>https://news.example/b</link></item></channel></rss>"""
    @Test fun parsesHeadlinesWithSources() {
        val r = GoogleNewsWire.parse(xml)!!
        assertEquals(2, r.sources.size); assertTrue(r.summary.contains("- Big event happens (The Hindu)"))
        assertTrue(r.summary.contains("Second & story")); assertEquals("https://news.example/a", r.sources[0].url)
    }
    @Test fun emptyIsNull() = assertNull(GoogleNewsWire.parse("<rss></rss>"))
    @Test fun detectsNewsQueries() { assertTrue(GoogleNewsWire.isNewsQuery("aaj ki khabar")); assertTrue(GoogleNewsWire.isNewsQuery("India cricket news")); assertFalse(GoogleNewsWire.isNewsQuery("python kya hai")) }
    @Test fun topicStripsFiller() { assertEquals("India cricket", GoogleNewsWire.topic("India cricket news batao")); assertEquals("", GoogleNewsWire.topic("aaj ki khabar")) }
    @Test fun urlTopHeadlinesWhenNoTopic() = assertTrue(GoogleNewsWire.url("aaj ki khabar").contains("/rss?hl="))
}
