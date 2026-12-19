package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BandAutomataRigTest {
    @Test
    fun `active mallets match every old full scan pose through a dense chord and retriggers`() {
        val count = XylophoneAutomatonDesign.BARS
        val mallets = MalletMotion(count)
        val hits = LongArray(count)
        val shown = FloatArray(count)
        for (ms in 0..480) {
            val now = 1_000_000_000L + ms * 1_000_000L
            for (i in 0 until count) {
                if (ms == 0 || ms == 12 && i % 2 == 0 || ms == 146 && i % 3 == 0 || ms == 230 && i == count - 1) {
                    hits[i] = now
                    mallets.strike(i, now)
                }
            }
            val expected = mutableListOf<Pair<Int, Float>>()
            val actual = mutableListOf<Pair<Int, Float>>()
            for (i in hits.indices) {
                val f = strikeTravel(hits[i], now)
                if (abs(f - shown[i]) < 0.01f && !(f == 0f && shown[i] != 0f)) continue
                shown[i] = f
                expected.add(i to f)
            }
            mallets.frame(now) { index, f -> actual.add(index to f) }
            assertEquals("at ms $ms", expected, actual)
        }
        assertTrue(shown.all { it == 0f })
    }

    @Test
    fun `wheel shadow barrel shafts and governor settle together without following score seeks`() {
        val pose = BandDrivePose()
        val pulse = PulseFrame()
        pose.update(pulse)
        assertTrue(pose.turnWheels && pose.turnShafts && pose.moveGovernor)
        for (step in 0..9) {
            pulse.wheelSeconds += (10 - step) / 80.0
            pulse.motionBar += (10 - step) / 160.0
            pulse.motionBarsPerSecond = (9 - step) / 10f
            val previous = pose.degrees
            pose.update(pulse)
            assertTrue(pose.turnWheels && pose.turnShafts)
            if (step != 0) assertTrue(pose.degrees < previous)
        }
        assertEquals(BandCouplingDesign.MIN_DEGREES, pose.degrees, 0f)
        repeat(100) {
            pulse.position = it * 2.0
            pulse.motionSeconds = it * 2.0
            pulse.bar = it * 3.0
            pose.update(pulse)
            assertFalse(pose.turnWheels || pose.turnShafts || pose.moveGovernor)
        }
        val stopped = pose.seconds
        pulse.wheelSeconds += 0.001
        pulse.motionBar += 0.0005
        pulse.motionBarsPerSecond = 0.1f
        pose.update(pulse)
        assertTrue(pose.turnWheels && pose.turnShafts && pose.moveGovernor)
        assertEquals(stopped + 0.001, pose.seconds, 0.0)
    }
}
