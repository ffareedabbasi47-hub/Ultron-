package com.ultron.ai.domain.home

/** Party "moods" for the user's named switches: pure frame planners (JVM-tested). A frame = set of relays that are ON. */
object HomeScenes {
    /** Bulbs/relays are not meant to flip faster than this; also what the box can serve reliably. */
    const val MIN_STEP_MS = 1200L
    const val MAX_RUN_MS = 30 * 60_000L

    enum class Scene(val key: String, val label: String) {
        CHASE("chase", "Chase (ek ek karke daudti roshni)"),
        WAVE("wave", "Wave (ek ek jud kar phir ek ek bujh kar)"),
        BLINK("blink", "Blink (sab saath jalte-bujhte)"),
        ALTERNATE("alternate", "Alternate (ek-ek chhod kar badalte)"),
        DISCO("disco", "Disco (random)"),
    }

    fun parse(s: String?): Scene? {
        val q = s?.lowercase()?.replace(Regex("[^a-z]"), "").orEmpty()
        return when {
            q.isEmpty() -> null
            q.contains("chase") || q.contains("run") || q.contains("daud") -> Scene.CHASE
            q.contains("wave") || q.contains("lehar") -> Scene.WAVE
            q.contains("blink") || q.contains("flash") -> Scene.BLINK
            q.contains("alternat") || q.contains("badal") -> Scene.ALTERNATE
            q.contains("disco") || q.contains("party") || q.contains("random") -> Scene.DISCO
            else -> null
        }
    }

    fun stepMs(speed: String?): Long = when (speed?.lowercase()) { "fast", "tez" -> MIN_STEP_MS; "slow", "dheere" -> 3000L; else -> 1800L }

    /** One full cycle of frames over [relays] (sorted). Disco uses a seeded generator so the plan is deterministic. */
    fun frames(scene: Scene, relays: List<Int>, seed: Long = 7): List<Set<Int>> {
        val r = relays.sorted(); if (r.isEmpty()) return emptyList()
        return when (scene) {
            Scene.CHASE -> r.map { setOf(it) }
            Scene.WAVE -> r.indices.map { i -> r.take(i + 1).toSet() } + (r.size - 1 downTo 0).map { i -> r.take(i).toSet() }
            Scene.BLINK -> listOf(r.toSet(), emptySet())
            Scene.ALTERNATE -> listOf(r.filterIndexed { i, _ -> i % 2 == 0 }.toSet(), r.filterIndexed { i, _ -> i % 2 == 1 }.toSet())
            Scene.DISCO -> { val rnd = java.util.Random(seed); var last = emptySet<Int>()
                List(24) { var f: Set<Int>; do { f = r.filter { rnd.nextBoolean() }.toSet() } while (f == last && r.size > 1); last = f; f } }
        }
    }
}
