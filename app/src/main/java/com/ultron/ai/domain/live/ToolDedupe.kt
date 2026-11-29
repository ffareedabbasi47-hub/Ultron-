package com.ultron.ai.domain.live

/**
 * Stops the "call/message loop": the model (or a re-sent toolCall) must not place the same call or send the same message again
 * within [windowMs]. Keys are the action signature; a different target is always allowed. Pure and unit-tested.
 */
class ToolDedupe(private val windowMs: Long = 90_000) {
    private val seen = HashMap<String, Long>()
    private val ids = LinkedHashSet<String>()

    /** @return true when this exact action may run now. */
    @Synchronized fun allow(signature: String, nowMs: Long): Boolean {
        seen.entries.removeAll { nowMs - it.value > windowMs }
        if (seen.containsKey(signature)) return false
        seen[signature] = nowMs
        return true
    }

    /** A toolCall id is handled once, whatever the content. */
    @Synchronized fun firstTimeId(id: String): Boolean {
        if (id.isEmpty()) return true
        if (!ids.add(id)) return false
        if (ids.size > 64) ids.remove(ids.first())
        return true
    }
}
