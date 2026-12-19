package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.DecorFinish
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshBuilder
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshSet
import com.example.automatic_piano_pico.presentation.fullspace.saloon.Picture
import com.example.automatic_piano_pico.presentation.fullspace.saloon.Rot3
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonAutomataDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonDecorDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonLooks
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3

/** The opaque dressing shares one lightmap. Each moving assembly has its own world-space
 * charts so the two fans can receive different amounts of spill from the gallery and windows.
 * Their pivots are restored after mapping. They never cast a parked shadow on the architecture.
 */
internal object FixtureBake {
    const val SIZE = 3072
    const val LAYOUT_ASSET = "${SaloonBake.ASSET_DIR}/fixtures_layout.bin"
    const val TEXTURE_ASSET = "${SaloonBake.ASSET_DIR}/fixtures.png"
    const val FIXED = "fixtures"
    const val PENDULUM = "clock_pendulum"
    const val SHAFT = "line_shaft"
    const val PULLEY = "shaft_motor_pulley"
    fun fan(index: Int) = "fan_$index"

    class Receiver(val source: BakeSource, val picture: Picture? = null, val finish: DecorFinish? = null)
    class Group(val name: String, val receivers: List<Receiver>, val pivot: V3? = null)

    fun receives(material: SaloonMaterial) = SaloonLooks.of(material) != null

    fun roomParts(shell: MeshSet): MeshSet = MeshSet().also { parts ->
        for ((m, b) in shell.entries()) if (m !in SaloonBake.BAKED) parts.of(m).append(b)
        SaloonAutomataDesign.buildStatic(parts)
        parts.of(SaloonMaterial.BRASS).append(SaloonAutomataDesign.lampFonts())
        SaloonDecorDesign.build(parts)
    }

    fun groups(parts: MeshSet): List<Group> = buildList {
        val fixed = buildList {
            for ((m, b) in parts.entries()) if (receives(m)) add(Receiver(BakeSource(m, b)))
            for ((f, b) in SaloonDecorDesign.finishes()) add(Receiver(BakeSource(f.bakeAs, b), finish = f))
            for (p in SaloonDecorDesign.PICTURES) {
                // Keep the painting UV intact. Give print and small lettering extra texels.
                val canvas = MeshBuilder(p.width * 2f, p.height * 2f).apply { append(SaloonDecorDesign.canvas(p)) }
                add(Receiver(BakeSource(SaloonMaterial.PARCHMENT, canvas), picture = p))
            }
        }
        add(Group(FIXED, fixed))
        val d = SaloonAutomataDesign
        val room = SaloonRoomDesign
        fun moving(name: String, pivot: V3, vararg meshes: Pair<SaloonMaterial, MeshBuilder>) {
            add(Group(name, meshes.map { (material, mesh) ->
                val world = MeshBuilder(mesh.tileU, mesh.tileV)
                world.appendTransformed(mesh, Rot3.IDENTITY, V3.ZERO, pivot)
                Receiver(BakeSource(material, world))
            }, pivot))
        }
        moving(PENDULUM, d.PENDULUM_PIVOT, SaloonMaterial.BRASS to d.pendulum())
        moving(SHAFT, V3(0f, room.SHAFT_Y, room.SHAFT_Z), SaloonMaterial.IRON to d.lineShaft())
        moving(PULLEY, V3(d.DRIVE_X, d.MOTOR_AXIS.y, d.MOTOR_AXIS.z), SaloonMaterial.IRON to d.motorPulley())
        room.FAN_X.forEachIndexed { i, x ->
            moving(fan(i), V3(x, room.FAN_HUB_Y, room.SHAFT_Z),
                SaloonMaterial.BRASS to d.fanRotor(), SaloonMaterial.WALNUT to d.fanBlades(),
                SaloonMaterial.BRASS to d.fanArms())
        }
    }

    fun layout(groups: List<Group>) = LightmapAtlas.layout(
        groups.flatMap { g -> g.receivers.map { it.source } }, SIZE, 1,
        { c, _ -> if (c.y > 3.5f) 0.82f else 1f }, { _, _ -> false },
    )

    fun display(layout: LightmapLayout, groups: List<Group>): Map<String, List<BakedPart>>? {
        if (layout.pageSize != SIZE || layout.pageCount != 1 || layout.sources.size != groups.sumOf { it.receivers.size }) return null
        if (layout.sources.any { it.charts.size != it.patchCount }) return null
        var cursor = 0
        return groups.associate { group ->
            val end = cursor + group.receivers.size
            val section = LightmapLayout(SIZE, 1, layout.sources.subList(cursor, end))
            cursor = end
            if (section.sources.indices.any { section.sources[it].material != group.receivers[it].source.material }) return null
            val pivot = group.pivot
            val partition = if (pivot == null) LightmapAtlas.Partition.ROOM else LightmapAtlas.Partition.RIG
            val parts = LightmapAtlas.apply(section, group.receivers.map { it.source }, partition, display = true) ?: return null
            if (pivot != null) {
                val p = parts.singleOrNull()?.positions ?: return null
                for (i in p.indices step 3) {
                    p[i] -= pivot.x
                    p[i + 1] -= pivot.y
                    p[i + 2] -= pivot.z
                }
            }
            group.name to parts
        }
    }
}
