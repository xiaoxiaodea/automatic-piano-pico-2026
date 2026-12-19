package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import kotlin.math.PI
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPianoGeometryTest {
    private val m = PlayerPianoMechanism
    private val d = PlayerPianoDesign
    private val notes = PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI

    @Test
    fun keysClearTheBedAndNeighbouringSharpsThroughTheDip() {
        val profiles = notes.map { KeyProfile.forNote(it) }
        assertEquals(36, profiles.count { it == KeyProfile.SHARP })
        assertEquals(1, profiles.count { it == KeyProfile.FULL })
        assertEquals(KeyProfile.entries.toSet(), profiles.toSet())
        val vertices = KeyProfile.entries.associateWith { it.mesh().positionsArray().asList().chunked(3) }
        for (note in notes) {
            val profile = KeyProfile.forNote(note)
            val sharps = listOf(note - 1, note + 1).filter { it in notes && PianoKeyboardGeometry.isBlack(it) }
            for (step in 0..5) {
                val angle = d.PRESS_DEGREES * step / 5
                val centre = d.keyCenter(note, angle)
                for ((x, y, z) in vertices.getValue(profile)) {
                    val p = centre + m.rotateX(V3(x, y, z), angle)
                    assertTrue(p.y >= d.KEYBED_TOP)
                    if (p.z <= d.KEY_BACK_Z + d.BLACK_LENGTH + 0.0007f) {
                        for (sharp in sharps) assertTrue(abs(p.x - d.keyPivot(sharp).x) > d.BLACK_WIDTH / 2f)
                    }
                }
            }
        }
    }

    @Test
    fun trackerInletsAndStringCoursesLineUp() {
        val tubes = notes.map { m.trackerTube(m.index(it)) }
        assertEquals(88, tubes.map { it.last() }.distinct().size)
        tubes.zipWithNext { a, b -> assertEquals(m.TRACKER_HOLE_PITCH, b.first().x - a.first().x, 1e-6f) }
        for (note in notes) {
            val impact = m.hammerPivot(note) + m.rotateX(m.HAMMER_FELT_FRONT, m.strikeDegrees(note))
            assertEquals(impact.x, m.stringX(note, impact.y), 1e-6f)
            val felt = m.damperPivot(note) + m.DAMPER_HEAD
            if (m.hasDamper(note)) assertEquals(felt.x, m.stringX(note, felt.y), 1e-6f)
        }
    }

    @Test
    fun freePaperSpansMeetEachWindingTangentially() {
        for ((edge, axis) in listOf(d.TOP_EDGE to d.TOP_SPOOL_CENTER, d.BOTTOM_EDGE to d.BOTTOM_SPOOL_CENTER)) {
            for (step in 0..40) {
                val radius = d.SPOOL_RADIUS + (PaperWinding.MAX_RADIUS - d.SPOOL_RADIUS) * step / 40
                val point = m.paperTangent(edge, axis, radius)
                val lead = edge - point
                val radial = point - axis
                assertEquals(radius, radial.length(), 1e-6f)
                assertEquals(0f, radial.y * lead.y + radial.z * lead.z, 1e-7f)
            }
        }
    }

    @Test
    fun chainClosesAtWholePitchesOnBothSprockets() {
        assertEquals(m.CHAIN.length, m.CHAIN_LINKS * m.CHAIN_PITCH, 1e-6f)
        assertEquals(m.TAKE_UP_SPROCKET_TEETH * m.CHAIN_PITCH, 2f * PI.toFloat() * m.TAKE_UP_SPROCKET_RADIUS, 1e-6f)
        assertEquals(m.MOTOR_SPROCKET_TEETH * m.CHAIN_PITCH, 2f * PI.toFloat() * m.MOTOR_SPROCKET_RADIUS, 1e-6f)
        assertTrue(m.hammerFelt().indexCount / 3 <= 40)
    }

    @Test
    fun registerTurnsOneToothPerSupplyRevolutionAndClearsTheRoll() {
        val register = PlayerPianoCounter
        val (wheel, dial) = register.train.shafts
        val r = wheel.wheels.single().radius
        assertEquals(r + dial.wheels.single().radius, wheel.y - dial.y, 1e-6f)
        for (shaft in listOf(wheel, dial)) {
            val pitch = 2f * PI.toFloat() / shaft.wheels.single().teeth
            val direction = if (shaft === wheel) 1f else -1f
            val base = register.axis(shaft)
            val radius = shaft.wheels.single().radius + PlayerPianoGears.TOOTH_HEIGHT / 2f
            assertTrue(base.x + radius < -d.ROLL_BOX_HALF_WIDTH - 0.006f)
            assertTrue(base.x - radius > m.GOVERNOR.hinge.x + m.GOVERNOR.width / 2f)
            for (step in 0..20) {
                val angle = PI.toFloat() * step
                val arc = register.radians(shaft, angle + PI.toFloat() * 2f) - register.radians(shaft, angle)
                assertEquals(direction * pitch, arc, 2e-6f)
            }
        }
    }

    @Test
    fun visibleSpringsStayBetweenTheGlassAndBellowsDuringTheStroke() {
        val wind = PlayerPianoWindwork
        for (spec in m.EXHAUSTERS + m.RESERVOIR) {
            val reservoir = spec == m.RESERVOIR
            for (x in wind.seatOffsets(spec)) {
                val socket = wind.socket(spec, x)
                for (i in 0..40) {
                    val degrees = spec.minDegrees + i * (spec.maxDegrees - spec.minDegrees) / 40f
                    val angle = if (reservoir) -degrees else degrees
                    val seat = wind.springSeat(spec, x, angle)
                    val board = spec.hinge + m.rotateX(V3(x, 0f, spec.depth), angle)
                    assertTrue(seat.z > board.z + 0.012f)
                    assertTrue(maxOf(seat.z, socket.z) + 0.015f < d.LOWER_GLASS_Z - 0.002f)
                    assertTrue((seat - socket).length() > 0.012f)
                    assertEquals(reservoir, seat.y > socket.y)
                    if (reservoir) assertEquals(1f - i / 40f, wind.reading(degrees), 1e-6f)
                }
            }
        }
    }

    @Test
    fun fineFittingsShareTheExistingCaseMaterialsAndKeepACompactMesh() {
        val fittings = MeshSet()
        PlayerPianoCasework.build(fittings)
        PlayerPianoWindwork.build(fittings)
        PlayerPianoCounter.build(fittings)
        val triangles = fittings.entries().values.sumOf { it.indexCount / 3 }
        val moving = PlayerPianoCounter.train.shafts.sumOf { PlayerPianoCounter.wheel(it).indexCount / 3 }
        println("Piano fittings: $triangles static triangles, $moving on the register wheels")
        assertTrue(triangles < 18000)
        assertTrue(moving < 2500)
        for (mesh in fittings.entries().values + listOf(m.motorRod(), m.valveRod(), m.pitman(), m.returnSpring())) {
            assertTrue(mesh.positionsArray().all { it.isFinite() })
            assertTrue(mesh.indexArray().all { it in 0 until mesh.vertexCount })
        }
    }
}
