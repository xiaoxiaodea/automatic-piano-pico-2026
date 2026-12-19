package com.example.automatic_piano_pico.presentation.fullspace.saloon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaloonChoreographyTest {
    private val c = SaloonChoreography

    @Test
    fun `pendulum changes sides on the beat and settles upright with the treadles`() {
        val end = SaloonAutomataDesign.PENDULUM_SWING_DEGREES
        for (n in -2..10) {
            val beat = n.toDouble()
            val foot = n and 1
            assertEquals(if (foot == 0) end else -end, c.pendulumDegrees(beat, 1f), 1e-5f)
            assertEquals(1f, PlayerPianoMotion.pedalDepth(foot, beat, 1f), 0f)
            assertEquals(0f, c.pendulumDegrees(beat + 0.5, 1f), 1e-5f)
            assertEquals(0f, c.pendulumDegrees(beat, 0f), 0f)
        }
    }

    @Test
    fun `fans stop with the music and spin up with energy`() {
        assertEquals(0f, c.fanSpeed(1f, 1f, 0f), 0f)
        assertTrue(c.fanSpeed(1f, 0.9f, 1f) > c.fanSpeed(1f, 0.1f, 1f))
        assertTrue(c.fanSpeed(2f, 0.5f, 1f) > c.fanSpeed(1f, 0.5f, 1f))
    }

    @Test
    fun `lamps breathe gently and rest when the music stops`() {
        assertEquals(1f, c.lampGain(1f, 0f), 0f)
        assertTrue(c.lampGain(1f, 1f) in 1.1f..1.15f)
        assertTrue(c.lampGain(0f, 1f) in 0.88f..0.92f)
        assertEquals(0f, c.rockDegrees(3.25, 0f), 0f)
        assertEquals(6f, c.rockDegrees(3.25, 1f), 1e-4f)
    }
}
