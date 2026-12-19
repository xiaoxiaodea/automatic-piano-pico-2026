package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandCouplingTest {
    private val g = BandCouplingDesign
    private val m = MachineDrives

    /** Shortest distance between segments ab and cd. */
    private fun segmentDistance(
        a: V3,
        b: V3,
        c: V3,
        d: V3,
    ): Float {
        var best = Float.MAX_VALUE
        for (i in 0..40) {
            val p = a + (b - a) * (i / 40f)
            val cd = d - c
            val l = cd.x * cd.x + cd.y * cd.y + cd.z * cd.z
            val t = if (l < 1e-12f) 0f else (((p - c).x * cd.x + (p - c).y * cd.y + (p - c).z * cd.z) / l).coerceIn(0f, 1f)
            best = minOf(best, (p - (c + cd * t)).length())
        }
        return best
    }

    private fun pathDistance(
        a: List<V3>,
        b: List<V3>,
    ): Float = a.zipWithNext().minOf { (p, q) -> b.zipWithNext().minOf { (r, s) -> segmentDistance(p, q, r, s) } }

    @Test
    fun `the governor's links keep their length and lift the sleeve as the balls fly out`() {
        var lastSleeve = -1f
        var degrees = g.MIN_DEGREES
        while (degrees <= g.MAX_DEGREES + 1e-3f) {
            for (sign in listOf(1f, -1f)) {
                val foot = g.linkFoot(degrees, sign)
                val pin = g.armPoint(degrees, sign, g.LINK_ON_ARM)
                assertEquals(g.LINK, (pin - foot).length(), 1e-5f)
                // The link mesh (built along +Y) turned by linkDegrees reaches the arm's pin.
                val tip = foot + Rot3.aboutZ(g.linkDegrees(degrees, sign)).apply(V3(0f, g.LINK, 0f))
                assertEquals(0f, (tip - pin).length(), 1e-4f)
                // The arm mesh (hanging along −Y) turned by sign·degrees carries its ball to ballCentre.
                val ball = g.hinge(sign) + Rot3.aboutZ(sign * degrees).apply(V3(0f, -g.ARM, 0f))
                assertEquals(0f, (ball - g.ballCentre(degrees, sign)).length(), 1e-4f)
                // The ball clears the spindle, the sleeve, its link and the yoke's cheeks.
                val c = g.ballCentre(degrees, sign)
                assertTrue("ball on the spindle at $degrees", abs(c.x) - g.BALL > 0.0045f + 0.005f)
                assertTrue("ball on the sleeve at $degrees", abs(c.x) - g.BALL > 0.011f + 0.005f || c.y + g.BALL < g.sleeveY(degrees) - g.SLEEVE_HALF)
                assertTrue("ball on its link at $degrees", segmentDistance(foot, pin, c, c) > g.BALL + 0.002f + 0.002f)
                assertTrue(c.y + g.BALL < g.HINGE_Y - 0.01f - 0.005f)
            }
            val sleeve = g.sleeveY(degrees)
            assertTrue("the sleeve does not rise with the balls", sleeve > lastSleeve)
            lastSleeve = sleeve
            // The sleeve slides between the upper bearing's collar and the hinge yoke.
            val collarTop = m.UPPER_BEARING_RISE - m.BEVEL_RADIUS + 0.013f + 0.006f
            assertTrue(sleeve - g.SLEEVE_HALF > collarTop + 0.005f)
            assertTrue(sleeve + g.SLEEVE_HALF < g.HINGE_Y - 0.01f - 0.01f)
            degrees += 2f
        }
        // A visible stroke between rest and full speed.
        assertTrue(g.sleeveY(g.MAX_DEGREES) - g.sleeveY(g.MIN_DEGREES) > 0.015f)
        assertEquals(g.MIN_DEGREES, g.governorDegrees(0f), 1e-5f)
        assertEquals(g.MAX_DEGREES, g.governorDegrees(5f), 1e-5f)
        assertTrue(g.governorDegrees(0.5f) in g.MIN_DEGREES + 5f..g.MAX_DEGREES - 5f)
    }

    @Test
    fun `the governor feels the music's pace, ignores seeks and runs down when the music stops`() {
        val rate = GovernorRate()
        val frame = 1_000_000_000L / 72
        var now = 5_000_000_000L
        var bar = 3.0
        repeat(72 * 4) {
            rate.update(now, bar)
            now += frame
            bar += 0.5 / 72
        }
        assertEquals(0.5f, rate.barsPerSecond, 0.02f)
        // A seek forward twenty bars does not spin the governor up.
        bar += 20.0
        rate.update(now, bar)
        assertEquals(0.5f, rate.barsPerSecond, 0.02f)
        // Paused: the position stands still and the balls drop back.
        repeat(72 * 3) {
            now += frame
            rate.update(now, bar)
        }
        assertTrue(rate.barsPerSecond < 0.01f)
        assertEquals(g.MIN_DEGREES, g.governorDegrees(rate.barsPerSecond), 0.1f)
    }

    @Test
    fun `a wind trunk runs from each side of the piano under its standard into the machine's valve chest`() {
        val trunks = g.WIND_TRUNKS
        assertEquals(2, trunks.size)
        g.MACHINES.forEachIndexed { i, mc ->
            val path = trunks[i]
            val d = mc.drive
            // From a flange on the piano's side (its lower case, over the plinth)...
            assertEquals(m.PIANO_SIDE_X, abs(path.first().x), 1e-6f)
            val piano = SaloonRoomDesign.PIANO_POSITION
            assertTrue(path.first().z in piano.z - 0.34f..piano.z)
            // ...to the machine's inlet, entering it straight along the chest face's normal.
            assertEquals(0f, (path.last() - mc.placement.place(mc.windInlet)).length(), 1e-5f)
            val last = (path.last() - path[path.size - 2]).normalized()
            assertEquals(-1f, last.x * mc.out.x + last.z * mc.out.z, 1e-3f)
            // Level along the floor, over the standard's bed and under the machines' lowest rails.
            for (p in path) {
                assertEquals(g.TRUNK_Y, p.y, 1e-6f)
                assertTrue(p.y - g.TRUNK_RADIUS > m.BED_HEIGHT + 0.02f)
            }
            assertTrue(g.TRUNK_Y + g.TRUNK_RADIUS < 0.12f - 0.0125f - 0.01f)
            // Behind the standard's pillars, feet and legs, and the lantern's column.
            val c = d.crank
            assertTrue(abs(g.TRUNK_Z - c.z) > 0.012f + g.TRUNK_RADIUS + 0.03f)
            assertTrue(g.TRUNK_Z + g.TRUNK_RADIUS < c.z - 0.03f - 0.01f)
            assertTrue(g.TRUNK_Z < m.LANTERN_Z - 0.3f)
            // The stop valve sits on the trunk past the bed's outer edge.
            assertTrue(abs(g.VALVE_X) - 0.028f > m.BED_OUTER_X)
            assertTrue(abs(g.VALVE_X) + 0.028f < g.TRUNK_ELBOW_X - g.TRUNK_RADIUS)
        }
        // The trunks keep clear of the machines' legs.
        for ((i, path) in trunks.withIndex()) {
            for (leg in legs(i)) assertTrue("trunk $i runs into a leg at $leg", pathDistance(path, listOf(leg, leg + V3(0f, 0.3f, 0f))) > g.TRUNK_RADIUS + 0.04f)
        }
    }

    /** The feet of a machine's legs, in the room: the kit's deck legs or the xylophone's turned legs. */
    private fun legs(machine: Int): List<V3> =
        if (machine == 0) {
            val k = DrumMachineDesign
            listOf(k.DECK_X0 + 0.03f, k.DECK_X1 - 0.03f).flatMap { x -> listOf(k.DECK_Z0 + 0.03f, k.DECK_Z1 - 0.03f).map { z -> k.PLACEMENT.place(V3(x, 0f, z)) } }
        } else {
            val x = XylophoneAutomatonDesign
            listOf(-x.HALF_WIDTH, x.HALF_WIDTH).flatMap { lx -> listOf(-0.40f, 0.30f).map { z -> x.PLACEMENT.place(V3(lx, 0f, z)) } }
        }

    @Test
    fun `tracker tubes run from each comb down the drum's post and along the floor into the valve chest`() {
        val bundles = g.TRACKER_TUBES
        assertEquals(2, bundles.size)
        g.MACHINES.forEachIndexed { i, mc ->
            val d = mc.drive
            val bundle = bundles[i]
            assertEquals(DrumMachineDesign.TRACKERS, bundle.size)
            bundle.forEachIndexed { k, tube ->
                // Off the top of the comb bar, into its own entry on the chest.
                val start = tube.first()
                assertEquals(d.combY + 0.006f, start.y, 1e-6f)
                assertTrue(abs(start.x) in m.COMB_FROM..m.COMB_TO)
                assertEquals(0f, (tube.last() - mc.placement.place(mc.trackerEntries[k])).length(), 1e-5f)
                // Outboard of the drum, its post's bearing and the comb's posts, and off the bed.
                val drop = tube[3]
                assertTrue(abs(drop.x) - g.TUBE_RADIUS > m.DRUM_POST_X + 0.012f + 0.005f)
                assertTrue(abs(drop.x) - g.TUBE_RADIUS > m.BED_OUTER_X)
                assertTrue(abs(drop.x) - g.TUBE_RADIUS > m.DRUM_TO + 0.003f)
                // Over the drum's end: higher than its flange and pins.
                assertTrue(tube[1].y - g.TUBE_RADIUS > d.drum.y + m.DRUM_RADIUS + 0.03f)
                // Clear of the governor's balls, whatever their angle.
                for (deg in listOf(g.MIN_DEGREES, g.MAX_DEGREES)) for (a in 0 until 12) {
                    val ball = d.spindleBase + Rot3.aboutY(30f * a).apply(g.ballCentre(deg, 1f))
                    assertTrue(pathDistance(tube, listOf(ball, ball)) > g.BALL + g.TUBE_RADIUS + 0.01f)
                }
            }
            // The tubes never touch each other, nor the wind trunk.
            for (a in bundle.indices) for (b in a + 1 until bundle.size) {
                assertTrue("tubes $a and $b of bundle $i touch", pathDistance(bundle[a], bundle[b]) > 2f * g.TUBE_RADIUS + 0.001f)
            }
            for (tube in bundle) assertTrue("a tracker tube touches trunk $i", pathDistance(tube, g.WIND_TRUNKS[i]) > g.TUBE_RADIUS + g.TRUNK_RADIUS + 0.008f)
            for (tube in bundle) for (leg in legs(i)) assertTrue(pathDistance(tube, listOf(leg, leg + V3(0f, 0.3f, 0f))) > g.TUBE_RADIUS + 0.045f)
            // Nor the lanterns or the governor's spindle.
            for (tube in bundle) {
                for (b in BandAutomataDesign.LANTERN_BASES) assertTrue(pathDistance(tube, listOf(b, b + V3(0f, BandAutomataDesign.LANTERN_TOP, 0f))) > 0.06f + g.TUBE_RADIUS)
                val s = d.spindleBase
                assertTrue(pathDistance(tube, listOf(s, s + V3(0f, g.HINGE_Y, 0f))) > 0.0045f + g.TUBE_RADIUS + 0.02f)
            }
        }
    }

    @Test
    fun `the coupling's static parts sit within the standards and the floor between the piano and its machines`() {
        for ((i, path) in g.WIND_TRUNKS.withIndex()) {
            val d = g.MACHINES[i].drive
            // Runs outward from the piano: nothing of the trunk crosses in front of the keyboard.
            for (p in path) assertTrue(abs(p.x) >= m.PIANO_SIDE_X - 1e-4f)
            assertTrue(path.all { it.x * d.side > 0f })
            for (tube in g.TRACKER_TUBES[i]) for (p in tube) assertTrue(p.x * d.side > m.PIANO_SIDE_X)
        }
        // Bed and lantern columns: within each bed.
        for (d in m.ALL) {
            val (x0, x1, z0, z1) = d.bed
            val b = d.lanternBase
            assertTrue(b.x - 0.04f > x0 && b.x + 0.04f < x1 && b.z - 0.04f > z0 && b.z + 0.04f < z1)
            assertTrue(hypot((b.x - d.x(m.INNER_X)).toDouble(), 0.0) < 0.05)
        }
    }
}
