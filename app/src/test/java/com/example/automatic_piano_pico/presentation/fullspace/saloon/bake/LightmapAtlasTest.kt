package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshBuilder
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LightmapAtlasTest {
    private val room = SaloonBake.room()
    private val sources = SaloonBake.sources(room)
    private val layout = SaloonBake.layout(room)

    private class Rect(val page: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    /** Every chart's texel rectangle including its padding, from the placements and the geometry. */
    private fun rects(): List<Rect> =
        layout.sources.flatMap { s ->
            val b = sources.first { it.material == s.material }.builder
            val uv = b.uvArray()
            s.charts.map { c ->
                var maxU = -Float.MAX_VALUE
                var maxV = -Float.MAX_VALUE
                for (v in b.patchRange(c.patch)) {
                    maxU = maxOf(maxU, uv[v * 2] * b.tileU)
                    maxV = maxOf(maxV, uv[v * 2 + 1] * b.tileV)
                }
                val pad = LightmapAtlas.PAD.toFloat()
                Rect(
                    c.page,
                    c.originX - 0.5f - pad,
                    c.originY - 0.5f - pad,
                    c.originX + (maxU - c.minU) * c.density + 0.5f + pad,
                    c.originY + (maxV - c.minV) * c.density + 0.5f + pad,
                )
            }
        }

    @Test
    fun `every chart lies on its page and no two charts overlap`() {
        val all = rects()
        val size = layout.pageSize.toFloat()
        for (r in all) {
            assertTrue("chart off the page", r.x0 >= -1e-3f && r.y0 >= -1e-3f && r.x1 <= size + 1e-3f && r.y1 <= size + 1e-3f)
        }
        for (page in 0 until layout.pageCount) {
            val mine = all.filter { it.page == page }.sortedBy { it.x0 }
            for (i in mine.indices) {
                var j = i + 1
                while (j < mine.size && mine[j].x0 < mine[i].x1 - 1e-3f) {
                    val a = mine[i]
                    val b = mine[j]
                    val overlap = a.y0 < b.y1 - 1e-3f && b.y0 < a.y1 - 1e-3f
                    assertTrue("charts overlap on page $page", !overlap)
                    j += 1
                }
            }
        }
    }

    @Test
    fun `the layout survives a round trip and rebuilds every visible triangle`() {
        val bytes = ByteArrayOutputStream().also { layout.write(it) }.toByteArray()
        val read = LightmapLayout.read(ByteArrayInputStream(bytes))
        assertEquals(layout.pageCount, read.pageCount)
        assertEquals(layout.sources.sumOf { it.charts.size }, read.sources.sumOf { it.charts.size })
        val parts = requireNotNull(LightmapAtlas.apply(read, sources))
        val visible = layout.sources.sumOf { s -> s.charts.size }
        assertTrue(visible > 100)
        for (part in parts) {
            for (k in part.uv1.indices) assertTrue(part.uv1[k] in 0f..1f)
            for (i in part.indices) assertTrue(i in 0 until part.vertexCount)
        }
        // Every material that was baked has at least one part.
        assertEquals(SaloonBake.BAKED.filter { m -> sources.any { it.material == m } }.toSet(), parts.map { it.material }.toSet())
        val total = parts.sumOf { it.triangleCount }
        val texelsPerMetre = layout.sources.flatMap { it.charts }.map { it.density }
        println(
            "lightmap charts=$visible triangles=$total parts=${parts.size} " +
                "density min=${texelsPerMetre.min()} max=${texelsPerMetre.max()} per metre",
        )
    }

    @Test
    fun `changed geometry is refused instead of showing a scrambled bake`() {
        val changed = SaloonBake.room().also { it.of(SaloonMaterial.FLOOR).roundedBox(V3(0f, 0.5f, 0f), V3(0.1f, 0.1f, 0.1f)) }
        assertNull(LightmapAtlas.apply(layout, SaloonBake.sources(changed)))
    }

    @Test
    fun `the back of a wall and the underside of the floor are not baked`() {
        assertTrue(SaloonBake.hidden(V3(0f, 2f, SaloonRoomDesign.BACK), V3(0f, 0f, -1f)))
        assertTrue(SaloonBake.hidden(V3(0f, -0.04f, 1f), V3(0f, -1f, 0f)))
        assertTrue(!SaloonBake.hidden(V3(0f, 0f, 1f), V3(0f, 1f, 0f)))
        assertTrue(!SaloonBake.hidden(V3(0f, 2f, SaloonRoomDesign.BACK + 0.02f), V3(0f, 0f, 1f)))
    }

    @Test
    fun `a chart keeps its metric proportions`() {
        val b = MeshBuilder(0.5f).apply { roundedBox(V3(0f, 1f, 0f), V3(2f, 1f, 0.5f)) }
        val l = LightmapAtlas.layout(listOf(BakeSource(SaloonMaterial.FLOOR, b)), 256, 1, { _, _ -> 1f }, { _, _ -> false })
        val part = LightmapAtlas.apply(l, listOf(BakeSource(SaloonMaterial.FLOOR, b)))!!.single()
        // The +Z face is 2 m × 1 m: its lightmap rectangle is twice as wide as tall.
        val p = part.positions
        val front = (0 until part.vertexCount).filter { abs(p[it * 3 + 2] - 0.25f) < 1e-5f && abs(part.normals[it * 3 + 2] - 1f) < 1e-5f }
        val us = front.map { part.uv1[it * 2] }
        val vs = front.map { part.uv1[it * 2 + 1] }
        assertEquals(2.0, ((us.max() - us.min()) / (vs.max() - vs.min())).toDouble(), 1e-3)
    }

    @Test
    fun `the shipped layout matches the room, or the room needs a rebake`() {
        val shipped = File("src/main/assets/${SaloonBake.LAYOUT_ASSET}")
        // While rebaking (the export runs as a test) the shipped layout is about to be replaced.
        if (!shipped.isFile || System.getenv("SALOON_BAKE_DIR") != null) return
        val read = shipped.inputStream().use { LightmapLayout.read(it) }
        assertNotNull("the room changed since the lightmaps were baked: run tools/saloon_assets/bake_lightmaps.sh", LightmapAtlas.apply(read, sources))
    }
}
