package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.MachineDrives
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveBakeTest {
    private val sources = DriveBake.sources()
    private val layout = DriveBake.layout(sources)

    @Test
    fun bothDrivesHaveIndependentChartsAndKeepTheirLocalPivots() {
        val result = requireNotNull(DriveBake.apply(layout, sources, display = true))
        assertEquals(18, result.size)
        for ((name, part) in result) {
            val local = sources.getValue(name).builder.displayMesh()
            assertEquals(name, local.indexCount, part.indices.size)
            assertArrayEquals(name, local.positionsArray(), part.positions, 1e-6f)
            assertTrue(part.uv1.all { it.isFinite() && it in 0f..1f })
            assertTrue(part.indices.all { it in 0 until part.vertexCount })
        }
        val arms = result.filterKeys { it.contains("_arm_") }.values.toList()
        assertEquals(4, arms.size)
        for (i in arms.indices) for (j in 0 until i) {
            assertArrayEquals(arms[i].positions, arms[j].positions, 1e-6f)
            assertFalse(arms[i].uv1.contentEquals(arms[j].uv1))
        }
        assertNull(DriveBake.apply(LightmapLayout(DriveBake.SIZE, 1, layout.sources.drop(1)), sources))
        assertNull(DriveBake.apply(LightmapLayout(DriveBake.SIZE, 1, layout.sources.reversed()), sources))
    }

    @Test
    fun standProbesAreBesideTheHighWheelsOnTheirOwnSideOfThePiano() {
        for (drive in MachineDrives.ALL) {
            val probe = SaloonProbe.entries.single { it.drive === drive }
            val wheel = drive.drum.wheels.first()
            val centre = V3(drive.x(MachineDrives.FIRST_LAYER_X + wheel.layer * MachineDrives.LAYER_SPACING),
                drive.drum.y, drive.drum.z)
            val offset = probe.position - centre
            assertTrue(offset.z > wheel.radius)
            assertTrue(offset.length() < 0.16f)
            assertTrue(probe.position.x * drive.side > MachineDrives.PIANO_SIDE_X)
        }
    }

    @Test
    fun packagedMapsUseCurrentPositionsAndUnwrap() {
        if (System.getenv("SALOON_CONTACTS") == "1" && System.getenv("SALOON_BAKE_DIR") != null) return
        val assets = File("src/main/assets")
        assertArrayEquals(ByteArrayOutputStream().also { layout.write(it) }.toByteArray(),
            File(assets, DriveBake.LAYOUT_ASSET).readBytes())
        val manifest = File(assets, "saloon/bake/drives_bake.json").readText().filterNot { it.isWhitespace() }
        assertTrue(manifest.contains(""""parts":${sources.size},"""))
        assertTrue(manifest.contains(""""phases":5,"""))
        fun assertImage(path: String, width: Int, height: Int) {
            DataInputStream(File(assets, path).inputStream().buffered()).use {
                assertEquals(0x89504e470d0a1a0aUL.toLong(), it.readLong())
                assertEquals(13, it.readInt())
                assertEquals(0x49484452, it.readInt())
                assertEquals(width, it.readInt())
                assertEquals(height, it.readInt())
            }
        }
        assertImage(DriveBake.TEXTURE_ASSET, DriveBake.SIZE, DriveBake.SIZE)
        for (probe in SaloonProbe.entries.filter { it.drive != null }) {
            val (x, y, z) = probe.position
            assertTrue(manifest.contains("""{"name":"${probe.id}","position":[$x,$y,$z],"width":${probe.width}}"""))
            assertImage(probe.asset, probe.width, probe.width / 2)
        }
    }
}
