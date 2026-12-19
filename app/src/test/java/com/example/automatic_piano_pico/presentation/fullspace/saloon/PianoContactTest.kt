package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PianoContactTest {
    private val m = PlayerPianoMechanism

    private fun MeshBuilder.points() = positionsArray().asList().chunked(3) { V3(it[0], it[1], it[2]) }

    @Test
    fun `creases and spring masks follow the actual leather without bridging folds`() {
        for (spec in m.EXHAUSTERS + m.RESERVOIR) {
            val cloth = m.bellowsLeather(spec).points().filter { it.z > 0f }.groupBy { it.y }
            val shade = PianoContact.folds(spec)
            val points = shade.points()
            assertEquals(cloth.keys, points.map { it.y }.toSet())
            points.forEach { p ->
                val edge = cloth.getValue(p.y)
                assertTrue(abs(p.x) < edge.maxOf { it.x })
                assertEquals(0.0004f, p.z - edge.first().z, 0.00001f)
            }
            for ((a, b, c) in shade.indexArray().asList().chunked(3)) {
                val heights = listOf(points[a].y, points[b].y, points[c].y)
                assertEquals(0.25f, heights.max() - heights.min(), 0.00001f)
            }
        }
    }

    @Test
    fun `every crank position keeps the joint masks on the flat part of the lid and slide plate`() {
        val corners = PianoContact.joint().points()
        for (k in 0 until m.MOTOR_PNEUMATICS) {
            val hinge = m.motorLidHinge(k)
            for (step in 0 until 360 step 3) {
                val crank = (step * PI / 180).toFloat()
                val degrees = m.motorLidDegrees(k, crank)
                val clevis = PianoContact.clevis(k, degrees)
                val valve = PianoContact.slide(m.slideValve(k, crank))
                for (corner in corners) {
                    val point = clevis + m.rotateX(corner, PianoContact.clevisAngle(degrees))
                    val lid = m.rotateX(point - hinge, degrees)
                    assertEquals(0.0064f, lid.y, 0.00001f)
                    assertTrue(abs(lid.x) < m.MOTOR_LID_WIDTH / 2f - 0.002f)
                    assertTrue(lid.z in 0.002f..(m.MOTOR_LID_DEPTH - 0.002f))
                    val face = valve + corner
                    assertEquals(m.SLIDE_VALVE_Z - 0.0017f, face.z, 0.00001f)
                    assertTrue(abs(face.x - hinge.x - 0.02f) < 0.024f)
                    assertTrue(abs(face.y - hinge.y + 0.02f) < 0.015f)
                }
            }
        }
    }

    @Test
    fun `felt shadows follow each visible hammer down the spruce without crossing the roll`() {
        val corners = PianoContact.felt().points()
        val notes = PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI
        val visible = notes.filter(PianoContact::outsideSpoolbox)
        assertTrue(visible.size in 40..55)
        for (midi in visible) {
            val rest = PianoContact.hammer(midi, 0f)
            val strike = PianoContact.hammer(midi, m.strikeDegrees(midi))
            assertTrue(rest.y - strike.y > 0.018f)
            assertEquals(m.strikeHeight(midi) - 0.008f, strike.y, 0.00001f)
            for (center in listOf(rest, strike)) {
                assertEquals(m.hammerX(midi), center.x, 0.00001f)
                for (corner in corners) {
                    val p = center + corner
                    assertTrue(abs(p.x) > PlayerPianoDesign.ROLL_BOX_HALF_WIDTH + 0.006f)
                    assertTrue(abs(p.x) < 0.68f && p.y in 0.59f..1.35f)
                    assertEquals(-0.3136f, p.z, 0.00001f)
                    assertTrue(p.z < m.stringFrontZ(midi))
                }
            }
        }
    }

    @Test
    fun `both contact profiles have transparent borders and the distant one stays faint`() {
        val pixels = PianoContact.pixels()
        val n = PianoContact.SIZE
        fun alpha(x: Int, y: Int) = pixels[y * n + x] ushr 24
        assertTrue(alpha(n / 2, n / 2) in 30..40)
        assertTrue(alpha(n / 2, n + n / 2) in 110..125)
        for (i in 0 until n) {
            for (y in listOf(0, n - 1, n, n * 2 - 1)) assertEquals(0, alpha(i, y))
            for (x in listOf(0, n - 1)) {
                assertEquals(0, alpha(x, i))
                assertEquals(0, alpha(x, n + i))
            }
        }
    }
}
