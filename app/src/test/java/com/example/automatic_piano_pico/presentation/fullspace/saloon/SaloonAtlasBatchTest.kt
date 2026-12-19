package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.BakedPart
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.InstrumentBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.LightmapAtlas
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.LightmapLayout
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonBake
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SaloonAtlasBatchTest {
    private data class Corner(val position: V3, val u: Float, val v: Float)
    private data class Face(val page: Int, val a: Corner, val b: Corner, val c: Corner)

    // Include winding, duplicate faces and the exact page/UV at each corner.
    private fun faces(parts: List<BakedPart>): Map<Face, Int> = buildMap {
        for (part in parts) {
            val p = part.positions
            val uv = part.uv1
            fun corner(i: Int): Corner {
                val v = part.indices[i]
                return Corner(V3(p[3 * v], p[3 * v + 1], p[3 * v + 2]), uv[2 * v], uv[2 * v + 1])
            }
            for (i in part.indices.indices step 3) {
                val face = Face(part.page, corner(i), corner(i + 1), corner(i + 2))
                put(face, (get(face) ?: 0) + 1)
            }
        }
    }

    @Test
    fun roomSectorsKeepEveryTriangleAndSeparateTheFarSideOfTheHall() {
        val layout = File("src/main/assets", SaloonBake.LAYOUT_ASSET).inputStream().use(LightmapLayout::read)
        val sources = SaloonBake.sources(SaloonBake.room())
        val whole = requireNotNull(LightmapAtlas.apply(layout, sources, display = true))
        val sectors = requireNotNull(LightmapAtlas.apply(layout, sources, LightmapAtlas.Partition.ROOM, display = true))
        assertTrue(faces(whole) == faces(sectors))
        val behind = sectors.filter { part ->
            (0 until part.vertexCount).all { part.positions[3 * it + 2] > 0.1f }
        }.sumOf { it.triangleCount }
        assertTrue(behind > 0)
        assertTrue(sectors.size <= 5 * layout.pageCount)
        println("Room sectors ${sectors.size}, behind listener $behind / ${whole.sumOf { it.triangleCount }} triangles")
    }

    @Test
    fun staticBandHardwareUsesTheLitAtlasAndReflectiveMaterialsKeepBothUvSets() {
        for (bake in InstrumentBake.entries) {
            val layout = File("src/main/assets", bake.layoutAsset).inputStream().use(LightmapLayout::read)
            val partition = if (bake == InstrumentBake.BAND) LightmapAtlas.Partition.BAND else LightmapAtlas.Partition.NONE
            val batches = requireNotNull(bake.apply(layout, bake.build(), partition, display = true))
            val diffuse = batches.filter { instrumentDiffuseGain(it.material, bake) != null }
            assertTrue(diffuse.isNotEmpty() && diffuse.size < batches.size)
            for (material in listOf(SaloonMaterial.VENEER_TURNED, SaloonMaterial.BRASS, SaloonMaterial.CAST_GOLD, SaloonMaterial.PETROL_ENAMEL)) {
                assertNull(instrumentDiffuseGain(material, bake))
            }
            assertEquals(1.50f, instrumentDiffuseGain(SaloonMaterial.VENEER, bake))
            assertEquals(if (bake == InstrumentBake.BAND) 1.14f else 0.56f, instrumentDiffuseGain(SaloonMaterial.STEEL, bake))
            assertEquals(if (bake == InstrumentBake.BAND) 1.14f else 0.58f, instrumentDiffuseGain(SaloonMaterial.IRON, bake))
            assertEquals(if (bake == InstrumentBake.PIANO) 1.40f else 1.14f, instrumentDiffuseGain(SaloonMaterial.MAPLE, bake))
            println("$bake single-UV vertices ${diffuse.sumOf { it.vertexCount }} / ${batches.sumOf { it.vertexCount }}")
        }
    }
}
