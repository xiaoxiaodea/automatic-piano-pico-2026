package com.example.automatic_piano_pico.presentation.fullspace.saloon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaloonDriveClockTest {
    private val clock = SaloonDriveClock()

    private fun sample(ms: Long, speed: Double, pulseSeconds: Double = 0.5, pulsesPerBar: Double = 4.0) {
        clock.update(ms * 1_000_000L, speed, pulseSeconds, pulsesPerBar)
    }

    @Test
    fun `an idle player holds every phase and a pause coasts to an exact stop in 1300 ms`() {
        sample(0, 0.0)
        sample(1_000, 1.0)
        assertEquals(0.0, clock.seconds, 0.0)
        sample(3_000, 0.0)
        assertEquals(1f, clock.rate, 0f)
        val start = clock.seconds
        var previousSpeed = clock.rate
        var previousTime = start
        for (i in 1..13) {
            sample(3_000L + i * 100, 0.0)
            assertTrue(clock.seconds > previousTime)
            assertTrue(clock.rate < previousSpeed)
            assertEquals(clock.rate, clock.activity, 0f)
            assertEquals(clock.rate * 0.5f, clock.barsPerSecond, 1e-6f)
            previousSpeed = clock.rate
            previousTime = clock.seconds
        }
        assertEquals(0f, clock.rate, 0f)
        assertEquals(0f, clock.activity, 0f)
        assertEquals(0f, clock.barsPerSecond, 0f)
        assertEquals(start + 0.65, clock.seconds, 1e-12)
        val stopped = listOf(clock.seconds, clock.pulse, clock.bar)
        val planets = OrreryDesign.ORBITS.map { it.degreesAt(clock.seconds) }
        sample(90_000, 0.0, 0.9, 3.0)
        assertEquals(stopped, listOf(clock.seconds, clock.pulse, clock.bar))
        assertEquals(planets, OrreryDesign.ORBITS.map { it.degreesAt(clock.seconds) })
    }

    @Test
    fun `resuming halfway through a coast picks up the current phase and speed at the new multiplier`() {
        sample(0, 2.0)
        sample(1_000, 0.0)
        sample(1_650, 0.0)
        val phase = clock.seconds
        assertEquals(1f, clock.rate, 0f)
        sample(1_650, 1.5)
        assertEquals(phase, clock.seconds, 0.0)
        assertEquals(1f, clock.rate, 0f)
        sample(1_850, 1.5)
        assertEquals(1.25f, clock.rate, 0f)
        sample(2_050, 1.5)
        assertEquals(1.5f, clock.rate, 0f)
        assertEquals(phase + 0.5, clock.seconds, 1e-12)
        sample(2_550, 0.5)
        sample(2_950, 0.5)
        assertEquals(0.5f, clock.rate, 0f)
        assertEquals(1f, clock.activity, 0f)
        assertEquals(phase + 0.5 + 0.75 + 0.4, clock.seconds, 1e-12)
    }

    @Test
    fun `seeking and changing score tempo cannot rewind the drives or restart a paused machine`() {
        sample(0, 1.0)
        sample(2_000, 1.0)
        val before = listOf(clock.seconds, clock.pulse, clock.bar)
        sample(2_000, 1.0, 0.8, 3.0)
        assertEquals(before, listOf(clock.seconds, clock.pulse, clock.bar))
        sample(2_400, 1.0, 0.8, 3.0)
        assertEquals(1f, clock.rate, 0f)
        assertEquals(1f / 2.4f, clock.barsPerSecond, 1e-6f)
        val lastBar = clock.bar
        sample(4_800, 0.0, 0.8, 3.0)
        assertEquals(lastBar + 1.0, clock.bar, 1e-12)
        val coasting = clock.bar
        sample(5_000, 0.0, 0.4, 2.0)
        sample(6_100, 0.0, 0.6, 5.0)
        assertEquals(coasting + 0.65 / 2.4, clock.bar, 1e-12)
        assertEquals(0f, clock.barsPerSecond, 0f)
    }

    @Test
    fun `coasting distance is independent of display cadence and a missing final frame`() {
        sample(0, 1.5)
        sample(1_000, 0.0)
        sample(8_000, 0.0)
        val fine = SaloonDriveClock()
        for (ms in 0L..8_000L step 5) {
            fine.update(ms * 1_000_000L, if (ms < 1_000L) 1.5 else 0.0, 0.5, 4.0)
        }
        assertEquals(1.5 * (0.8 + 0.65), fine.seconds, 1e-12)
        assertEquals(fine.seconds, clock.seconds, 0.0)
        assertEquals(fine.bar, clock.bar, 0.0)
        assertEquals(fine.pulse, clock.pulse, 0.0)
        assertEquals(0f, clock.rate, 0f)
    }
}
