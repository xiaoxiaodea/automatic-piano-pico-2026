package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.BandCouplingDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MachineDrives
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial

/** Each shaft and governor joint keeps its own UVs and pivot. The exporter poses those
 * local meshes in the room several times to integrate light over the travel of a tooth.
 */
internal object DriveBake {
    const val SIZE = 1024
    const val LAYOUT_ASSET = "saloon/bake/drives_layout.bin"
    const val TEXTURE_ASSET = "saloon/bake/drives_contact.png"

    fun sources(): Map<String, BakeSource> = buildMap {
        val g = BandCouplingDesign
        for (d in MachineDrives.ALL) {
            for (s in d.train.shafts) {
                put("${s.name}_shaft", BakeSource(MachineDrives.material(d, s), MachineDrives.shaftMesh(d, s)))
            }
            val spindle = "${d.name}_governor"
            put(spindle, BakeSource(SaloonMaterial.BRASS, g.spindleMesh()))
            for (i in 0..1) {
                put("${spindle}_arm_$i", BakeSource(SaloonMaterial.BRASS, g.armMesh()))
                put("${spindle}_link_$i", BakeSource(SaloonMaterial.STEEL, g.linkMesh()))
            }
            put("${spindle}_sleeve", BakeSource(SaloonMaterial.BRASS, g.sleeveMesh()))
        }
    }

    fun layout(sources: Map<String, BakeSource>) = LightmapAtlas.layout(
        sources.values.toList(), SIZE, 1, { _, _ -> 1f }, { _, _ -> false },
    )

    /** Applying each source separately preserves independent axes even for identical metals. */
    fun apply(layout: LightmapLayout, sources: Map<String, BakeSource>, display: Boolean = false): Map<String, BakedPart>? {
        if (layout.pageCount != 1 || layout.pageSize != SIZE || layout.sources.size != sources.size) return null
        val result = linkedMapOf<String, BakedPart>()
        for ((index, entry) in sources.entries.withIndex()) {
            val section = layout.sources[index]
            if (section.material != entry.value.material || section.charts.size != section.patchCount) return null
            val page = LightmapLayout(SIZE, 1, listOf(section))
            result[entry.key] = LightmapAtlas.apply(page, listOf(entry.value), display = display)?.singleOrNull() ?: return null
        }
        return result
    }
}
