package com.ultron.ai.domain.live

/**
 * Stops the "call/message loop": the model (or a re-sent toolCall) must not place the same call or send the same message again
 * within [windowMs]. Keys are the action signature; a different target is always allowed. Pure and unit-tested.
 */
class ToolDedupe(private val windowMs: Long = 90_000) {
    private val seen = HashMap<String, Long>()
    private val ids = HashMap<String, Long>()

    /** @return true when this exact action may run now. */
    @Synchronized fun allow(signature: String, nowMs: Long): Boolean {
        seen.entries.removeAll { nowMs - it.value > windowMs }
        if (seen.containsKey(signature)) return false
        seen[signature] = nowMs
        return true
    }

    /**
     * A toolCall id is handled once while it is fresh (a re-sent frame of the SAME call). The server may reuse short ids such as
     * "function-call-1" in later turns, so an id older than [idWindowMs] is a NEW call and must run (second call to the same person).
     */
    @Synchronized fun firstTimeId(id: String, nowMs: Long = System.currentTimeMillis(), idWindowMs: Long = 15_000): Boolean {
        if (id.isEmpty()) return true
        ids.entries.removeAll { nowMs - it.value > idWindowMs }
        if (ids.containsKey(id)) return false
        ids[id] = nowMs
        return true
    }
}
