package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.domain.rhythm.MusicPulse
import java.io.File
import kotlin.math.abs
import kotlin.math.round
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetronomeMotionTest {
    private val drive = SaloonDriveClock()
    private val motion = MetronomeMotion()

    private fun at(ms: Long, score: Double, rate: Double = 1.0, period: Double = 0.5, seek: Boolean = false): Double {
        drive.update(ms * 1_000_000L, rate, period, 4.0)
        motion.update(drive, score, playing = rate > 0.0, seek = seek)
        return motion.wheelSeconds
    }

    @Test
    fun `one full drive step per pulse with the strongest push on the beat even at low frame rates`() {
        at(0, 0.0)
        val start = at(1_000, 2.0)
        val beat = at(1_025, 2.05) - start
        val beforeMidpoint = at(1_225, 2.45)
        val between = at(1_250, 2.5) - beforeMidpoint
        assertTrue(beat > 4.0 * between && between > 0.0)
        val sparse = at(1_500, 3.0)
        assertEquals(0.6, sparse - start, 1e-10)
        for (ms in 1501L..2000L) at(ms, ms / 500.0)
        assertEquals(0.6, motion.wheelSeconds - sparse, 1e-10)
    }

    @Test
    fun `a tempo change and speed control keep the strokes on the actual notes`() {
        val file = File("src/main/assets/demo_the_entertainer.performance.json")
        val music = MusicPulse.from(PerformanceParser().parse(file.name, file.readText()))
        for (ms in 0L..2000L step 20) {
            val pos = if (ms < 1000) ms / 1000.0 else 1.0 + (ms - 1000) * 0.002
            at(ms, music.pulse(pos), if (ms < 1000) 1.0 else 2.0, music.pulseSeconds(pos))
            assertEquals(music.pulse(pos), motion.swing, 1e-12)
        }
        at(2250, 4.0, rate = 2.0, period = 0.5)
        assertEquals(4.0, motion.swing, 0.0)
        val a = at(2500, 5.0, rate = 2.0)
        assertEquals(0.6, at(2750, 6.0, rate = 2.0) - a, 1e-10)
        assertEquals(1f, PlayerPianoMotion.pedalDepth(0, motion.swing, 1f), 0f)
    }

    @Test
    fun `after a pause at peak speed every wheel decelerates and rests even while scrubbing`() {
        at(0, 0.0)
        at(990, 1.98)
        at(1000, 2.0)
        var last = at(1000, 2.0, 0.0)
        var previousStep = Double.POSITIVE_INFINITY
        for (ms in 1050L..2300L step 50) {
            val now = at(ms, 2.0, 0.0)
            assertTrue(now > last && now - last < previousStep)
            previousStep = now - last
            last = now
        }
        val swing = motion.swing
        assertEquals(last, at(90_000, 189.4, 0.0, seek = true), 0.0)
        assertEquals(swing, motion.swing, 0.0)
        assertEquals(0f, SaloonChoreography.pendulumDegrees(swing, drive.activity), 0f)
        assertEquals(last, at(90_000, 189.4), 0.0)
        at(90_800, 191.0)
        assertEquals(191.0, motion.swing, 1e-9)
    }

    @Test
    fun `mid-coast resume and both directions of seek converge in one beat without reversing`() {
        at(0, 0.0)
        at(1000, 2.0, 0.0)
        at(1350, 2.0, 0.0)
        var ms = 1350L
        for (destination in listOf(2.0, 2500.38, 0.0, 2.5, -0.18)) {
            val start = motion.swing
            val wheel = motion.wheelSeconds
            at(ms, destination, seek = destination != 2.0)
            assertEquals(start, motion.swing, 1e-10)
            assertEquals(wheel, motion.wheelSeconds, 0.0)
            for (i in 1..100) {
                val before = motion.swing
                val previous = motion.wheelSeconds
                ms += 5L
                at(ms, destination + i * 0.01)
                assertTrue(motion.swing - before in 0.0..0.018)
                assertTrue(motion.wheelSeconds - previous in 0.0..0.015)
            }
            val offset = motion.swing - destination
            assertTrue(abs(offset - round(offset)) < 1e-9)
        }
    }
}
