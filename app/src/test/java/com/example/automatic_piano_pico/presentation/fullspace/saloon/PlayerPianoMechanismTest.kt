package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPianoMechanismTest {
    private val m = PlayerPianoMechanism
    private val notes = PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI

    @Test
    fun `every hammer lands exactly on its strings and rests well clear of them`() {
        for (midi in notes) {
            val string = m.stringFrontZ(midi)
            val strike = m.strikeDegrees(midi)
            assertTrue("hammer $midi swings away from the strings", strike < 0f)
            assertEquals("hammer $midi misses its string", string, m.hammerFeltFrontZ(midi, strike), 0.0005f)
            val travel = m.hammerFeltFrontZ(midi, 0f) - string
            assertTrue("hammer $midi blow is only ${travel * 1000} mm", travel > 0.03f)
        }
    }

    @Test
    fun `dampers rest on their strings and lift clear when the key goes down`() {
        for (midi in notes) {
            if (!m.hasDamper(midi)) continue
            assertEquals(m.stringFrontZ(midi), m.damperFeltFrontZ(midi, 0f), 1e-4f)
            assertTrue(m.damperFeltFrontZ(midi, m.DAMPER_LIFT_DEGREES) - m.stringFrontZ(midi) > 0.015f)
        }
        assertTrue("the top octaves are undamped, like a real piano", !m.hasDamper(PianoKeyboardGeometry.LAST_MIDI))
    }

    @Test
    fun `the stack stands in front of the action and below the hammer line`() {
        val positions = HashSet<Pair<Int, Int>>()
        for (midi in notes) {
            val h = m.pneumaticHinge(midi)
            assertTrue("pneumatic $midi in front of the hammer butts", h.z > m.HAMMER_PIVOT_Z)
            assertTrue("pneumatic $midi behind the glass", h.z + m.PNEUMATIC_DEPTH < PlayerPianoDesign.GLASS_Z - 0.01f)
            val openTop = h.y + m.PNEUMATIC_DEPTH * kotlin.math.sin(Math.toRadians(m.PNEUMATIC_OPEN_DEGREES.toDouble())).toFloat() + 0.005f
            assertTrue("pneumatic $midi hides the hammer heads", openTop < m.strikeHeight(midi) - 0.06f)
            assertTrue(abs(h.x) + m.PNEUMATIC_WIDTH / 2f < PlayerPianoDesign.SIDE_INNER_X)
            assertTrue("two pneumatics share a place", positions.add((h.x * 1000).toInt() to m.pneumaticDeck(midi)))
        }
        // Neighbouring pneumatics on a deck never touch.
        val pitch = 2f * m.STACK_HALF_WIDTH / (PianoKeyboardGeometry.KEY_COUNT / 2 - 1)
        assertTrue(pitch > m.PNEUMATIC_WIDTH)
        assertTrue(m.pneumaticDegrees(1f) < m.pneumaticDegrees(0f))
    }

    @Test
    fun `the tracker bar has the real nine holes to the inch and fits the roll`() {
        assertEquals(0.002822f, m.TRACKER_HOLE_PITCH, 0.000005f)
        assertTrue(m.TRACKER_HOLE_PITCH * (PianoKeyboardGeometry.KEY_COUNT - 1) < PlayerPianoDesign.ROLL_WIDTH)
        val d = PlayerPianoDesign
        assertTrue("music roll on top", d.TOP_SPOOL_CENTER.y > d.ROLL_CENTER.y)
        assertTrue("take-up spool below", d.BOTTOM_SPOOL_CENTER.y < d.ROLL_CENTER.y)
    }

    @Test
    fun `the paper winds from the music roll onto the take-up spool`() {
        val winding = PaperWinding(15f)
        assertTrue(winding.topRadius(0f) <= PaperWinding.MAX_RADIUS + 1e-5f)
        assertEquals(PlayerPianoDesign.SPOOL_RADIUS, winding.topRadius(15f), 1e-5f)
        assertTrue(winding.bottomRadius(15f) > winding.bottomRadius(0f))
        // Paper is conserved: the wound areas always add up to the same length × thickness.
        fun area(x: Float) =
            PI.toFloat() * (winding.topRadius(x) * winding.topRadius(x) + winding.bottomRadius(x) * winding.bottomRadius(x))
        assertEquals(area(0f), area(7.3f), 1e-6f)
        // A spool turns by travel / radius.
        val x = 6f
        val dx = 0.001f
        assertEquals(dx / winding.bottomRadius(x), winding.bottomRadians(x + dx) - winding.bottomRadians(x), 1e-3f)
        assertEquals(dx / winding.topRadius(x), winding.topRadians(x + dx) - winding.topRadians(x), 1e-3f)
    }

    @Test
    fun `the chain runs continuously round both sprockets`() {
        val loop = m.CHAIN
        val distance = PlayerPianoDesign.BOTTOM_SPOOL_CENTER.y - m.CRANKSHAFT_CENTER.y
        assertTrue(loop.length > 2f * abs(distance))
        val step = loop.length / 500f
        var prev = loop.at(0f).first
        for (i in 1..500) {
            val p = loop.at(i * step).first
            val gap = sqrt((p.u - prev.u) * (p.u - prev.u) + (p.v - prev.v) * (p.v - prev.v))
            assertTrue("chain jumps at $i ($gap)", gap < step * 1.05f)
            prev = p
        }
        // Each link sits on a sprocket circle or on a straight run between them.
        val (start, _) = loop.at(0f)
        val c1 = PlayerPianoDesign.BOTTOM_SPOOL_CENTER
        val r = sqrt((start.u - c1.y) * (start.u - c1.y) + (start.v - c1.z) * (start.v - c1.z))
        assertEquals(m.TAKE_UP_SPROCKET_RADIUS, r, 1e-4f)
    }

    @Test
    fun `motor connecting rods keep their length through a whole turn`() {
        for (k in 0 until m.MOTOR_PNEUMATICS) {
            var a = 0f
            while (a < 2f * PI.toFloat()) {
                val degrees = m.motorLidDegrees(k, a)
                assertTrue("lid $k at $degrees°", degrees in 2f..30f)
                val rod = (m.motorLidAttach(k, degrees) - m.crankPin(k, a)).length()
                assertEquals(m.MOTOR_ROD_LENGTH, rod, 0.000002f)
                val valveRod = m.slideValve(k, a) + m.VALVE_EYE - m.eccentric(k, a)
                assertEquals(m.VALVE_ROD_LENGTH, valveRod.length(), 0.000002f)
                assertTrue(m.motorLidAttach(k, degrees).z < PlayerPianoDesign.GLASS_Z - 0.005f)
                a += 0.3f
            }
        }
        // Five pneumatics 72° apart: never all at the same opening.
        val openings = (0 until m.MOTOR_PNEUMATICS).map { m.motorLidDegrees(it, 0.4f) }
        assertTrue(openings.max() - openings.min() > 5f)
    }

    @Test
    fun `the wind supply stays in the lower case through a full pedal stroke`() {
        val bottom = PlayerPianoDesign.LOWER_GLASS_BOTTOM
        val top = PlayerPianoDesign.LOWER_GLASS_TOP
        for (spec in m.EXHAUSTERS) {
            val open = spec.hinge.y - spec.depth * kotlin.math.sin(Math.toRadians(spec.maxDegrees.toDouble())).toFloat()
            assertTrue("exhauster drops below the glass", open > bottom)
        }
        val r = m.RESERVOIR
        assertTrue(r.hinge.y + PlayerPianoMotion.bellowsHeight(r, r.maxDegrees) + 0.02f < top)
        // Each pitman rod is effectively rigid from pedal up to pedal down.
        for (foot in 0..1) {
            for (step in 0..40) {
                val depth = step / 40f
                val treadle = PlayerPianoMotion.treadleDegrees(depth)
                val exhaust = PlayerPianoMotion.exhausterDegrees(foot, depth)
                val arm = m.TREADLE_HINGES[foot] + m.rotateX(m.TREADLE_ARM, -treadle)
                val grip = m.pitmanGrip(foot, exhaust)
                assertEquals(m.PITMAN_LENGTH, (grip - arm).length(), 0.000002f)
            }
        }
    }

    @Test
    fun `moving part meshes are non-empty`() {
        val builders =
            listOf(
                m.hammerWood(), m.hammerFelt(), m.damperWire(), m.damperWood(), m.damperFelt(),
                m.pneumaticLid(), m.pneumaticSkirt(), m.sprocket(0.04f, 32), m.chainLink(), m.crankshaft(),
                m.motorLid(), m.connectingRod(), m.slideValve(), m.bellowsBoard(m.RESERVOIR), m.bellowsLeather(m.RESERVOIR),
                m.coilSpring(0.009f, 0.0012f, 9), m.treadle(), m.treadleTread(), m.gaugeNeedle(0.02f), m.gaugeHub(),
                m.brassHandle(), m.paperWinding(),
            )
        builders.forEach { assertTrue(!it.isEmpty) }
    }
}
