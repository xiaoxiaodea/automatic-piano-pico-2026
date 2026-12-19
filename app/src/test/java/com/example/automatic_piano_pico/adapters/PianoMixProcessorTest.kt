package com.example.automatic_piano_pico.adapters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PianoMixProcessorTest {
    @Test
    fun quietSamplesRemainUnchanged() {
        assertEquals(0.5f, PianoMixProcessor.limit(0.5), 0.000_001f)
        assertEquals(-0.5f, PianoMixProcessor.limit(-0.5), 0.000_001f)
    }

    @Test
    fun loudPolyphonicMixUsesSoftBoundedLimiting() {
        val justAboveKnee = PianoMixProcessor.limit(0.8)
        val loud = PianoMixProcessor.limit(2.0)
        val veryLoud = PianoMixProcessor.limit(20.0)

        assertTrue(justAboveKnee in 0.7f..0.94f)
        assertTrue(loud > justAboveKnee)
        assertTrue(veryLoud < 0.941f)
        assertEquals(-loud, PianoMixProcessor.limit(-2.0), 0.000_001f)
    }

    @Test
    fun invalidMixerValuesBecomeSilence() {
        assertEquals(0f, PianoMixProcessor.limit(Double.NaN), 0f)
        assertEquals(0f, PianoMixProcessor.limit(Double.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun audioDuckGainSmootherDucksSmoothlyAndRestoresToUnity() {
        val smoother = AudioDuckGainSmoother(sampleRate = 48_000)
        assertEquals(1.0f, smoother.nextGain(), 0.0001f)

        smoother.setDucked(true)
        val firstStep = smoother.nextGain()
        assertTrue("First sample should ramp smoothly, not jump instantly", firstStep > 0.9f && firstStep < 1.0f)

        var ducked = firstStep
        repeat(24_000) { ducked = smoother.nextGain() }
        assertEquals(0.25f, ducked, 0.001f)

        smoother.setDucked(false)
        val firstRestore = smoother.nextGain()
        assertTrue("Restore should ramp smoothly from ducked gain", firstRestore > 0.25f && firstRestore < 0.35f)

        var restored = firstRestore
        repeat(24_000) { restored = smoother.nextGain() }
        assertEquals(1.0f, restored, 0.001f)
    }
}
