package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MachineDrivesTest {
    private val drives = MachineDrives.ALL
    private val m = MachineDrives

    private fun wrap(
        v: Float,
        period: Float,
    ): Float {
        val r = v % period
        return if (r < 0f) r + period else r
    }

    private fun reach(s: GearShaft) = s.wheels.maxOf { it.radius + PlayerPianoGears.TOOTH_HEIGHT * it.pitch / PlayerPianoGears.PITCH / 2f }

    @Test
    fun `the drives' wheels mesh at their pitch radii and interlock at every angle`() {
        for (d in drives) {
            val t = d.train
            for ((a, b, layer) in t.meshes) {
                val sa = t.shafts[a]
                val sb = t.shafts[b]
                val wa = sa.wheels.single { it.layer == layer }
                val wb = sb.wheels.single { it.layer == layer }
                assertEquals(wa.radius + wb.radius, hypot(sa.y - sb.y, sa.z - sb.z), 1e-5f)
                val contact = atan2(sb.z - sa.z, sb.y - sa.y)
                for (input in listOf(0f, 1.3f, 40.7f, -7.1f)) {
                    val ta = wrap(contact - sa.angle(input), 2f * PI.toFloat() / wa.teeth) * wa.radius
                    val tb = wrap(contact + PI.toFloat() - sb.angle(input), 2f * PI.toFloat() / wb.teeth) * wb.radius
                    val phase = wrap(ta + tb - wa.pitch / 2f, wa.pitch)
                    assertTrue("${sa.name}→${sb.name} out of mesh", minOf(phase, wa.pitch - phase) < 3e-4f)
                }
            }
            // A 16:1 reduction: the drum turns half a turn a bar, the crank eight.
            assertEquals(1f / 16f, abs(d.drum.ratio), 1e-5f)
            assertEquals(PI.toFloat(), d.drum.angle(d.inputRadians(1.0)) - d.drum.angle(d.inputRadians(0.0)), 1e-3f)
            // Both sides are the same train, mirrored.
            assertEquals(m.DRUMS.drum.y, m.XYLOPHONE.drum.y, 1e-6f)
        }
    }

    @Test
    fun `the miter pair meets on the pitch circles and its teeth interlock at every angle`() {
        val r = m.BEVEL_RADIUS
        val pitch = 2f * PI.toFloat() * r / m.BEVEL_TEETH
        for (d in drives) {
            val c = d.crank
            // Both pitch circles pass through the contact, straight over the crank's axis.
            val contact = V3(d.x(m.CRANK_MITER_X), c.y + r, c.z)
            val crankCentre = V3(d.x(m.CRANK_MITER_X), c.y, c.z)
            val spindle = d.spindleBase
            assertEquals(0f, (contact - crankCentre).length() - r, 1e-5f)
            assertEquals(0f, (contact - spindle).length() - r, 1e-5f)
            assertEquals(spindle.y, contact.y, 1e-6f)
            for (input in listOf(0f, 0.37f, 2.9f, 41.3f, -5.5f)) {
                val crankAngle = c.angle(input)
                val spin = d.spindleRadians(crankAngle)
                val crankTeeth = (0 until m.BEVEL_TEETH).map { k -> crankCentre + Rot3.aboutX(Math.toDegrees((crankAngle + 2.0 * PI * k / m.BEVEL_TEETH)).toFloat()).apply(V3(0f, r, 0f)) }
                val spindleTeeth = (0 until m.BEVEL_TEETH).map { k -> spindle + Rot3.aboutY(Math.toDegrees((spin + 2.0 * PI * k / m.BEVEL_TEETH)).toFloat()).apply(V3(r, 0f, 0f)) }
                // Near the contact the teeth alternate: each crank tooth sits half a pitch from the
                // nearest spindle tooth, never on it.
                val near = crankTeeth.filter { (it - contact).length() < pitch * 1.2f }
                assertTrue(near.isNotEmpty())
                for (tooth in near) {
                    val gap = spindleTeeth.minOf { (it - tooth).length() }
                    assertEquals("${d.name} miter teeth collide at $input", pitch / 2f, gap, pitch * 0.12f)
                }
                // Turning on, the contact points of both wheels move the same way (they roll together).
                val dc = Rot3.aboutX(Math.toDegrees(crankAngle.toDouble() + 0.01).toFloat()).apply(V3(0f, r, 0f)) - Rot3.aboutX(Math.toDegrees(crankAngle.toDouble()).toFloat()).apply(V3(0f, r, 0f))
                val spinOn = d.spindleRadians(crankAngle + 0.01f)
                val ds = Rot3.aboutY(Math.toDegrees(spinOn.toDouble()).toFloat()).apply(V3(r, 0f, 0f)) - Rot3.aboutY(Math.toDegrees(spin.toDouble()).toFloat()).apply(V3(r, 0f, 0f))
                assertTrue(dc.x * ds.x + dc.y * ds.y + dc.z * ds.z > 0f)
            }
        }
    }

    @Test
    fun `no wheel, flywheel, drum or governor part runs into another along the standard`() {
        for (d in drives) {
            val t = d.train
            val partners = t.meshes.map { (a, b, layer) -> Triple(minOf(a, b), maxOf(a, b), layer) }.toSet()
            for (i in t.shafts.indices) for (j in t.shafts.indices) {
                if (i == j) continue
                val si = t.shafts[i]
                val sj = t.shafts[j]
                val dist = hypot(si.y - sj.y, si.z - sj.z)
                // Every axle runs through all the layers.
                assertTrue("${sj.name}'s axle runs through ${si.name}'s wheels", reach(si) + 0.0055f < dist)
                if (j < i) continue
                for (wi in si.wheels) for (wj in sj.wheels) {
                    if (wi.layer != wj.layer || Triple(i, j, wi.layer) in partners) continue
                    assertTrue("${si.name} and ${sj.name} collide", wi.radius + wj.radius + 0.006f < dist)
                }
            }
            // Along the crank (outward): flange boss < coupling < inner standard's bearings < the
            // wheels (hubs twice a wheel's thickness) < the bridge's bearings < flywheel hub < miter.
            val bearingHalf = 0.009f
            val hubs = t.shafts.flatMap { it.wheels }.map { abs(t.layerX(it.layer)) }
            assertTrue(m.COUPLING_X - 0.013f > m.TAKE_OFF_BOSS_X + 0.003f)
            assertTrue(m.COUPLING_X + 0.013f < m.INNER_X - bearingHalf - 0.003f)
            assertTrue(hubs.all { it - m.THICKNESS > m.INNER_X + bearingHalf + 0.003f })
            assertTrue(hubs.all { it + m.THICKNESS < m.OUTER_X - bearingHalf - 0.003f })
            assertTrue(m.FLYWHEEL_X - 0.012f > m.OUTER_X + bearingHalf + 0.003f)
            assertTrue(m.FLYWHEEL_X + 0.012f < m.CRANK_MITER_X - 0.008f)
            // The drum turns between the bridge and its outboard post, clear of the flywheel.
            assertTrue(m.DRUM_FROM > m.OUTER_X + bearingHalf + 0.003f)
            assertTrue(m.DRUM_TO < m.DRUM_POST_X - 0.008f - 0.003f)
            val crankToDrum = hypot(d.crank.y - d.drum.y, d.crank.z - d.drum.z)
            assertTrue(crankToDrum > m.FLYWHEEL_RADIUS + m.DRUM_RADIUS + 0.013f + 0.03f)
            // Only the drum's shaft runs on past the bridge into the flywheel's plane.
            assertTrue(m.OUTER_X + 0.008f < m.FLYWHEEL_X - 0.012f)
            // The spindle's lower bearing bracket passes over the flywheel's rim.
            assertTrue(m.LOWER_BEARING_RISE - 0.006f > m.FLYWHEEL_RADIUS + 0.006f)
            // The comb rides over the drum's pins, held off the bridge's column (which reaches up to
            // it) inboard of the governor's spindle, and off the drum's post outboard.
            assertTrue(hypot(d.combY - 0.006f - d.drum.y, d.combZ - d.drum.z) > m.DRUM_RADIUS + 0.007f + 0.01f)
            assertTrue(m.upperBearingY(d) + 0.012f > d.combY + 0.006f)
            assertTrue(m.COMB_FROM + 0.006f + 0.006f < m.SPINDLE_X - 0.0045f - 0.01f)
            assertTrue(m.COMB_TO < m.DRUM_POST_X - 0.009f - 0.006f)
            // The tie rods run below the wheels and the flywheel, above the wind trunk.
            assertTrue(m.TIE_Y + 0.009f < d.crank.y - m.FLYWHEEL_RADIUS - 0.03f)
            assertTrue(m.TIE_Y - 0.009f > BandCouplingDesign.TRUNK_Y + BandCouplingDesign.TRUNK_RADIUS + 0.1f)
            // The spindle rises past the drum (and its pins), outboard of the intermediate's axle end.
            assertTrue(abs(d.drum.z - d.crank.z) > m.DRUM_RADIUS + 0.007f + 0.0045f + 0.03f)
            assertTrue(m.SPINDLE_X - m.BEVEL_RADIUS - 0.005f > m.OUTER_X + 0.008f + 0.03f)
        }
    }

    /** An axis-aligned box in stage space, hit by a segment (slab test). */
    private class Box(val name: String, val min: V3, val max: V3) {
        fun cuts(
            a: V3,
            b: V3,
        ): Boolean {
            var t0 = 0f
            var t1 = 1f
            val start = floatArrayOf(a.x, a.y, a.z)
            val step = floatArrayOf(b.x - a.x, b.y - a.y, b.z - a.z)
            val lo = floatArrayOf(min.x, min.y, min.z)
            val hi = floatArrayOf(max.x, max.y, max.z)
            for (k in 0..2) {
                if (abs(step[k]) < 1e-9f) {
                    if (start[k] < lo[k] || start[k] > hi[k]) return false
                    continue
                }
                val u = (lo[k] - start[k]) / step[k]
                val v = (hi[k] - start[k]) / step[k]
                t0 = maxOf(t0, minOf(u, v))
                t1 = minOf(t1, maxOf(u, v))
                if (t0 > t1) return false
            }
            return true
        }
    }

    /** What could stand between the guest and a drive: the piano, the posts, the lanterns. */
    private val obstacles: List<Box> =
        buildList {
            val pz = SaloonRoomDesign.PIANO_POSITION.z
            val half = PlayerPianoDesign.CASE_WIDTH / 2f
            add(Box("piano case", V3(-half, 0f, pz - 0.345f), V3(half, PlayerPianoDesign.FRIEZE_TOP, pz + PlayerPianoDesign.FRAME_FRONT_Z)))
            add(Box("piano lid", V3(-half - 0.025f, PlayerPianoDesign.FRIEZE_TOP, pz - 0.36f), V3(half + 0.025f, PlayerPianoDesign.CASE_HEIGHT, pz + 0.066f)))
            add(Box("keyboard", V3(-half, 0.676f, pz - 0.03f), V3(half, 0.77f, pz + 0.196f)))
            for (side in listOf(-1f, 1f)) {
                val x = side * (half - 0.096f)
                add(Box("leg", V3(x - 0.046f, 0f, pz + 0.03f), V3(x + 0.046f, 0.676f, pz + 0.21f)))
            }
            for (post in SaloonRoomDesign.GALLERY_POSTS) add(Box("post", V3(post - 0.085f, 0f, SaloonRoomDesign.GALLERY_FRONT_Z - 0.125f), V3(post + 0.085f, 2.7f, SaloonRoomDesign.GALLERY_FRONT_Z + 0.045f)))
            for (b in BandAutomataDesign.LANTERN_BASES) add(Box("lantern", V3(b.x - 0.056f, b.y - 0.015f, b.z - 0.056f), V3(b.x + 0.056f, b.y + BandAutomataDesign.LANTERN_TOP, b.z + 0.056f)))
        }

    /** The points of a drive the guest must see: rims and centres of the wheels, the flywheel, the drum, the governor. */
    private fun sights(d: MachineDrive): List<Pair<String, V3>> =
        buildList {
            val t = d.train
            for (s in t.shafts) for (w in s.wheels) {
                val x = t.layerX(w.layer)
                add("${s.name} wheel ${w.teeth}" to V3(x, s.y, s.z))
                for (a in listOf(0.0, 90.0, 180.0, 270.0)) {
                    val r = w.radius * 0.85f
                    add("${s.name} wheel ${w.teeth} rim $a" to V3(x, s.y + r * kotlin.math.cos(Math.toRadians(a)).toFloat(), s.z + r * kotlin.math.sin(Math.toRadians(a)).toFloat()))
                }
            }
            val c = d.crank
            add("flywheel" to V3(d.x(m.FLYWHEEL_X), c.y, c.z))
            add("flywheel rim" to V3(d.x(m.FLYWHEEL_X), c.y + 0.09f, c.z))
            add("coupling" to V3(d.x(m.COUPLING_X), c.y + 0.02f, c.z))
            for (x in listOf(m.DRUM_FROM + 0.02f, (m.DRUM_FROM + m.DRUM_TO) / 2f, m.DRUM_TO - 0.02f)) add("drum" to V3(d.x(x), d.drum.y, d.drum.z + m.DRUM_RADIUS))
            val g = BandCouplingDesign
            for (spin in listOf(0f, 1.2f, 2.5f, 4.0f)) {
                val turn = Rot3.aboutY(Math.toDegrees(spin.toDouble()).toFloat())
                add("governor ball" to d.spindleBase + turn.apply(g.ballCentre(30f, 1f)))
            }
            add("governor head" to d.spindleBase + V3(0f, g.HINGE_Y, 0f))
        }

    @Test
    fun `the guest sees every wheel, the flywheel, the drum and the governor beside the piano`() {
        val eyes = listOf(V3(0f, 1.6f, 0f), V3(-0.15f, 1.6f, 0f), V3(0.15f, 1.6f, 0f), V3(0f, 1.6f, -0.2f), V3(0f, 1.2f, 0f))
        for (d in drives) for ((name, p) in sights(d)) for (eye in eyes) {
            for (o in obstacles) assertTrue("the ${o.name} hides ${d.name}'s $name from $eye", !o.cuts(eye, p))
        }
        // The wheels are seen from the side, stacked one behind another: the line of sight runs
        // between 40 and 75 degrees off their axles, neither face-on nor edge-on.
        val eye = V3(0f, 1.6f, 0f)
        for (d in drives) for (s in d.train.shafts) for (w in s.wheels) {
            val v = (eye - V3(d.train.layerX(w.layer), s.y, s.z)).normalized()
            val degrees = Math.toDegrees(acos(abs(v.x).toDouble()))
            assertTrue("${s.name}'s wheels seen at $degrees degrees off the axle", degrees in 40.0..75.0)
        }
    }

    @Test
    fun `each standard stands against the piano's flank, beside the keyboard, on its own bed`() {
        val piano = SaloonRoomDesign.PIANO_POSITION
        for (d in drives) {
            val (x0, x1, z0, z1) = d.bed
            val inner = minOf(abs(x0), abs(x1))
            val outer = maxOf(abs(x0), abs(x1))
            // A centimetre or two off the piano's side, about a third of a metre wide.
            assertTrue(inner - m.PIANO_SIDE_X in 0.01f..0.03f)
            assertTrue(outer - inner in 0.25f..0.4f)
            // Behind it the back wall, in front the keyboard's end.
            assertTrue(z0 > SaloonRoomDesign.BACK + 0.15f)
            assertTrue(z1 > piano.z + PlayerPianoDesign.WHITE_FRONT_Z)
            // The take-off flange sits on the case's front stile, above the key cheek, below the glass.
            val c = d.crank
            assertTrue(c.y - m.FLANGE_RADIUS > 0.77f)
            assertTrue(c.z + m.FLANGE_RADIUS <= piano.z + PlayerPianoDesign.FRAME_FRONT_Z + 0.002f)
            assertTrue(c.z - m.FLANGE_RADIUS >= piano.z - 0.045f - 0.002f)
            // Every turning part clears the bed, and the governor stays under the lid's height and
            // outside its overhang.
            for (s in d.train.shafts) assertTrue(s.y - reach(s) > m.BED_HEIGHT + 0.3f)
            assertTrue(c.y - m.FLYWHEEL_RADIUS > m.BED_HEIGHT + 0.3f)
            val g = BandCouplingDesign
            val top = d.spindleBase.y + g.HINGE_Y + 0.045f
            assertTrue(top < PlayerPianoDesign.FRIEZE_TOP)
            val ballReach = g.ballCentre(g.MAX_DEGREES, 1f).x + g.BALL
            assertTrue(m.SPINDLE_X - ballReach > m.PIANO_SIDE_X + 0.025f + 0.05f)
            // The balls fly above the comb, the drum and the upper bearing.
            val lowestBall = d.spindleBase.y + minOf(g.ballCentre(g.MIN_DEGREES, 1f).y, g.ballCentre(g.MAX_DEGREES, 1f).y) - g.BALL
            assertTrue(lowestBall > m.upperBearingY(d) + 0.012f + 0.01f)
            assertTrue(lowestBall > d.combY + 0.03f)
        }
    }
}
