package com.ultron.ai.domain.home

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One user-named switch bound to relay 1..4 of the Maya Home ESP32 box. */
data class HomeSwitch(val name: String, val relay: Int)

/** Pure helpers for the ESP32 Maya Home box (HTTP API of the supplied firmware). JVM unit-tested. */
object HomeWire {
    const val DEFAULT_HOST = "192.168.4.1"
    const val RELAYS = 4
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(list: List<HomeSwitch>): String = buildJsonArray { for (w in list) add(buildJsonObject { put("name", w.name); put("relay", w.relay) }) }.toString()
    fun decode(s: String?): List<HomeSwitch> = try {
        if (s.isNullOrBlank()) emptyList()
        else json.parseToJsonElement(s).jsonArray.map { val o = it.jsonObject; HomeSwitch(o["name"]!!.jsonPrimitive.content, o["relay"]!!.jsonPrimitive.int) }
            .filter { it.relay in 1..RELAYS && it.name.isNotBlank() }
    } catch (_: Exception) { emptyList() }

    fun normalize(s: String) = s.lowercase().replace(Regex("[^a-z0-9ऀ-ॿ]+"), " ").trim()

    /** Exact (normalized) name first, then a unique partial match. Ambiguous or unknown -> null (never guess a relay). */
    fun match(query: String, list: List<HomeSwitch>): HomeSwitch? {
        val q = normalize(query); if (q.isEmpty()) return null
        list.firstOrNull { normalize(it.name) == q }?.let { return it }
        val part = list.filter { val n = normalize(it.name); n.contains(q) || q.contains(n) }
        return part.singleOrNull()
    }

    fun switchUrl(host: String, relay: Int, on: Boolean) = "http://$host/bulb$relay/${if (on) "on" else "off"}"
    fun allUrl(host: String, on: Boolean) = "http://$host/all/${if (on) "on" else "off"}"
    fun statusUrl(host: String) = "http://$host/api/status"

    /** Host must be a plain IPv4 address or simple hostname: it ends up in a URL. */
    fun isSafeHost(h: String) = Regex("^[A-Za-z0-9]([A-Za-z0-9.-]{0,60}[A-Za-z0-9])?$").matches(h)

    /** relay number -> on, from the firmware's status JSON ("relays":[{"id":1,"state":1},...]). Null if not that shape. */
    fun parseStates(body: String): Map<Int, Boolean>? = try {
        val arr: JsonArray = json.parseToJsonElement(body).jsonObject["relays"]!!.jsonArray
        arr.associate { e -> val o: JsonObject = e.jsonObject; o["id"]!!.jsonPrimitive.int to (o["state"]!!.jsonPrimitive.int == 1) }.takeIf { it.isNotEmpty() }
    } catch (_: Exception) { null }
}
