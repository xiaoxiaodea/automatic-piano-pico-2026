package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderPartitionTest {
    @Test
    fun roomAndBandRetainEveryOrientedTriangleWithBothUvSets() {
        val band = InstrumentBake.BAND
        val room = SaloonBake.room()
        val groups = listOf(
            Triple(SaloonBake.LAYOUT_ASSET, SaloonBake.sources(room), LightmapAtlas.Partition.ROOM),
            Triple(band.layoutAsset, band.sources(band.build()), LightmapAtlas.Partition.BAND),
        )
        for ((path, sources, partition) in groups) {
            val layout = File("src/main/assets", path).inputStream().use(LightmapLayout::read)
            val original = requireNotNull(LightmapAtlas.apply(layout, sources))
            val split = requireNotNull(LightmapAtlas.apply(layout, sources, partition))
            assertTrue(split.size > original.size)
            assertEquals(original.sumOf { it.vertexCount }, split.sumOf { it.vertexCount })
            val zones = split.groupBy { it.page to it.material }
            assertEquals(original.size, zones.size)
            for (p in original) {
                val parts = zones.getValue(p.page to p.material)
                assertArrayEquals(p.material.name, signatures(listOf(p)), signatures(parts))
                if (parts.size > 1) {
                    val axis = if (partition == LightmapAtlas.Partition.ROOM) 2 else 0
                    assertTrue(parts.any { part ->
                        (0 until part.vertexCount).all { part.positions[3 * it + axis] > 0f }
                    })
                }
            }
        }
    }

    // The order of batches changes. Hash float bits in draw order, then compare the
    // entire multiset so a duplicated triangle cannot hide a missing one.
    private fun signatures(parts: List<BakedPart>): LongArray {
        val result = LongArray(parts.sumOf { it.triangleCount })
        var at = 0
        for (p in parts) {
            for (i in p.indices.indices step 3) {
                var h = -3750763034362895579L
                for (k in i..i + 2) {
                    val v = p.indices[k]
                    fun mix(array: FloatArray, n: Int) {
                        for (j in 0 until n) h = (h xor array[v * n + j].toRawBits().toLong()) * 1099511628211L
                    }
                    mix(p.positions, 3)
                    mix(p.normals, 3)
                    mix(p.tangents, 3)
                    mix(p.uv0, 2)
                    mix(p.uv1, 2)
                }
                result[at++] = h
            }
        }
        result.sort()
        return result
    }
}
