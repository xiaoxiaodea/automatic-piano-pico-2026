package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.BandAutomataDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshSet
import com.example.automatic_piano_pico.presentation.fullspace.saloon.PlayerPianoDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.PlayerPianoMechanism
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3

/** The same fixed surfaces feed the offline rays and the runtime's second UV set.
 * No resting pose of a moving part is included in the occlusion field.
 */
enum class InstrumentBake(val id: String, val size: Int) {
    PIANO("piano", 3072),
    BAND("band", 3072);

    val origin get() = if (this == PIANO) SaloonRoomDesign.PIANO_POSITION else V3.ZERO
    val layoutAsset get() = "saloon/bake/${id}_layout.bin"
    val textureAsset get() = "saloon/bake/${id}_contact.png"

    fun build() = MeshSet().also {
        when (this) {
            PIANO -> {
                PlayerPianoDesign.buildCase(it)
                PlayerPianoMechanism.buildStatic(it)
            }
            BAND -> BandAutomataDesign.build(it)
        }
    }

    fun sources(group: MeshSet): List<BakeSource> = group.entries()
        .filterKeys { it != SaloonMaterial.GLASS && it != SaloonMaterial.STAINED_AMBER && it != SaloonMaterial.STAINED_GREEN }
        .map { (m, b) -> BakeSource(m, b) }

    fun apply(
        layout: LightmapLayout,
        fixed: MeshSet,
        partition: LightmapAtlas.Partition = LightmapAtlas.Partition.NONE,
        display: Boolean = false,
    ): List<BakedPart>? {
        val src = sources(fixed)
        if (layout.pageCount != 1 || layout.pageSize != size) return null
        if (layout.sources.map { it.material } != src.map { it.material }) return null
        if (layout.sources.any { source -> source.charts.size != source.patchCount }) return null
        return LightmapAtlas.apply(layout, src, partition, display)
    }

    fun layout(sources: List<BakeSource>): LightmapLayout =
        LightmapAtlas.layout(sources, size, 1, { _, _ -> 1f }, { _, _ -> false })
}
