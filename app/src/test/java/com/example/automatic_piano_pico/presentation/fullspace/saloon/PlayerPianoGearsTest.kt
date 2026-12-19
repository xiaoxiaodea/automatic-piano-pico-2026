package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPianoGearsTest {
    private val g = PlayerPianoGears

    private fun distance(
        a: GearShaft,
        b: GearShaft,
    ) = hypot(a.y - b.y, a.z - b.z)

    /** Outer radius a shaft sweeps on [layer], or 0 if it has nothing there. */
    private fun sweep(
        s: GearShaft,
        layer: Int,
    ): Float {
        val wheel = s.wheels.firstOrNull { it.layer == layer }?.let { it.radius + g.TOOTH_HEIGHT / 2f } ?: 0f
        val fly = if (s.fly && layer >= 3) g.FLY_RADIUS else 0f
        return maxOf(wheel, fly)
    }

    @Test
    fun `meshing wheels sit exactly a pitch-radius sum apart`() {
        for (train in g.TRAINS) {
            for ((a, b, layer) in train.meshes) {
                val wa = train.shafts[a].wheels.single { it.layer == layer }
                val wb = train.shafts[b].wheels.single { it.layer == layer }
                assertEquals(wa.radius + wb.radius, distance(train.shafts[a], train.shafts[b]), 1e-5f)
                // Opposite senses, speeds in the tooth ratio.
                assertEquals(-train.shafts[a].ratio * wa.teeth / wb.teeth, train.shafts[b].ratio, 1e-4f)
            }
        }
    }

    @Test
    fun `teeth interlock at every angle`() {
        for (train in g.TRAINS) {
            for ((a, b, layer) in train.meshes) {
                val sa = train.shafts[a]
                val sb = train.shafts[b]
                val wa = sa.wheels.single { it.layer == layer }
                val wb = sb.wheels.single { it.layer == layer }
                val contact = atan2(sb.z - sa.z, sb.y - sa.y)
                for (input in listOf(0f, 0.37f, 2.1f, 17.3f, -5.9f)) {
                    // Arc from the contact point back to the nearest tooth of each wheel: a tooth
                    // of one meets the middle of a gap of the other, half a pitch apart.
                    val ta = wrap(contact - sa.angle(input), 2f * PI.toFloat() / wa.teeth) * wa.radius
                    val tb = wrap(contact + PI.toFloat() - sb.angle(input), 2f * PI.toFloat() / wb.teeth) * wb.radius
                    val phase = wrap(ta + tb - g.PITCH / 2f, g.PITCH)
                    assertTrue("${sa.name}→${sb.name} out of mesh by $phase m at $input", minOf(phase, g.PITCH - phase) < 2e-4f)
                }
            }
        }
    }

    @Test
    fun `no wheel touches a wheel or axle it does not mesh with`() {
        for (train in g.TRAINS) {
            val partners = train.meshes.map { (a, b, layer) -> Triple(minOf(a, b), maxOf(a, b), layer) }.toSet()
            for (i in train.shafts.indices) {
                for (j in train.shafts.indices) {
                    if (i == j) continue
                    val d = distance(train.shafts[i], train.shafts[j])
                    // Every axle runs through all layers.
                    for (layer in 0 until g.LAYERS) {
                        assertTrue("${train.shafts[j].name}'s axle runs through ${train.shafts[i].name}", sweep(train.shafts[i], layer) + 0.0035f < d)
                    }
                    if (j < i) continue
                    for (layer in 0 until g.LAYERS) {
                        if (Triple(i, j, layer) in partners) continue
                        val clear = d - sweep(train.shafts[i], layer) - sweep(train.shafts[j], layer)
                        val bothThere = sweep(train.shafts[i], layer) > 0f && sweep(train.shafts[j], layer) > 0f
                        assertTrue("${train.shafts[i].name} and ${train.shafts[j].name} collide on layer $layer", !bothThere || clear > 0.002f)
                    }
                }
            }
        }
    }

    @Test
    fun `every wheel turns inside its glazed tower`() {
        for (train in g.TRAINS) {
            for (s in train.shafts) {
                val r = (0 until g.LAYERS).maxOf { sweep(s, it) }
                assertTrue("${s.name} below the floor", s.y - r > g.TOWER_BOTTOM)
                assertTrue("${s.name} above the roof", s.y + r < g.TOWER_TOP - 0.02f)
                assertTrue("${s.name} through the back", s.z - r > g.TOWER_BACK_Z + 0.014f)
                assertTrue("${s.name} through the front glass", s.z + r < g.TOWER_FRONT_Z - 0.004f)
                for (w in s.wheels) {
                    val x = abs(train.layerX(w.layer))
                    assertTrue(x - g.THICKNESS > g.TOWER_INNER_X && x + g.PINION_THICKNESS / 2f < g.BRIDGE_X - 0.003f)
                }
            }
        }
        // The towers stand outside the case and under the lid, clear of the bay posts.
        val post = SaloonRoomDesign.GALLERY_POSTS.minOf { abs(it) } - 0.085f
        assertTrue(g.TOWER_OUTER_X + 0.02f < post)
        assertTrue(g.TOWER_TOP <= PlayerPianoDesign.FRIEZE_TOP)
    }

    @Test
    fun `the trains reduce to a slow last wheel and whirl a fly`() {
        val treble = g.TREBLE.shafts
        assertTrue(abs(treble.first { it.name == "treble_5" }.ratio) < 0.01f)
        assertTrue(abs(treble.first { it.fly }.ratio) > 2f)
        assertTrue(abs(g.BASS.shafts.first { it.fly }.ratio) > 5f)
    }

    private fun wrap(
        v: Float,
        period: Float,
    ): Float {
        val r = v % period
        return if (r < 0f) r + period else r
    }
}
