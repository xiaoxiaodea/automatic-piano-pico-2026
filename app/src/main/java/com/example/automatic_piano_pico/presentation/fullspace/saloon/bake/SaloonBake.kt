package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.MeshSet
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonMaterial
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3

/**
 * The architecture is lit offline in Cycles, including soft shadows and indirect light.
 * [FixtureBake] shares the same scene for fittings, pictures and the overhead drive.
 * [FurnitureBake] maps placed furniture and [InstrumentBake] handles the two instrument
 * atlases. Glass, flames and the local probes for playing parts stay independent.
 */
object SaloonBake {
    const val PAGE_SIZE = 4096
    const val PAGES = 2
    const val ASSET_DIR = "saloon/bake"
    const val LAYOUT_ASSET = "$ASSET_DIR/layout.bin"

    fun pageAsset(page: Int) = "$ASSET_DIR/lightmap_$page.png"

    /** Matte room surfaces whose diffuse light is baked. */
    val BAKED: Set<SaloonMaterial> =
        setOf(
            SaloonMaterial.FLOOR,
            SaloonMaterial.WALLPAPER,
            SaloonMaterial.WAINSCOT,
            SaloonMaterial.WALNUT,
            SaloonMaterial.EBONY_TRIM,
            SaloonMaterial.MAHOGANY,
            SaloonMaterial.CEILING,
            SaloonMaterial.TIN_CEILING,
            SaloonMaterial.DARK_WOOD,
            SaloonMaterial.FELT_GREEN,
        )

    /** The room's architecture, one builder per material, before dressing and glazing. */
    fun room(): MeshSet = MeshSet().also { SaloonRoomDesign.build(it) }

    fun sources(room: MeshSet): List<BakeSource> =
        room.entries().filterKeys { it in BAKED }.map { (m, b) -> BakeSource(m, b) }

    fun layout(room: MeshSet): LightmapLayout = LightmapAtlas.layout(sources(room), PAGE_SIZE, PAGES, ::importance, ::hidden)

    /** The guest's eyes, standing at the origin. */
    private val EYE = V3(0f, 1.6f, 0f)

    /**
     * Texel density scale of a patch: surfaces near the guest's eyes get up to 1.25×, the far
     * ceiling down to 0.35×, so the texels go where they are seen at the most pixels per metre.
     */
    fun importance(
        center: V3,
        normal: V3,
    ): Float = (2.6f / (center - EYE).length().coerceAtLeast(0.1f)).coerceIn(0.35f, 1.25f)

    /** Faces outside the room shell or facing out of it, such as the back of a wall slab. */
    fun hidden(
        center: V3,
        normal: V3,
    ): Boolean {
        val r = SaloonRoomDesign
        val e = 0.002f
        // Window and door linings run REVEAL out through the front and right walls.
        val out = r.REVEAL + 0.05f
        if (center.x < r.LEFT - e || center.x > r.RIGHT + out) return true
        if (center.z < r.BACK - e || center.z > r.FRONT + out) return true
        if (center.y < -e || center.y > r.CEILING + e) return true
        if (center.x <= r.LEFT + e && normal.x < -0.5f) return true
        if (center.x >= r.RIGHT - e && center.x <= r.RIGHT + e && normal.x > 0.5f) return true
        if (center.z <= r.BACK + e && normal.z < -0.5f) return true
        if (center.z >= r.FRONT - e && center.z <= r.FRONT + e && normal.z > 0.5f) return true
        // The linings' outer ends face the street, never the guest.
        if (center.x > r.RIGHT + e && normal.x > 0.5f) return true
        if (center.z > r.FRONT + e && normal.z > 0.5f) return true
        if (center.y <= e && normal.y < -0.5f) return true
        if (center.y >= r.CEILING - e && normal.y > 0.5f) return true
        return false
    }
}
