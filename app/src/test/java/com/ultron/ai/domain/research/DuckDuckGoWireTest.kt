package com.ultron.ai.domain.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuckDuckGoWireTest {
    private val page = """<div class="result"><a rel="nofollow" class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fa%3Fx%3D1&amp;rut=abc">Example <b>Title</b></a>
        <a class="result__snippet" href="//duckduckgo.com/l/?uddg=x">Snippet &amp; text here</a></div>
        <div class="result"><a class="result__a" href="https://other.org/p">Other</a><a class="result__snippet" href="x">Second snippet</a></div>"""
    @Test fun parsesTitleSnippetAndRealUrl() {
        val r = DuckDuckGoWire.parse(page)!!
        assertEquals(2, r.sources.size); assertEquals("https://example.com/a?x=1", r.sources[0].url)
        assertTrue(r.summary.contains("Example Title: Snippet & text here"))
    }
    @Test fun emptyPageIsNull() = assertNull(DuckDuckGoWire.parse("<html>no results</html>"))
    @Test fun rateLimitPageDetected() { assertTrue(DuckDuckGoWire.isRateLimited("<div>anomaly detected</div>")); assertFalse(DuckDuckGoWire.isRateLimited(page)) }
    @Test fun queryIsEncodedAndCapped() = assertTrue(DuckDuckGoWire.url("a b&c").endsWith("a+b%26c"))
}
