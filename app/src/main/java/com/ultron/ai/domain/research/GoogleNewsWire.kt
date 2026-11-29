package com.ultron.ai.domain.research

import com.ultron.ai.domain.WebSearchWire

/** Google News public RSS (keyless): real, current headlines with publisher and link. Only used for news-like questions. */
object GoogleNewsWire {
    private val newsWords = Regex("(?i)\\b(news|khabar|khabrein|khabren|samachar|headline|headlines|breaking|aaj ki|latest|taaza|taza|today)\\b|समाचार|खबर")
    private val filler = Regex("(?i)\\b(news|khabar|khabrein|khabren|samachar|headlines?|breaking|batao|bata|do|de|sunao|suna|ki|ka|ke|me|mein|kya|hai|hain|aaj|abhi|latest|taaza|taza|today|about|on|the|of|for|tell|me|what|is|are|any)\\b")

    fun isNewsQuery(q: String) = newsWords.containsMatchIn(q)

    /** Topic words left after removing "news"-style filler; blank means general top headlines. */
    fun topic(q: String) = filler.replace(q, " ").replace(Regex("\\s+"), " ").trim().take(120)

    fun url(query: String): String {
        val t = topic(query)
        return if (t.isEmpty()) "https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en"
        else "https://news.google.com/rss/search?q=" + java.net.URLEncoder.encode(t, "UTF-8") + "&hl=en-IN&gl=IN&ceid=IN:en"
    }

    private val item = Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
    private fun tag(s: String, n: String) = Regex("<$n[^>]*>(.*?)</$n>", RegexOption.DOT_MATCHES_ALL).find(s)?.groupValues?.get(1)?.let { unwrap(it) }
    private fun unwrap(s: String) = s.replace("<![CDATA[", "").replace("]]>", "").replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace(Regex("\\s+"), " ").trim()

    fun parse(xml: String, max: Int = 6): WebSearchWire.Result? {
        val rows = item.findAll(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            val title = tag(b, "title") ?: return@mapNotNull null
            val link = tag(b, "link")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val src = tag(b, "source")
            val headline = if (src != null && title.endsWith(" - $src")) title.removeSuffix(" - $src") else title
            Triple(headline, src ?: "news", link)
        }.take(max).toList()
        if (rows.isEmpty()) return null
        return WebSearchWire.Result(
            "Taaza headlines:\n" + rows.joinToString("\n") { "- ${it.first} (${it.second})" },
            rows.map { WebSearchWire.Source("${it.first} — ${it.second}", it.third) },
        )
    }
}
