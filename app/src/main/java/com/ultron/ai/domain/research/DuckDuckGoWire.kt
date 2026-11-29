package com.ultron.ai.domain.research

import com.ultron.ai.domain.WebSearchWire

/** DuckDuckGo's keyless HTML results page: a general-web fallback that has no API quota of its own (it can still rate-limit, which is reported as such). */
object DuckDuckGoWire {
    fun url(query: String) = "https://html.duckduckgo.com/html/?q=" + java.net.URLEncoder.encode(query.take(200), "UTF-8")

    private val link = Regex("""<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    private val snippet = Regex("""<a[^>]*class="result__snippet"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)

    private fun clean(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace(Regex("\\s+"), " ").trim()

    /** The real target is in the `uddg` parameter of DuckDuckGo's redirect link. */
    fun target(href: String): String? {
        val h = href.replace("&amp;", "&")
        val u = Regex("[?&]uddg=([^&]+)").find(h)?.groupValues?.get(1)
        val real = if (u != null) try { java.net.URLDecoder.decode(u, "UTF-8") } catch (_: Exception) { null } else if (h.startsWith("http")) h else null
        return real?.takeIf { it.startsWith("http") }
    }

    /** True when DuckDuckGo answered with its bot/rate-limit page instead of results. */
    fun isRateLimited(html: String) = html.contains("anomaly", true) || html.contains("unusual traffic", true) || html.contains("captcha", true)

    fun parse(html: String): WebSearchWire.Result? {
        val links = link.findAll(html).toList()
        val snips = snippet.findAll(html).map { clean(it.groupValues[1]) }.toList()
        val items = links.mapIndexedNotNull { i, m ->
            val url = target(m.groupValues[1]) ?: return@mapIndexedNotNull null
            val title = clean(m.groupValues[2]); val sn = snips.getOrNull(i).orEmpty()
            if (title.isEmpty() || sn.isEmpty()) null else Triple(title, sn, url)
        }.take(4)
        if (items.isEmpty()) return null
        return WebSearchWire.Result(items.joinToString("\n\n") { "${it.first}: ${it.second}" }, items.map { WebSearchWire.Source(it.first, it.third) })
    }
}
