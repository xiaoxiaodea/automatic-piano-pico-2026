package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonAutomataDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonDecorDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FixtureBakeTest {
    private val assets = File("src/main/assets")
    private val parts = FixtureBake.roomParts(SaloonBake.room())
    private val groups = FixtureBake.groups(parts)

    @Test
    fun opaqueDressingAndEachCanvasHaveIndependentCharts() {
        val fixed = groups.single { it.pivot == null }.receivers
        assertEquals(parts.entries().keys.filter(FixtureBake::receives).toSet(),
            fixed.filter { it.finish == null && it.picture == null }.map { it.source.material }.toSet())
        assertFalse(fixed.any { it.source.material == SaloonMaterial.GLASS })
        assertEquals(SaloonDecorDesign.PICTURES, fixed.mapNotNull { it.picture })
        assertTrue(fixed.filter { it.picture != null }.all { it.source.builder.indexCount == 6 })
        assertEquals(SaloonDecorDesign.finishes().keys, fixed.mapNotNull { it.finish }.toSet())
        val brass = fixed.single { it.source.material == SaloonMaterial.BRASS && it.finish == null }.source.builder
        val p = brass.positionsArray()
        val rail = (0 until brass.vertexCount).filter {
            abs(p[it * 3] - (SaloonRoomDesign.BAR_FRONT_X + 0.213f)) < 0.03f && abs(p[it * 3 + 1] - 0.18f) < 0.03f
        }
        assertTrue(rail.isNotEmpty())
        assertTrue(rail.maxOf { p[it * 3 + 2] } - rail.minOf { p[it * 3 + 2] } > 3f)
    }

    @Test
    fun fansHaveSeparateLightButRetainTheirPivotsAndAllThreeParts() {
        val layout = FixtureBake.layout(groups)
        val result = requireNotNull(FixtureBake.display(layout, groups))
        assertEquals(groups.map { it.name }.toSet(), result.keys)
        val fans = SaloonRoomDesign.FAN_X.indices.map { result.getValue(FixtureBake.fan(it)).single() }
        val d = SaloonAutomataDesign
        val expected = listOf(d.fanRotor(), d.fanBlades(), d.fanArms()).sumOf { it.displayMesh().indexCount }
        for (fan in fans) {
            assertEquals(expected, fan.indices.size)
            assertTrue(fan.positions.all { it.isFinite() && abs(it) < 0.7f })
            assertTrue(fan.uv1.all { it in 0f..1f })
        }
        assertArrayEquals(fans.first().positions, fans.last().positions, 1e-5f)
        assertFalse(fans.first().uv1.contentEquals(fans.last().uv1))
        val pendulum = result.getValue(FixtureBake.PENDULUM).single()
        assertEquals(d.pendulum().displayMesh().indexCount, pendulum.indices.size)
        assertNull(FixtureBake.display(LightmapLayout(layout.pageSize, 1, layout.sources.dropLast(1)), groups))
        assertNull(FixtureBake.display(LightmapLayout(layout.pageSize, 1, layout.sources.reversed()), groups))
    }

    @Test
    fun furnitureIsBoundByPlacementAndKeepsValidLocalGeometry() {
        if (System.getenv("SALOON_BAKE_DIR") != null) return
        val props = SaloonRoomDesign.PROPS
        val file = File(assets, FurnitureBake.LAYOUT_ASSET)
        val meshes = file.inputStream().use { FurnitureBake.read(it, props) }
        assertEquals(props.filterNot { it.asset in setOf("vintage_oil_lamp", "brass_candleholders") }.toSet(), meshes.keys)
        assertTrue(meshes.keys.any { it.role == SaloonRoomDesign.ROCKING_CHAIR })
        for ((_, m) in meshes) {
            assertTrue(m.xyz.all { it.isFinite() && abs(it) < 2f })
            assertTrue(m.uv.all { it in 0f..1f })
            assertTrue(m.indices.all { it in 0 until m.xyz.size / 3 })
        }
        val changed = props.map { if (it in meshes) it.copy(position = it.position + V3(0.1f, 0f, 0f)) else it }
        assertTrue(runCatching { file.inputStream().use { FurnitureBake.read(it, changed) } }.isFailure)
    }

    @Test
    fun packagedChartsMatchCurrentSourcesAndPages() {
        if (System.getenv("SALOON_BAKE_DIR") != null) return
        val expected = ByteArrayOutputStream().also { FixtureBake.layout(groups).write(it) }.toByteArray()
        assertArrayEquals(expected, File(assets, FixtureBake.LAYOUT_ASSET).readBytes())
        for (path in listOf(FixtureBake.TEXTURE_ASSET, FurnitureBake.TEXTURE_ASSET)) {
            DataInputStream(File(assets, path).inputStream().buffered()).use { png ->
                assertEquals(0x89504e470d0a1a0aUL.toLong(), png.readLong())
                assertEquals(13, png.readInt())
                assertEquals(0x49484452, png.readInt())
                assertEquals(FixtureBake.SIZE, png.readInt())
                assertEquals(FixtureBake.SIZE, png.readInt())
            }
        }
    }
}
