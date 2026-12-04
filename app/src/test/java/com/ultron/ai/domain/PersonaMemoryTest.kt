package com.ultron.ai.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaMemoryTest {
    @Test fun emptyGivesNothing() = assertEquals("", Persona.memoryBlock(emptyList()))
    @Test fun listedInPrompt() {
        Persona.memoryProvider = { listOf("meri billi ka naam Mitthu hai") }
        try { assertTrue(Persona.systemPrompt("X", "short", "hinglish", "live").contains("Mitthu")) } finally { Persona.memoryProvider = { emptyList() } }
    }
    @Test fun capped() = assertTrue(Persona.memoryBlock(List(200) { "x".repeat(500) }).length < 4600)
}
