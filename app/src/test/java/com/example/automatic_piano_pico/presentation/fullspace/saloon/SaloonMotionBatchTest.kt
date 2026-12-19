package com.example.automatic_piano_pico.presentation.fullspace.saloon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaloonMotionBatchTest {
    @Test
    fun rigidChainRunsFollowEveryRollerAndTangentAcrossPitchWrap() {
        val m = PlayerPianoMechanism
        val loop = m.CHAIN
        val pitch = loop.length / m.CHAIN_LINKS
        val runs = loop.linkRuns(m.CHAIN_LINKS)
        assertEquals(7, runs.size)
        assertEquals((0 until m.CHAIN_LINKS).toList(), runs.flatMap { it.toList() })
        for (run in runs) {
            val (pivot, initial) = loop.at(run.first * pitch)
            for (step in 0..64) {
                val advance = step * pitch / 64f
                val (moved, next) = loop.at(run.first * pitch + advance)
                val c = initial.u * next.u + initial.v * next.v
                val s = initial.u * next.v - initial.v * next.u
                for (index in run) {
                    val (rest, tan) = loop.at(index * pitch)
                    val (p, dir) = loop.at(index * pitch + advance)
                    val u = rest.u - pivot.u
                    val v = rest.v - pivot.v
                    assertEquals(p.u, moved.u + c * u - s * v, 0.000001f)
                    assertEquals(p.v, moved.v + s * u + c * v, 0.000001f)
                    assertEquals(dir.u, c * tan.u - s * tan.v, 0.00002f)
                    assertEquals(dir.v, s * tan.u + c * tan.v, 0.00002f)
                }
            }
        }
    }

    @Test
    fun hingeAndSlideContactsFollowTheMovingSurfacesExactly() {
        val m = PlayerPianoMechanism
        for (k in 0 until m.MOTOR_PNEUMATICS) {
            val pivot = m.motorLidHinge(k)
            val seat = PianoContact.clevis(k, 0f) - pivot
            for (step in 0..48) {
                val angle = step * (2f * Math.PI.toFloat() / 48f)
                val degrees = m.motorLidDegrees(k, angle)
                val predicted = pivot + m.rotateX(seat, -degrees)
                assertTrue((predicted - PianoContact.clevis(k, degrees)).length() < 0.000001f)
                assertEquals(PianoContact.clevisAngle(degrees), PianoContact.clevisAngle(0f) - degrees, 1e-6f)
                val valve = m.slideValve(k, angle)
                assertTrue((valve + PianoContact.slide(V3.ZERO) - PianoContact.slide(valve)).length() < 0.000001f)
            }
        }
    }
}
