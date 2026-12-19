package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightVolumesTest {
    private val d = LightVolumesDesign
    private val room = SaloonRoomDesign

    @Test
    fun `the lamp's cone hangs from the hall lamp toward the keyboard and fades out at both ends`() {
        val rings = d.LAMP_RINGS
        assertEquals(0f, rings.first().brightness, 0f)
        assertEquals(0f, rings.last().brightness, 0f)
        assertTrue(rings.maxOf { it.brightness } <= d.LAMP_LEVEL + 1e-6f)
        val end = rings.last().center
        val keys = room.PIANO_POSITION + V3(0f, 0.75f, 0.12f)
        assertTrue("cone ends at $end", (end - keys).length() < 0.7f)
        rings.zipWithNext { a, b -> assertTrue(b.a.length() > a.a.length()) }
    }

    @Test
    fun `the single sided lamp has consistent inward winding and outward shading normals`() {
        // A flipped triangle would leave a hole once the back faces are culled.
        val mesh = d.lampCone()
        val positions = mesh.positionsArray()
        val normals = mesh.normalsArray()
        val indices = mesh.indexArray()
        fun FloatArray.point(i: Int) = V3(this[i * 3], this[i * 3 + 1], this[i * 3 + 2])
        for (i in indices.indices step 3) {
            val a = positions.point(indices[i])
            val u = positions.point(indices[i + 1]) - a
            val v = positions.point(indices[i + 2]) - a
            val face = V3(u.y * v.z - u.z * v.y, u.z * v.x - u.x * v.z, u.x * v.y - u.y * v.x)
            for (j in i..i + 2) {
                val n = normals.point(indices[j])
                assertTrue("lamp triangle ${i / 3}", face.x * n.x + face.y * n.y + face.z * n.z < 0f)
            }
        }
    }

    @Test
    fun `the moon shafts run from their openings down to the floor inside the room`() {
        assertEquals(2, d.MOON_SHAFTS.size)
        for (shaft in d.MOON_SHAFTS) {
            assertEquals(0f, shaft.first().brightness, 0f)
            assertEquals(0f, shaft.last().brightness, 0f)
            assertTrue(room.FRONT - shaft.first().center.z > 0.1f)
            assertTrue(shaft.last().center.y in 0f..0.4f)
            for (r in shaft) assertTrue(r.center.x > room.LEFT + 0.5f && r.center.x < room.RIGHT - 0.3f && r.center.z > room.BACK + 0.5f)
        }
    }

    @Test
    fun `volume meshes carry unit outward normals and their brightness in U`() {
        for (mesh in listOf(d.lampCone(), d.moonShafts())) {
            val n = mesh.normalsArray()
            val uv = mesh.uvArray()
            assertTrue(mesh.vertexCount > 100 && mesh.indexCount % 3 == 0)
            for (i in 0 until mesh.vertexCount) {
                val len = sqrt(n[i * 3] * n[i * 3] + n[i * 3 + 1] * n[i * 3 + 1] + n[i * 3 + 2] * n[i * 3 + 2])
                assertTrue(abs(len - 1f) < 1e-3f)
                assertTrue(uv[i * 2] in 0f..0.5f)
            }
        }
    }
}
