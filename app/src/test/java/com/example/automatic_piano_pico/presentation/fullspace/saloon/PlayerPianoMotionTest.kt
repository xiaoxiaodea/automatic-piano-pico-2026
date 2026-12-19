package com.example.automatic_piano_pico.presentation.fullspace.saloon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPianoMotionTest {
    private val motion = PlayerPianoMotion
    private val strike = motion.strikeSeconds(100)

    @Test
    fun `a held key throws the hammer onto the string then catches it at the check`() {
        assertEquals(0f, motion.hammerFraction(0f, null, strike), 1e-6f)
        assertTrue(motion.hammerFraction(strike * 0.5f, null, strike) in 0.1f..0.5f)
        assertEquals(1f, motion.hammerFraction(strike, null, strike), 1e-3f)
        val checked = motion.hammerFraction(strike + motion.REBOUND_SECONDS + 0.5f, null, strike)
        assertEquals(motion.CHECK_FRACTION, checked, 1e-6f)
    }

    @Test
    fun `a released key lets the hammer fall back to rest`() {
        val heldFor = 0.4f
        assertEquals(motion.CHECK_FRACTION, motion.hammerFraction(heldFor, 0f, strike), 1e-4f)
        val after = motion.RETURN_SECONDS + 0.001f
        assertEquals(0f, motion.hammerFraction(heldFor + after, after, strike), 1e-5f)
        assertTrue(motion.hammerAtRest(heldFor + after, after, strike))
        assertTrue(!motion.hammerAtRest(heldFor + 0.01f, 0.01f, strike))
    }

    @Test
    fun `a staccato note still lands its blow before the hammer returns`() {
        val releasedAt = 0.01f
        assertEquals(1f, motion.hammerFraction(strike, strike - releasedAt, strike), 1e-3f)
        assertTrue(motion.hammerFraction(strike + 0.05f, strike + 0.05f - releasedAt, strike) < 1f)
    }

    @Test
    fun `louder notes land faster`() {
        assertTrue(motion.strikeSeconds(127) < motion.strikeSeconds(30))
        assertTrue(motion.strikeSeconds(1) <= 0.06f)
    }

    @Test
    fun `the treadles pump one stroke per pulse with the feet alternating`() {
        for (pulse in listOf(0.0, 2.0, 4.0)) {
            assertEquals(1f, motion.pedalDepth(0, pulse, 1f), 1e-5f)
            assertEquals(0f, motion.pedalDepth(1, pulse, 1f), 1e-5f)
            assertEquals(1f, motion.pedalDepth(1, pulse + 1.0, 1f), 1e-5f)
        }
        // Idle pedals rest at the top.
        assertEquals(0f, motion.pedalDepth(0, 2.0, 0f), 1e-6f)
        assertEquals(motion.TREADLE_MAX_DEGREES, motion.treadleDegrees(0f), 1e-5f)
        assertEquals(motion.TREADLE_MIN_DEGREES, motion.treadleDegrees(1f), 1e-5f)
    }

    @Test
    fun `pressing a treadle pushes its exhauster shut`() {
        val spec = PlayerPianoMechanism.EXHAUSTERS[0]
        assertEquals(spec.minDegrees, motion.exhausterDegrees(0, 1f), 1e-5f)
        assertEquals(spec.maxDegrees, motion.exhausterDegrees(0, 0f), 1e-5f)
    }

    @Test
    fun `the reservoir is drawn down by each stroke and rises when nobody pumps`() {
        val spec = PlayerPianoMechanism.RESERVOIR
        val onStroke = motion.reservoirDegrees(3.0, 0.2f, 1f)
        val between = motion.reservoirDegrees(3.5, 0.2f, 1f)
        assertTrue(onStroke < between)
        assertEquals(spec.maxDegrees, motion.reservoirDegrees(3.0, 0.2f, 0f), 1e-5f)
        assertTrue(motion.reservoirDegrees(3.5, 0.9f, 1f) > between)
    }

    @Test
    fun `the motor turns faster than the take-up spool by the sprocket ratio`() {
        val ratio = PlayerPianoMechanism.TAKE_UP_SPROCKET_RADIUS / PlayerPianoMechanism.MOTOR_SPROCKET_RADIUS
        assertEquals(ratio * 2f, motion.crankRadians(2f), 1e-4f)
        // The chain's front run moves down with the paper.
        assertTrue(motion.chainTravel(1f) < 0f)
    }

    @Test
    fun `the tempo box follows the tempo lever`() {
        assertEquals(90f, motion.gaugeDegrees(motion.tempoGauge(1f)), 1e-3f)
        assertEquals(225f, motion.gaugeDegrees(motion.tempoGauge(0f)), 1e-3f)
        assertTrue(motion.governorDegrees(1.5f, 0f, 1f) > motion.governorDegrees(0.5f, 0f, 1f))
        assertTrue(motion.knifeValveOffset(1.5f) > 0f && motion.knifeValveOffset(1f) == 0f)
    }
}
