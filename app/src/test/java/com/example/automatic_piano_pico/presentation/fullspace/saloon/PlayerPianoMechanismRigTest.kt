package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPianoMechanismRigTest {
    @Test
    fun `pose cache suppresses only equal values and always returns to rest`() {
        val shown = ShownPosition()
        assertTrue(shown.changed(0f))
        repeat(120) { assertFalse(shown.changed(0f)) }
        assertTrue(shown.changed(1f))
        assertTrue(shown.changed(Float.fromBits(1f.toBits() + 1)))
        assertTrue(shown.changed(0f))
        assertFalse(shown.changed(0f))
    }

    @Test
    fun `spool angles follow the winding integral at constant playback speed`() {
        val drive = SpoolDrive()
        val speed = PlayerPianoMotion.NOMINAL_PAPER_SPEED
        val winding = PaperWinding(120f * speed)
        for (frame in 0..1440) {
            val seconds = frame / 12.0
            val travel = (seconds * speed).toFloat()
            drive.update(winding, travel, seconds)
            assertEquals(winding.topRadius(travel), drive.topRadius, 0f)
            assertEquals(winding.bottomRadius(travel), drive.bottomRadius, 0f)
            assertEquals(winding.topRadians(travel).toDouble(), drive.topRadians, 0.0005)
            assertEquals(winding.bottomRadians(travel).toDouble(), drive.bottomRadians, 0.0005)
        }
    }

    @Test
    fun `coasting never moves the paper and seeks or a shorter piece never rewind the drive`() {
        val drive = SpoolDrive()
        val roll = PaperWinding(2f)
        drive.update(roll, 1f, 0.0)
        assertTrue(drive.paperChanged && drive.turned)
        var seconds = 0.0
        var lastStep = Double.POSITIVE_INFINITY
        for (tick in 20 downTo 1) {
            val old = drive.bottomRadians
            seconds += 0.01 * tick
            drive.update(roll, 1f, seconds)
            val step = drive.bottomRadians - old
            assertTrue(step > 0.0 && step < lastStep)
            lastStep = step
            assertTrue(drive.turned && !drive.paperChanged)
            assertEquals(roll.bottomRadius(1f), drive.bottomRadius, 0f)
        }
        val top = drive.topRadians
        val bottom = drive.bottomRadians
        repeat(120) {
            drive.update(roll, 1f, seconds)
            assertFalse(drive.turned || drive.paperChanged)
        }
        val next = PaperWinding(0.02f)
        drive.update(next, 0f, seconds)
        assertTrue(drive.paperChanged && !drive.turned)
        assertEquals(top, drive.topRadians, 0.0)
        assertEquals(bottom, drive.bottomRadians, 0.0)
        drive.update(next, 0f, seconds + 0.01)
        val expected = 0.01 * PlayerPianoMotion.NOMINAL_PAPER_SPEED / next.bottomRadius(0f)
        assertEquals(bottom + expected, drive.bottomRadians, 1e-12)
        drive.update(next, next.length, seconds + 20.0)
        assertTrue(drive.bottomRadians > bottom + 1.0)
        assertEquals(next.bottomRadius(next.length), drive.bottomRadius, 0f)
    }

    @Test
    fun `cached chain path preserves the old float coordinates and directions for every link`() {
        val m = PlayerPianoMechanism
        val loop = m.CHAIN
        for (turn in -24..24) {
            for (i in 0 until m.CHAIN_LINKS) {
                val distance = turn * loop.length / 7f + i * m.CHAIN_PITCH
                val expected = uncached(distance)
                loop.sample(distance) { u, v, du, dv ->
                    assertEquals(expected.first, P2(u, v))
                    assertEquals(expected.second, P2(du, dv))
                }
            }
        }
    }

    @Test
    fun `every shell of a back face culled instance is closed and outward wound`() {
        val m = PlayerPianoMechanism
        val groups = mapOf(
            "hammer_felt" to m.hammerFelt(),
            "damper_wood" to m.damperWood(),
            "damper_felt" to m.damperFelt(),
            "pneumatic_lid" to m.pneumaticLid(),
            "drive_chain" to m.chainLink(),
        )
        for ((name, mesh) in groups) {
            // Weld the seams of the UV charts and the lathe caps before testing topology.
            val vertices = ArrayList<V3>()
            val p = mesh.positionsArray()
            val ids = IntArray(mesh.vertexCount) { i ->
                val point = V3(p[3 * i], p[3 * i + 1], p[3 * i + 2])
                val same = vertices.indexOfFirst { (it - point).length() < 1e-7f }
                if (same >= 0) same else vertices.size.also { vertices.add(point) }
            }
            val triangles = mesh.indexArray().map { ids[it] }.chunked(3)
            val parent = IntArray(vertices.size) { it }
            fun shell(id: Int): Int {
                var root = id
                while (parent[root] != root) root = parent[root]
                return root
            }
            val edges = HashSet<Pair<Int, Int>>()
            for (face in triangles) {
                for (i in 0..2) {
                    val a = face[i]
                    val b = face[(i + 1) % 3]
                    assertTrue("$name repeated edge $a to $b", edges.add(a to b))
                    parent[shell(a)] = shell(b)
                }
            }
            for ((a, b) in edges) assertTrue("$name open edge $a to $b", (b to a) in edges)
            // Each component must enclose positive signed volume, including the chain pin.
            for (faces in triangles.groupBy { shell(it.first()) }.values) {
                val volume6 = faces.sumOf { (i, j, k) ->
                    val a = vertices[i]
                    val b = vertices[j]
                    val c = vertices[k]
                    a.x.toDouble() * (b.y * c.z - b.z * c.y) +
                        a.y.toDouble() * (b.z * c.x - b.x * c.z) +
                        a.z.toDouble() * (b.x * c.y - b.y * c.x)
                }
                assertTrue("$name inward shell", volume6 > 0.0)
            }
        }
    }

    // Reference tangent and arc formula before moving the fixed endpoints out of the hot path.
    private fun uncached(distance: Float): Pair<P2, P2> {
        val m = PlayerPianoMechanism
        val c1 = PlayerPianoDesign.BOTTOM_SPOOL_CENTER.let { P2(it.y, it.z) }
        val c2 = m.CRANKSHAFT_CENTER.let { P2(it.y, it.z) }
        val r1 = m.TAKE_UP_SPROCKET_RADIUS
        val r2 = m.MOTOR_SPROCKET_RADIUS
        val du = c2.u - c1.u
        val dv = c2.v - c1.v
        val d = sqrt(du * du + dv * dv)
        val ux = du / d
        val uy = dv / d
        val beta = acos(((r1 - r2) / d).coerceIn(-1f, 1f))
        val straight = sqrt(d * d - (r1 - r2) * (r1 - r2))
        val arc = r2 * 2f * beta
        fun normal(a: Float) = P2(cos(a) * ux - sin(a) * uy, cos(a) * uy + sin(a) * ux)
        fun point(c: P2, r: Float, n: P2) = P2(c.u + r * n.u, c.v + r * n.v)
        fun line(a: P2, b: P2, t: Float): Pair<P2, P2> {
            val u = b.u - a.u
            val v = b.v - a.v
            val length = sqrt(u * u + v * v).coerceAtLeast(1e-9f)
            return P2(a.u + u * t, a.v + v * t) to P2(u / length, v / length)
        }
        fun around(c: P2, r: Float, a: Float): Pair<P2, P2> {
            val n = normal(a)
            return point(c, r, n) to P2(n.v, -n.u)
        }
        var x = distance % m.CHAIN.length
        if (x < 0f) x += m.CHAIN.length
        return when {
            x < straight -> line(point(c1, r1, normal(beta)), point(c2, r2, normal(beta)), x / straight)
            x < straight + arc -> around(c2, r2, beta - (x - straight) / r2)
            x < 2f * straight + arc -> line(point(c2, r2, normal(-beta)), point(c1, r1, normal(-beta)), (x - straight - arc) / straight)
            else -> around(c1, r1, -beta - (x - 2f * straight - arc) / r1)
        }
    }
}
