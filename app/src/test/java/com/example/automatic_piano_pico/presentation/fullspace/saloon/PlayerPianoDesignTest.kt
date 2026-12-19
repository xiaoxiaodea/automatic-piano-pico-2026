package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import com.example.automatic_piano_pico.presentation.fullspace.PianoSceneEntityNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPianoDesignTest {
    private val press = PlayerPianoDesign.PRESS_DEGREES

    @Test
    fun `pressed black keys stay above the white keys`() {
        val whiteTop = PlayerPianoDesign.WHITE_TOP_Y
        for (midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI) {
            if (!PianoKeyboardGeometry.isBlack(midi)) continue
            val pressedTop = PlayerPianoDesign.keyFrontTopY(midi, press)
            assertTrue("black key $midi sank to $pressedTop", pressedTop > whiteTop + 0.002f)
        }
    }

    @Test
    fun `a pressed white key front dips the real ten millimetre touch depth`() {
        val rest = PlayerPianoDesign.keyFrontTopY(60, 0f)
        val pressed = PlayerPianoDesign.keyFrontTopY(60, press)
        assertEquals(PlayerPianoDesign.WHITE_TOP_Y, rest, 1e-5f)
        assertEquals(0.010f, rest - pressed, 0.0006f)
    }

    @Test
    fun `black keys dip less than white keys because their fronts are nearer the pivot`() {
        val whiteDip = PlayerPianoDesign.keyFrontTopY(60, 0f) - PlayerPianoDesign.keyFrontTopY(60, press)
        val blackDip = PlayerPianoDesign.keyFrontTopY(61, 0f) - PlayerPianoDesign.keyFrontTopY(61, press)
        assertTrue(blackDip in 0.005f..whiteDip)
    }

    @Test
    fun `keys at rest sit on the keybed under the fallboard`() {
        val center = PlayerPianoDesign.keyCenter(60, 0f)
        assertEquals(PlayerPianoDesign.WHITE_TOP_Y - PlayerPianoDesign.WHITE_HEIGHT / 2f, center.y, 1e-5f)
        assertEquals((PlayerPianoDesign.KEY_BACK_Z + PlayerPianoDesign.WHITE_FRONT_Z) / 2f, center.z, 1e-5f)
    }

    @Test
    fun `the roll and its spools sit behind the upper glass`() {
        val c = PlayerPianoDesign.ROLL_CENTER
        assertTrue(PlayerPianoDesign.ROLL_WIDTH / 2f < PlayerPianoDesign.ROLL_BOX_HALF_WIDTH)
        assertTrue(c.y - PlayerPianoDesign.ROLL_HEIGHT / 2f > PlayerPianoDesign.UPPER_GLASS_BOTTOM)
        // The spool flanges (34 mm) must clear the glass in front and the frieze above.
        val flangeTop = PlayerPianoDesign.TOP_SPOOL_CENTER.y + 0.034f
        assertTrue("top spool hidden by the frieze", flangeTop < PlayerPianoDesign.UPPER_GLASS_TOP)
        assertTrue(PlayerPianoDesign.TOP_SPOOL_CENTER.z + 0.034f < PlayerPianoDesign.GLASS_Z - 0.002f)
        // The air motor and the tempo box flank the spoolbox, inside the glass.
        val m = PlayerPianoMechanism
        assertTrue(m.motorX(m.MOTOR_PNEUMATICS - 1) + m.MOTOR_LID_WIDTH / 2f < PlayerPianoDesign.UPPER_GLASS_HALF_WIDTH)
        assertTrue(m.motorX(0) - m.MOTOR_LID_WIDTH / 2f > PlayerPianoDesign.ROLL_BOX_HALF_WIDTH)
        assertTrue(m.GOVERNOR.hinge.x + m.GOVERNOR.width / 2f < -PlayerPianoDesign.ROLL_BOX_HALF_WIDTH)
        assertTrue(m.CRANKSHAFT_CENTER.y + m.CRANK_THROW < PlayerPianoDesign.UPPER_GLASS_TOP)
    }

    @Test
    fun `nothing opaque blocks the view of the roll`() {
        // Regression: a solid upper body once hid the whole roll behind its front face.
        val piano =
            MeshSet().also {
                PlayerPianoDesign.buildCase(it)
                PlayerPianoMechanism.buildStatic(it)
            }
        val roll = PlayerPianoDesign.ROLL_CENTER
        val targets =
            listOf(
                V3(0f, roll.y, roll.z),
                V3(-0.1f, roll.y + 0.08f, roll.z),
                V3(0.1f, roll.y - 0.08f, roll.z),
            )
        for ((material, mesh) in piano.entries()) {
            if (material == SaloonMaterial.GLASS) continue
            for (target in targets) {
                // Straight-on ray from a viewer in front of the piano to a point on the paper.
                val hit = firstHitZ(mesh, V3(target.x, target.y, 2f))
                assertTrue("$material blocks the roll at $target (hit z=$hit)", hit == null || hit < target.z)
            }
        }
    }

    /** Largest Z where a -Z ray from [origin] meets [mesh], or null when it misses. */
    private fun firstHitZ(
        mesh: MeshBuilder,
        origin: V3,
    ): Float? {
        val p = mesh.positionsArray()
        val idx = mesh.indexArray()
        var best: Float? = null
        for (t in 0 until idx.size / 3) {
            val a = V3(p[idx[t * 3] * 3], p[idx[t * 3] * 3 + 1], p[idx[t * 3] * 3 + 2])
            val b = V3(p[idx[t * 3 + 1] * 3], p[idx[t * 3 + 1] * 3 + 1], p[idx[t * 3 + 1] * 3 + 2])
            val c = V3(p[idx[t * 3 + 2] * 3], p[idx[t * 3 + 2] * 3 + 1], p[idx[t * 3 + 2] * 3 + 2])
            // 2D point-in-triangle in XY, then interpolate Z.
            val d = (b.y - c.y) * (a.x - c.x) + (c.x - b.x) * (a.y - c.y)
            if (kotlin.math.abs(d) < 1e-12f) continue
            val w1 = ((b.y - c.y) * (origin.x - c.x) + (c.x - b.x) * (origin.y - c.y)) / d
            val w2 = ((c.y - a.y) * (origin.x - c.x) + (a.x - c.x) * (origin.y - c.y)) / d
            val w3 = 1f - w1 - w2
            if (w1 < 0f || w2 < 0f || w3 < 0f) continue
            val z = w1 * a.z + w2 * b.z + w3 * c.z
            if (best == null || z > best) best = z
        }
        return best
    }

    @Test
    fun `the keyboard faces the listener at a comfortable distance`() {
        val frontZ = SaloonRoomDesign.PIANO_POSITION.z + PlayerPianoDesign.WHITE_FRONT_Z
        assertEquals(-1.47f, frontZ, 0.05f)
        assertTrue(SaloonRoomDesign.PIANO_POSITION.z + PlayerPianoDesign.CASE_BACK_Z > SaloonRoomDesign.BACK)
    }

    @Test
    fun `key entity names cover 88 unique PICO-safe keys`() {
        val names =
            (PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI)
                .map(PianoKeyboardGeometry::entityName)
        assertEquals(88, names.toSet().size)
        assertTrue(names.all(PianoSceneEntityNames::isPicoSafe))
    }

    @Test
    fun `case and room build non-empty per-material meshes`() {
        val piano =
            MeshSet().also {
                PlayerPianoDesign.buildCase(it)
                PlayerPianoMechanism.buildStatic(it)
            }
        val room =
            MeshSet().also {
                SaloonRoomDesign.build(it)
                SaloonAutomataDesign.buildStatic(it)
                BandAutomataDesign.build(it)
            }
        for (m in listOf(SaloonMaterial.VENEER, SaloonMaterial.VENEER_TURNED, SaloonMaterial.BRASS, SaloonMaterial.GLASS, SaloonMaterial.CAST_GOLD, SaloonMaterial.STEEL)) {
            assertTrue("$m missing from the piano", m in piano.entries())
        }
        for (m in listOf(SaloonMaterial.FLOOR, SaloonMaterial.WAINSCOT, SaloonMaterial.WALLPAPER, SaloonMaterial.TIN_CEILING)) {
            assertTrue("$m missing from the room", m in room.entries())
        }
        // One merged mesh per material: static geometry stays a small, fixed share of the
        // Full Space draw-call budget no matter how many parts the room and mechanism have.
        assertTrue(piano.entries().size + room.entries().size <= 52)
    }
}
