package com.example.automatic_piano_pico.adapters

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PianoLoudnessTest {
    @Test
    fun `quiet samples are normalised to the target peak`() {
        // Like the FluidR3 renders: peak about 0.09 (-21 dBFS).
        val pcm = FloatArray(4800) { 0.09f * sin(2.0 * PI * 440.0 * it / 48_000.0).toFloat() }
        normalizePeak(pcm)
        assertEquals(PIANO_SAMPLE_TARGET_PEAK, pcm.maxOf { abs(it) }, 0.01f)
    }

    @Test
    fun `silence is left untouched`() {
        val pcm = FloatArray(10)
        normalizePeak(pcm)
        assertTrue(pcm.all { it == 0f })
    }

    @Test
    fun `a forte single note is loud but below the compressor threshold`() {
        val compressor = PianoBusCompressor(48_000)
        val notePeak = PIANO_SAMPLE_TARGET_PEAK * pianoVelocityGain(100) * PIANO_MASTER_GAIN
        var outPeak = 0.0
        for (i in 0 until 48_000) {
            val x = notePeak * sin(2.0 * PI * 262.0 * i / 48_000.0)
            outPeak = maxOf(outPeak, abs(compressor.process(x)))
        }
        // Around -4 dBFS: about 25 dB louder than the old -30 dBFS single-note peak.
        assertTrue("peak $outPeak", outPeak in 0.45..0.75)
    }

    @Test
    fun `a sudden fortissimo chord is caught before it reaches the limiter`() {
        val compressor = PianoBusCompressor(48_000)
        var peak = 0.0
        // Silence, then six forte notes struck together: a step the detector must see coming.
        for (i in 0 until 9_600) {
            val x = if (i < 4_800) 0.0 else 6 * 0.45 * sin(2.0 * PI * 261.6 * i / 48_000.0) * Math.exp(-(i - 4_800) / 24_000.0)
            peak = maxOf(peak, abs(compressor.process(x)))
        }
        // Look-ahead: the transient comes out at the steady-state curve, with no attack overshoot.
        val settled = compressor.staticCurve(6 * 0.45)
        assertTrue("compressed chord peak $peak vs curve $settled", peak < settled * 1.03)
        assertTrue("chord stays inside the limiter's soft range", peak < 0.94)
    }

    @Test
    fun `a dense chord is compressed and never clips after the limiter`() {
        val compressor = PianoBusCompressor(48_000)
        var outPeak = 0f
        for (i in 0 until 48_000) {
            // Six notes in phase: the worst case for the sum.
            val x = 6 * 0.5 * sin(2.0 * PI * 196.0 * i / 48_000.0)
            outPeak = maxOf(outPeak, abs(PianoMixProcessor.limit(compressor.process(x))))
        }
        assertTrue(outPeak < 0.95f)
        assertTrue(compressor.gainReductionDb < -3.0)
    }
}
