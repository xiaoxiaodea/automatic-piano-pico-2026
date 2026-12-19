package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.InstrumentBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.LightmapAtlas
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.LightmapLayout
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonBake
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaloonDisplayMeshTest {
    @Test
    fun compactFacesRetainDimensionsAndRotateWithTheirParent() {
        val source = MeshBuilder().apply {
            roundedBox(V3.ZERO, V3(0.1f, 0.006f, 0.05f), 0.001f)
        }
        val copy = MeshBuilder().apply {
            appendTransformed(source, Rot3.aboutZ(90f), V3.ZERO, V3(0f, 0f, 0.3f))
            append(source)
        }
        val before = copy.indexCount
        val mesh = copy.displayMesh()
        assertEquals(before, copy.indexCount)
        assertEquals(12, mesh.patchCount)
        assertEquals(24, mesh.indexCount / 3)
        val p = mesh.positionsArray()
        val n = mesh.normalsArray()
        for (v in 0 until mesh.vertexCount) {
            val first = v < 24
            assertEquals(if (first) 0.003f else 0.05f, abs(p[3 * v]), 1e-6f)
            assertEquals(if (first) 0.05f else 0.003f, abs(p[3 * v + 1]), 1e-6f)
            assertEquals(0.025f, abs(p[3 * v + 2] - if (first) 0.3f else 0f), 1e-6f)
            val offset = if (first) 0.3f else 0f
            assertTrue(p[3 * v] * n[3 * v] + p[3 * v + 1] * n[3 * v + 1] + (p[3 * v + 2] - offset) * n[3 * v + 2] > 0f)
        }
    }

    @Test
    fun spindleBodyAndCapsShareTheSameRingsAndRetainTheUvSeam() {
        val mesh = MeshBuilder().apply {
            lathe(V3.ZERO, listOf(0.01f to 0f, 0.01f to 0.1f), segments = 24)
        }.displayMesh()
        assertEquals(3, mesh.patchCount)
        val ring = mesh.patchRange(0)
        val p = mesh.positionsArray()
        val uv = mesh.uvArray()
        assertEquals(26, ring.count())
        for (end in 0..1) {
            val cap = mesh.patchRange(end + 1)
            assertEquals(14, cap.count())
            for (i in 0..12) for (j in 0..2) {
                assertEquals(p[(i * 2 + end) * 3 + j], p[(cap.first + i + 1) * 3 + j], 0f)
            }
        }
        assertTrue(uv[48] > uv[0])
    }

    @Test
    fun displayBatchesUseEveryShippedChartOnItsOriginalPage() {
        val room = SaloonBake.sources(SaloonBake.room())
        val zones = listOf(
            Triple(SaloonBake.LAYOUT_ASSET, room, LightmapAtlas.Partition.ROOM),
            Triple(InstrumentBake.PIANO.layoutAsset, InstrumentBake.PIANO.sources(InstrumentBake.PIANO.build()), LightmapAtlas.Partition.NONE),
            Triple(InstrumentBake.BAND.layoutAsset, InstrumentBake.BAND.sources(InstrumentBake.BAND.build()), LightmapAtlas.Partition.BAND),
        )
        for ((file, sources, zone) in zones) {
            val atlas = File("src/main/assets", file).inputStream().use(LightmapLayout::read)
            val full = requireNotNull(LightmapAtlas.apply(atlas, sources, zone))
            val display = requireNotNull(LightmapAtlas.apply(atlas, sources, zone, display = true))
            val vertices = sources.associate { it.material to it.builder.displayMesh() }
            val expected = IntArray(atlas.pageCount)
            for (entry in atlas.sources) {
                val mesh = vertices.getValue(entry.material)
                assertEquals(entry.patchCount, mesh.patchCount)
                for (chart in entry.charts) expected[chart.page] += mesh.patchRange(chart.patch).count()
            }
            for (page in expected.indices) {
                assertEquals(expected[page], display.filter { it.page == page }.sumOf { it.vertexCount })
            }
            assertTrue(display.size < full.size)
            assertTrue(display.sumOf { it.triangleCount } < full.sumOf { it.triangleCount })
            for (part in display) {
                assertTrue(part.indices.all { it in 0 until part.vertexCount })
                assertTrue(part.positions.all { it.isFinite() })
                assertTrue(part.uv1.all { it in 0f..1f })
                assertEquals(0, part.indices.size % 3)
                assertEquals(part.vertexCount * 2, part.uv1.size)
            }
            println("$file triangles ${full.sumOf { it.triangleCount }} -> ${display.sumOf { it.triangleCount }}, draws ${full.size} -> ${display.size}")
        }
    }

    @Test
    fun lampReflectionsAreClippedToTheirOwnPane() {
        val highlights = SaloonRelief.glazing()
        assertEquals(3, highlights.patchCount)
        assertTrue(highlights.uvArray().all { it in -0.00001f..1.00001f })
        val p = highlights.positionsArray()
        val d = PlayerPianoDesign
        for (v in 0 until highlights.vertexCount) {
            val upper = v < 8
            val half = if (upper) d.UPPER_GLASS_HALF_WIDTH else d.LOWER_GLASS_HALF_WIDTH
            val bottom = if (upper) d.UPPER_GLASS_BOTTOM else d.LOWER_GLASS_BOTTOM
            val top = if (upper) d.UPPER_GLASS_TOP else d.LOWER_GLASS_TOP
            assertTrue(abs(p[3 * v]) <= half)
            assertTrue(p[3 * v + 1] in bottom..top)
            assertTrue(p[3 * v + 2] > if (upper) d.GLASS_Z else d.LOWER_GLASS_Z)
        }
    }
}
