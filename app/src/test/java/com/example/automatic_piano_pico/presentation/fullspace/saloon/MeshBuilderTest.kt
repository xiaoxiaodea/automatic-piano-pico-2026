package com.example.automatic_piano_pico.presentation.fullspace.saloon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshBuilderTest {
    @Test
    fun `rounded box stays within its size and has outward normals`() {
        val b = MeshBuilder()
        b.roundedBox(V3(1f, 2f, 3f), V3(0.4f, 0.2f, 0.1f), radius = 0.02f, steps = 3)
        val p = b.positionsArray()
        val n = b.normalsArray()
        for (i in 0 until b.vertexCount) {
            val x = p[i * 3] - 1f
            val y = p[i * 3 + 1] - 2f
            val z = p[i * 3 + 2] - 3f
            assertTrue(kotlin.math.abs(x) <= 0.2001f && kotlin.math.abs(y) <= 0.1001f && kotlin.math.abs(z) <= 0.0501f)
            // Normal points away from the centre.
            assertTrue(x * n[i * 3] + y * n[i * 3 + 1] + z * n[i * 3 + 2] > 0f)
        }
    }

    @Test
    fun `triangles are wound counter-clockwise around their outward normals`() {
        val b = MeshBuilder()
        b.roundedBox(V3.ZERO, V3(1f, 1f, 1f), radius = 0.1f)
        b.lathe(V3(3f, 0f, 0f), listOf(0.2f to 0f, 0.3f to 0.5f, 0.1f to 1f), segments = 16)
        val p = b.positionsArray()
        val n = b.normalsArray()
        val idx = b.indexArray()
        var checked = 0
        for (t in 0 until idx.size / 3) {
            val (a, c, d) = Triple(idx[t * 3], idx[t * 3 + 1], idx[t * 3 + 2])
            val e1 = V3(p[c * 3] - p[a * 3], p[c * 3 + 1] - p[a * 3 + 1], p[c * 3 + 2] - p[a * 3 + 2])
            val e2 = V3(p[d * 3] - p[a * 3], p[d * 3 + 1] - p[a * 3 + 1], p[d * 3 + 2] - p[a * 3 + 2])
            val cross = V3(e1.y * e2.z - e1.z * e2.y, e1.z * e2.x - e1.x * e2.z, e1.x * e2.y - e1.y * e2.x)
            if (cross.length() < 1e-9f) continue
            val normal = V3(n[a * 3] + n[c * 3] + n[d * 3], n[a * 3 + 1] + n[c * 3 + 1] + n[d * 3 + 1], n[a * 3 + 2] + n[c * 3 + 2] + n[d * 3 + 2])
            assertTrue("triangle $t faces inward", cross.x * normal.x + cross.y * normal.y + cross.z * normal.z > 0f)
            checked += 1
        }
        assertTrue(checked > 100)
    }

    @Test
    fun `uv coordinates are measured in tile-sized metres`() {
        val b = MeshBuilder(uvTileMeters = 0.5f)
        b.roundedBox(V3.ZERO, V3(2f, 0.1f, 0.1f), grain = GrainAxis.X)
        val uv = b.uvArray()
        val us = (0 until b.vertexCount).map { uv[it * 2] }
        assertEquals(4f, us.max() - us.min(), 1e-4f)
    }

    @Test
    fun `axis stops include both faces and the rounded edge samples`() {
        val stops = MeshBuilder.axisStops(half = 0.5f, radius = 0.1f, segments = 2)
        assertEquals(-0.5f, stops.first(), 1e-6f)
        assertEquals(0.5f, stops.last(), 1e-6f)
        assertEquals(6, stops.size)
    }
}
