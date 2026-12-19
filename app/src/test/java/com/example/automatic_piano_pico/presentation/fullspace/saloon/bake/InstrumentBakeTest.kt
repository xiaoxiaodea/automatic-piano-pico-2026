package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.BandClockwork
import com.example.automatic_piano_pico.presentation.fullspace.saloon.DrumMachineDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.XylophoneAutomatonDesign
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstrumentBakeTest {
    private val assets = File("src/main/assets")

    @Test
    fun allFixedSurfacesKeepTheirTriangleCountAndSeparateUvSet() {
        for (group in InstrumentBake.entries) {
            val fixed = group.build()
            val src = group.sources(fixed)
            val layout = group.layout(src)
            val parts = requireNotNull(group.apply(layout, fixed))
            assertTrue(parts.isNotEmpty())
            assertTrue(parts.none { it.material == SaloonMaterial.GLASS })
            assertEquals(src.associate { it.material to it.builder.indexCount }, parts.associate { it.material to it.indices.size })
            for (p in parts) {
                assertEquals(0, p.page)
                assertEquals(p.vertexCount * 2, p.uv1.size)
                assertEquals(p.uv0.size, p.uv1.size)
                assertTrue(p.uv1.all { it.isFinite() && it in 0f..1f })
                assertTrue(p.indices.all { it in 0 until p.vertexCount })
            }
            assertNull(group.apply(LightmapLayout(layout.pageSize, 1, layout.sources.dropLast(1)), fixed))
            assertNull(group.apply(LightmapLayout(layout.pageSize / 2, 1, layout.sources), fixed))
        }
    }

    @Test
    fun probesMatchBakedPositionsAndKeepTheirLatLongAspect() {
        if (System.getenv("SALOON_CONTACTS") == "1" && System.getenv("SALOON_BAKE_DIR") != null) return
        val manifest = File(assets, "saloon/bake/instrument_bake.json").readText().filterNot { it.isWhitespace() }
        assertTrue(manifest.contains(""""lighting":"diffuse-direct-indirect""""))
        for (probe in SaloonProbe.entries.filter { it.drive == null }) {
            val (x, y, z) = probe.position
            assertTrue("Rebake ${probe.id}", manifest.contains(
                """{"name":"${probe.id}","position":[$x,$y,$z],"width":${probe.width}}"""
            ))
            assertPng(probe.asset, probe.width, probe.width / 2)
        }
    }

    @Test
    fun playingSurfaceProbesAreAboveTheInstrumentsClearOfTheCabinetLights() {
        with(DrumMachineDesign) {
            val p = SaloonProbe.PERCUSSION
            assertTrue(p.position.y in SNARE.y..CYMBAL.y)
            for (point in listOf(CYMBAL, TRIANGLE_HOOK, SNARE, BASS_DRUM)) {
                val target = PLACEMENT.place(point)
                assertTrue((p.position - target).length() < (SaloonProbe.DRUMS.position - target).length())
            }
        }
        with(XylophoneAutomatonDesign) {
            val p = SaloonProbe.MALLETS
            for (rail in listOf(FRONT_RAIL, BACK_RAIL)) {
                val target = PLACEMENT.place(rail)
                assertTrue(p.position.y > target.y)
                assertTrue((p.position - target).length() < 0.45f)
            }
        }
    }

    @Test
    fun flywheelProbesRemainJustOutsideTheFrontOfEachMachine() {
        for ((bank, probe) in listOf(BandClockwork.DRUMS to SaloonProbe.DRUMS, BandClockwork.XYLOPHONE to SaloonProbe.XYLO)) {
            val position = bank.placement.place(bank.centre.pivot)
            val offset = probe.position - position
            assertEquals(0f, offset.y, 1e-5f)
            assertTrue(offset.z > bank.front - bank.centre.pivot.z)
            assertTrue(offset.length() < bank.centre.outside)
        }
    }

    @Test
    fun packagedLightmapsMatchCurrentChartsAndResolution() {
        if (System.getenv("SALOON_CONTACTS") == "1" && System.getenv("SALOON_BAKE_DIR") != null) return
        for (group in InstrumentBake.entries) {
            val layout = group.layout(group.sources(group.build()))
            val bytes = ByteArrayOutputStream().also { layout.write(it) }.toByteArray()
            assertArrayEquals(
                "Rebuild the instrument maps with tools/saloon_assets/bake_lightmaps.sh --instruments",
                bytes, File(assets, group.layoutAsset).readBytes(),
            )
            assertPng(group.textureAsset, group.size, group.size)
        }
    }

    private fun assertPng(path: String, width: Int, height: Int) {
        DataInputStream(File(assets, path).inputStream().buffered()).use { png ->
            assertEquals(0x89504e470d0a1a0aUL.toLong(), png.readLong())
            assertEquals(13, png.readInt())
            assertEquals(0x49484452, png.readInt())
            assertEquals(width, png.readInt())
            assertEquals(height, png.readInt())
            assertEquals(8, png.readUnsignedByte())
            assertEquals(2, png.readUnsignedByte())
        }
    }
}
