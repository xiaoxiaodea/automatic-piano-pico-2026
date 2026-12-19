package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A photo-scanned CC0 prop (Poly Haven) placed in the saloon, from `assets/saloon/props`. */
data class PropSpec(
    val asset: String,
    val position: V3,
    val yawDegrees: Float = 0f,
    val scale: Float = 1f,
    /** Named so a room machine can animate the placed prop (e.g. the rocking chair). */
    val role: String? = null,
) {
    val uri: String
        get() = "asset://saloon/props/${asset.lowercase()}.glb"
}

/** Colour of a light: kerosene flame, neutral fill, moonlight, or the warm lamp inside a cabinet. */
enum class LampTone(
    /** Linear colour, the same for the live lights and the bake. */
    val rgb: Rgb,
) {
    /** A kerosene flame burns at about 2000 K: deep amber, not the white of an electric bulb. */
    FLAME(Rgb(1f, 0.68f, 0.4f)),
    NEUTRAL(Rgb(0.92f, 0.90f, 0.86f)),
    /** Window light for Cycles. The extra blue offsets the red reduction at the same linear luminance. */
    MOON(Rgb(0.26f, 0.45f, 1.12f)),
    /** Moonlight as it falls on brass, drum heads and varnish: cold, but not so deep it goes black. */
    MOON_FILL(Rgb(0.4f, 0.56f, 1f)),
    CABINET(Rgb(1f, 0.86f, 0.66f)),
}

/** A light source in the room. [breathes] lights swell gently with the music's energy. */
data class LampSpec(
    val position: V3,
    val lightIntensity: Float,
    val lightRadius: Float,
    val tone: LampTone = LampTone.FLAME,
    val breathes: Boolean = true,
    /** A shaded lamp that throws a cone instead of shining all round. */
    val spot: SpotSpec? = null,
)

/**
 * A cone of light: the lamp turned [pitchDegrees] about X from pointing at −Z (−90 is straight
 * down), with the cone's inner and outer half-angles. Spots can cast shadows; point lights cannot.
 */
data class SpotSpec(
    val pitchDegrees: Float,
    val innerDegrees: Float,
    val outerDegrees: Float,
    val castsShadow: Boolean = true,
)

/**
 * A two-storey frontier saloon at night, in stage space: origin on the floor below the listener,
 * +Z towards the listener.
 *
 * Laid out like the period saloons (and the Mariposa of *Westworld*, whose player piano was the
 * series' first prop): plank floor, raised-panel wainscot under deep red patterned paper, a
 * pressed-tin ceiling 5.2 m up, and a gallery of upstairs rooms along the back wall on turned
 * posts. The piano stands under the gallery straight ahead, and with the band's machines either
 * side of it (the drum kit left, the xylophone right, each driven from the piano by a drive
 * standard against its flank) it makes one orchestrion between two posts 6 m apart. The bar with its mirrored back bar runs along the left wall; the staircase climbs the
 * right wall to the gallery; a card table stands to the right. The floor between the listener and
 * the piano is kept clear.
 *
 * The mechanical character comes from real machines of the period, built in [SaloonAutomata]:
 * a regulator clock, belt-driven ceiling fans on a line shaft and a clockwork orrery.
 */
object SaloonRoomDesign {
    const val LEFT = -4.6f
    const val RIGHT = 4.6f
    const val BACK = -2.02f
    const val FRONT = 4.2f
    const val CEILING = 5.2f
    const val WAINSCOT_TOP = 1.05f

    /** Gallery: floor top, slab thickness and the Z of its front edge. */
    const val GALLERY_Y = 2.9f
    const val GALLERY_THICKNESS = 0.22f
    const val GALLERY_FRONT_Z = -0.84f
    private const val RAIL_HEIGHT = 0.95f

    /**
     * Posts under the gallery edge. The inner pair stands wide of the orchestrion (the piano, its
     * drive standards and the two band machines beside them), behind the bass drum and the
     * xylophone's treble end as the guest sees them; over the long span between them the gallery's
     * front beam hangs from the roof on iron rods ([GALLERY_HANGERS]).
     */
    val GALLERY_POSTS = listOf(-3.4f, -3.0f, 3.0f, STAIR_X0)

    /** Where iron hanger rods carry the gallery's front beam from the roof over the orchestrion. */
    val GALLERY_HANGERS = listOf(-1.0f, 1.0f)

    /** The hanger rods stand just in front of the beam's face, clear of the balustrade and the dentils. */
    const val HANGER_Z = GALLERY_FRONT_Z + 0.04f
    const val HANGER_RADIUS = 0.012f

    /** Staircase up the right wall, from the hall floor to the gallery. */
    const val STAIR_X0 = 3.6f
    const val STAIR_X1 = 4.55f
    const val STAIR_BOTTOM_Z = 3.9f
    const val STAIR_STEPS = 17
    private const val STAIR_RUN = 0.27f

    /** Piano root: keyboard front edge at about Z = -1.47 m, a comfortable watching distance. */
    val PIANO_POSITION = V3(0f, 0f, -1.63f)

    /** Bar counter along the left wall. */
    const val BAR_FRONT_X = -3.0f
    const val BAR_TOP = 1.11f
    const val BAR_Z0 = -0.5f
    const val BAR_Z1 = 3.2f
    private const val BACK_BAR_X = -4.3f

    /**
     * A shelf board of the back bar: its centre, its size, and how much height stands free above
     * its top (to the next shelf, or to the frieze for the top shelf).
     */
    data class Shelf(
        val center: V3,
        val size: V3,
        val headroom: Float,
    ) {
        val top: Float
            get() = center.y + size.y / 2f
        val x0: Float
            get() = center.x - size.x / 2f
        val x1: Float
            get() = center.x + size.x / 2f
        val z0: Float
            get() = center.z - size.z / 2f
        val z1: Float
            get() = center.z + size.z / 2f
    }

    private const val BACK_BAR_Z0 = BAR_Z0 + 0.2f
    private const val BACK_BAR_Z1 = BAR_Z1 - 0.2f
    private const val BACK_BAR_BAYS = 3
    private val SHELF_Y = listOf(1.42f, 1.82f)
    private const val SHELF_THICKNESS = 0.025f

    /** Underside of the back bar's frieze, the top shelf's ceiling. */
    private const val BACK_BAR_FRIEZE_BOTTOM = 2.62f - 0.12f

    /** The back bar's shelves, bay by bay and bottom to top (what [buildBar] builds). */
    val BACK_BAR_SHELVES: List<Shelf> =
        buildList {
            val bay = (BACK_BAR_Z1 - BACK_BAR_Z0) / BACK_BAR_BAYS
            for (i in 0 until BACK_BAR_BAYS) {
                val c = BACK_BAR_Z0 + bay * (i + 0.5f)
                SHELF_Y.forEachIndexed { k, y ->
                    val above = SHELF_Y.getOrNull(k + 1)?.let { it - SHELF_THICKNESS / 2f } ?: BACK_BAR_FRIEZE_BOTTOM
                    add(Shelf(V3(BACK_BAR_X - 0.08f, y, c), V3(0.22f, SHELF_THICKNESS, bay - 0.14f), above - (y + SHELF_THICKNESS / 2f)))
                }
            }
        }

    /** Round card table to the right of the hall. */
    val CARD_TABLE = V3(2.15f, 0f, 0.55f)
    const val CARD_TABLE_TOP = 0.76f
    const val CARD_TABLE_RADIUS = 0.55f

    /**
     * Brass oil-lamp wall sconces (base plate on the wall): either side of the piano bay, one over
     * the drum machine, two between the upstairs doors, one over the xylophone. Many small warm pools, as in the concept art,
     * instead of a few big lamps.
     */
    val SCONCES =
        listOf(V3(-1.02f, 1.8f, BACK), V3(1.02f, 1.8f, BACK), V3(-2.5f, 1.68f, BACK), V3(-2.07f, 4.05f, BACK), V3(2.05f, 4.05f, BACK), V3(2.6f, 1.68f, BACK))

    /** Flame of a sconce relative to its wall plate. */
    val SCONCE_FLAME = V3(0f, 0.17f, 0.16f)

    /** The hall chandelier hangs over the open floor; its five burners sit at this height and radius. */
    val CHANDELIER = V3(0f, 3.9f, 0.25f)
    const val CHANDELIER_RADIUS = 0.42f
    const val CHANDELIER_BURNERS = 5

    /** The live lights of the night plan ([SaloonLightPlan]); the room itself is lit by its bake. */
    val LAMPS: List<LampSpec>
        get() = SaloonLightPlan.LIVE

    /** Centre of the orrery's plinth on the piano lid, in stage space. */
    val ORRERY = V3(-0.47f, PlayerPianoDesign.CASE_HEIGHT, PIANO_POSITION.z - 0.15f)

    /**
     * Regulator clock on the back wall right of the piano, hanging above the low xylophone; the
     * drum machine's tall stands are on the left.
     */
    val CLOCK = V3(1.75f, 1.85f, BACK + 0.075f)

    /** Line shaft for the ceiling fans, running across the hall in front of the gallery. */
    const val SHAFT_Y = 4.85f
    const val SHAFT_Z = -0.15f
    const val SHAFT_X0 = -4.3f
    const val SHAFT_X1 = 3.3f
    val FAN_X = listOf(-1.55f, 1.55f)
    const val FAN_HUB_Y = 4.2f

    /** Glasses on the bar and the card table that rattle on heavy bass notes. */
    val GLASSES: List<V3> =
        listOf(
            V3(BAR_FRONT_X - 0.18f, BAR_TOP, 0.25f), V3(BAR_FRONT_X - 0.22f, BAR_TOP, 0.42f), V3(BAR_FRONT_X - 0.16f, BAR_TOP, 0.6f),
            CARD_TABLE + V3(-0.25f, CARD_TABLE_TOP, -0.1f), CARD_TABLE + V3(0.18f, CARD_TABLE_TOP, -0.28f), CARD_TABLE + V3(0.05f, CARD_TABLE_TOP, 0.3f),
        )

    val PROPS: List<PropSpec> =
        buildList {
            // A three-piece brass candelabra on the piano lid, right of the orrery.
            add(PropSpec("brass_candleholders", V3(0.12f, PlayerPianoDesign.CASE_HEIGHT, PIANO_POSITION.z - 0.17f)))
            // Chimney lamps along the bar and on the card table.
            for (z in listOf(0.1f, 1.35f, 2.6f)) add(PropSpec("vintage_oil_lamp", V3(BAR_FRONT_X - 0.25f, BAR_TOP, z), scale = 0.43f))
            add(PropSpec("vintage_oil_lamp", CARD_TABLE + V3(0.08f, CARD_TABLE_TOP, 0.12f), scale = 0.43f))
            // A chimney lamp on the xylophone's lamp shelf throws its pool over the bars.
            add(PropSpec("vintage_oil_lamp", XylophoneAutomatonDesign.LAMP, yawDegrees = XylophoneAutomatonDesign.PLACEMENT.yawDegrees, scale = 0.43f))
            for ((i, z) in listOf(0.15f, 0.95f, 1.75f, 2.55f).withIndex()) {
                add(PropSpec("bar_chair_round_01", V3(BAR_FRONT_X + 0.55f, 0f, z), yawDegrees = 25f * i))
            }
            // The back bar's bottles are code-built (SaloonDecorDesign.BOTTLES): the scanned set's
            // transmission glass renders as opaque cream here, and it spans 0.64 m from its origin.
            for (angle in listOf(130f, 230f, 0f)) {
                val a = Math.toRadians(angle.toDouble())
                add(
                    PropSpec(
                        "bar_chair_round_01",
                        V3(CARD_TABLE.x + 0.78f * sin(a).toFloat(), 0f, CARD_TABLE.z + 0.78f * cos(a).toFloat()),
                        yawDegrees = angle,
                    )
                )
            }
            add(PropSpec("wine_barrel_01", V3(3.15f, 0f, 3.55f), yawDegrees = 15f))
            add(PropSpec("wine_barrel_01", V3(4.1f, 0f, 1.3f), yawDegrees = 70f))
            add(PropSpec("Rockingchair_01", V3(2.75f, -0.102f, 2.45f), yawDegrees = -145f, role = ROCKING_CHAIR))
            add(PropSpec("WoodenTable_02", V3(3.25f, 0f, 2.95f)))
        }

    const val ROCKING_CHAIR = "rocking_chair"

    /** Where cards and chips lie on the card table. */
    val CARD_TABLE_SURFACE: V3 = CARD_TABLE + V3(0f, CARD_TABLE_TOP, 0f)

    /** Volume around the piano lanterns where dust drifts through the light. */
    val DUST_MIN = V3(-1.1f, 0.9f, -1.95f)
    val DUST_MAX = V3(1.1f, 2.6f, -0.6f)

    fun build(meshes: MeshSet) {
        buildShell(meshes)
        SaloonJoinery.musicBay(meshes)
        buildGallery(meshes)
        buildStairs(meshes)
        buildBar(meshes)
        buildCardTable(meshes)
        buildFrontWall(meshes)
    }

    private fun buildShell(meshes: MeshSet) {
        meshes.of(SaloonMaterial.FLOOR).roundedBox(
            V3((LEFT + RIGHT) / 2f, -0.02f, (BACK + FRONT) / 2f),
            V3(RIGHT - LEFT, 0.04f, FRONT - BACK),
            grain = GrainAxis.Z,
        )
        meshes.of(SaloonMaterial.TIN_CEILING).roundedBox(
            V3((LEFT + RIGHT) / 2f, CEILING + 0.02f, (BACK + FRONT) / 2f),
            V3(RIGHT - LEFT, 0.04f, FRONT - BACK),
            grain = GrainAxis.X,
        )
        wall(meshes, Wall.BACK)
        wall(meshes, Wall.FRONT)
        wall(meshes, Wall.LEFT)
        wall(meshes, Wall.RIGHT)
    }

    private enum class Wall { BACK, FRONT, LEFT, RIGHT }

    /** A hole through a wall: from [a0] to [a1] along it (x or z) and from [y0] to [y1]. */
    data class Opening(
        val a0: Float,
        val a1: Float,
        val y0: Float,
        val y1: Float,
    )

    /** The batwing doorway and the two front windows: real openings onto the street outside. */
    val DOOR = Opening(-0.65f, 0.65f, 0f, 2.5f)
    val FRONT_WINDOWS = listOf(Opening(-3.2f, -2.2f, 1.15f, 2.65f), Opening(2.2f, 3.2f, 1.15f, 2.65f))

    /** The tall window above the stairs on the right wall, along z. */
    val STAIR_WINDOW = Opening(1.15f, 2.05f, 3.3f, 4.6f)

    private fun openings(wall: Wall): List<Opening> =
        when (wall) {
            Wall.FRONT -> FRONT_WINDOWS + DOOR
            Wall.RIGHT -> listOf(STAIR_WINDOW)
            else -> emptyList()
        }

    /** Raised-panel wainscot, chair rail, patterned paper, a picture rail and a deep cornice. */
    private fun wall(
        meshes: MeshSet,
        wall: Wall,
    ) {
        val wainscot = meshes.of(SaloonMaterial.WAINSCOT)
        val paper = meshes.of(SaloonMaterial.WALLPAPER)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val alongX = wall == Wall.BACK || wall == Wall.FRONT
        val start = if (alongX) LEFT else BACK
        val end = if (alongX) RIGHT else FRONT
        val plane =
            when (wall) {
                Wall.BACK -> BACK
                Wall.FRONT -> FRONT
                Wall.LEFT -> LEFT
                Wall.RIGHT -> RIGHT
            }
        val inward = if (wall == Wall.BACK || wall == Wall.LEFT) 1f else -1f
        val holes = openings(wall)

        /** One piece of a layer, from [a0] to [a1] along the wall. */
        fun piece(
            a0: Float,
            a1: Float,
            y0: Float,
            y1: Float,
            depth: Float,
            builder: MeshBuilder,
            radius: Float,
        ) {
            val c = (a0 + a1) / 2f
            val l = a1 - a0
            val center =
                if (alongX) V3(c, (y0 + y1) / 2f, plane + inward * depth / 2f)
                else V3(plane + inward * depth / 2f, (y0 + y1) / 2f, c)
            val size = if (alongX) V3(l, y1 - y0, depth) else V3(depth, y1 - y0, l)
            builder.roundedBox(center, size, if (l > 2f * radius && y1 - y0 > 2f * radius) radius else 0f,
                steps = 1, grain = if (alongX) GrainAxis.X else GrainAxis.Z)
        }

        /** A layer from [y0] to [y1] along the whole wall, cut around the openings. */
        fun slab(
            y0: Float,
            y1: Float,
            depth: Float,
            builder: MeshBuilder,
            radius: Float = 0f,
        ) {
            val cuts = (listOf(start, end) + holes.filter { it.y1 > y0 && it.y0 < y1 }.flatMap { listOf(it.a0, it.a1) })
                .filter { it in start..end }.distinct().sorted()
            for ((a0, a1) in cuts.zipWithNext()) {
                val over = holes.filter { it.a0 <= a0 + 1e-4f && it.a1 >= a1 - 1e-4f && it.y1 > y0 && it.y0 < y1 }.sortedBy { it.y0 }
                var y = y0
                for (h in over) {
                    if (h.y0 > y + 1e-4f) piece(a0, a1, y, h.y0, depth, builder, radius)
                    y = maxOf(y, h.y1)
                }
                if (y1 > y + 1e-4f) piece(a0, a1, y, y1, depth, builder, radius)
            }
        }
        slab(0f, WAINSCOT_TOP, 0.03f, wainscot)
        slab(WAINSCOT_TOP, CEILING, 0.02f, paper)
        slab(0f, 0.16f, 0.045f, trim, 0.006f)
        slab(0.16f, 0.184f, 0.04f, walnut, 0.004f)
        slab(WAINSCOT_TOP - 0.067f, WAINSCOT_TOP - 0.02f, 0.041f, trim, 0.005f)
        slab(WAINSCOT_TOP - 0.02f, WAINSCOT_TOP + 0.035f, 0.055f, walnut, 0.012f)
        slab(3.6f, 3.63f, 0.035f, walnut, 0.008f)
        slab(CEILING - 0.22f, CEILING, 0.1f, walnut, 0.012f)
        slab(CEILING - 0.27f, CEILING - 0.22f, 0.06f, trim, 0.008f)
    }

    /**
     * The gallery along the back wall: plank floor on a beam with a dentil moulding, turned posts
     * down to the hall, a balustrade, and four doors to the upstairs rooms.
     */
    private fun buildGallery(meshes: MeshSet) {
        val floor = meshes.of(SaloonMaterial.FLOOR)
        val planks = meshes.of(SaloonMaterial.CEILING)
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val x0 = LEFT
        val x1 = STAIR_X1
        val depth = GALLERY_FRONT_Z - BACK
        floor.roundedBox(V3((x0 + x1) / 2f, GALLERY_Y - 0.015f, (BACK + GALLERY_FRONT_Z) / 2f), V3(x1 - x0, 0.03f, depth), 0f, grain = GrainAxis.X)
        planks.roundedBox(V3((x0 + x1) / 2f, GALLERY_Y - GALLERY_THICKNESS + 0.01f, (BACK + GALLERY_FRONT_Z) / 2f), V3(x1 - x0, 0.02f, depth), 0f, grain = GrainAxis.Z)
        // Front beam, its cap and a dentil course under it.
        walnut.roundedBox(V3((x0 + x1) / 2f, GALLERY_Y - GALLERY_THICKNESS / 2f, GALLERY_FRONT_Z - 0.04f), V3(x1 - x0, GALLERY_THICKNESS, 0.08f), 0.01f, grain = GrainAxis.X)
        trim.roundedBox(V3((x0 + x1) / 2f, GALLERY_Y + 0.01f, GALLERY_FRONT_Z - 0.035f), V3(x1 - x0, 0.03f, 0.1f), 0.008f, grain = GrainAxis.X)
        val underside = GALLERY_Y - GALLERY_THICKNESS
        // Fascia with a narrow shadow line, and exposed joists carrying the floor back to the wall.
        val mid = (x0 + x1) / 2f
        trim.roundedBox(V3(mid, underside + 0.025f, GALLERY_FRONT_Z), V3(x1 - x0, 0.05f, 0.03f), 0.006f, steps = 1)
        walnut.roundedBox(V3(mid, underside + 0.072f, GALLERY_FRONT_Z), V3(x1 - x0, 0.022f, 0.018f), 0.005f, steps = 1)
        for (i in -7..7) {
            val x = i * 0.6f
            val z = (BACK + GALLERY_FRONT_Z - 0.08f) / 2f
            walnut.roundedBox(V3(x, underside - 0.024f, z), V3(0.062f, 0.048f, depth - 0.08f), 0.006f, steps = 1)
        }
        var x = x0 + 0.06f
        while (x < x1 - 0.03f) {
            // A single chamfer across the exposed lower edge of each dentil.
            if (abs(x) > 0.04f) {
                trim.sectionX(V3(x, underside, GALLERY_FRONT_Z), 0.035f,
                    listOf(-0.04f to -0.031f, 0f to -0.031f, 0f to 0.005f, -0.034f to 0.005f, -0.04f to -0.001f))
            }
            x += 0.07f
        }
        // Tied pairs of posts carry the beam. The longer knees face into the wide central span.
        for (px in GALLERY_POSTS) {
            val base = V3(px, 0f, GALLERY_FRONT_Z - 0.04f)
            post(walnut, trim, base, underside)
            val capital = base + V3(0f, underside, 0f)
            walnut.roundedBox(capital + V3(0f, -0.027f, 0f), V3(0.23f, 0.054f, 0.17f), 0.009f, steps = 1)
            trim.roundedBox(capital + V3(0f, -0.066f, 0f), V3(0.19f, 0.024f, 0.16f), 0.005f, steps = 1)
            brass.lathe(capital + V3(0f, -0.123f, 0.075f), listOf(0.023f to 0f, 0.018f to 0.007f, 0.01f to 0.009f), 8, Rot3.aboutX(90f))
            for (side in listOf(-1f, 1f)) {
                val span = if (abs(px) == 3f && px * side < 0f) 0.47f else 0.175f
                val foot = capital + V3(side * 0.04f, -span - 0.025f, 0f)
                val head = capital + V3(side * span, -0.065f, 0f)
                walnut.roundedBox((foot + head) * 0.5f, V3((head - foot).length(), 0.055f, 0.052f),
                    0.006f, steps = 1, rotation = Rot3.aboutZ(side * 45f))
                if (span > 0.2f) {
                    walnut.roundedBox(capital + V3(side * 0.296f, -0.035f, 0f), V3(0.38f, 0.07f, 0.08f), 0.006f, steps = 1)
                    val eye = capital + V3(side * 0.185f, -0.181f, -0.022f)
                    trim.lathe(eye, listOf(0.088f to 0f, 0.109f to 0f, 0.115f to 0.006f, 0.115f to 0.038f,
                        0.109f to 0.044f, 0.088f to 0.044f, 0.088f to 0f), 20, Rot3.aboutX(90f), capBottom = false, capTop = false)
                }
            }
        }
        // Iron hanger rods from the roof to a stirrup under the front beam, each with a turnbuckle
        // and a plate on the tin ceiling: they carry the long span over the orchestrion.
        val iron = meshes.of(SaloonMaterial.IRON)
        val soffit = GALLERY_Y - GALLERY_THICKNESS - 0.048f
        for (hx in GALLERY_HANGERS) {
            val z = HANGER_Z
            iron.lathe(V3(hx, soffit, z), listOf(HANGER_RADIUS to 0f, HANGER_RADIUS to CEILING - soffit), 10)
            iron.roundedBox(V3(hx, soffit - 0.004f, (z + GALLERY_FRONT_Z - 0.1f) / 2f), V3(0.05f, 0.008f, z - GALLERY_FRONT_Z + 0.1f + 0.012f), 0.002f)
            iron.lathe(V3(hx, 3.95f, z), listOf(HANGER_RADIUS to 0f, 0.022f to 0.02f, 0.022f to 0.16f, HANGER_RADIUS to 0.18f), 8)
            for (y in listOf(3.99f, 4.07f)) iron.roundedBox(V3(hx, y, z), V3(0.05f, 0.03f, 0.006f), 0.002f)
            iron.lathe(V3(hx, CEILING - 0.012f, z), listOf(0.02f to 0f, 0.06f to 0.008f, 0.06f to 0.012f), 16)
        }
        // Break the long gallery into bays. Keep the newels clear of the hanger rods.
        val bays = listOf(x0 + 0.05f, -3f, -1.5f, 0f, 1.5f, 3f, STAIR_X0 + 0.04f)
        var start = V3(bays.first(), GALLERY_Y, GALLERY_FRONT_Z - 0.04f)
        for (xEnd in bays.drop(1)) {
            val end = V3(xEnd, start.y, start.z)
            balustrade(meshes, start, end)
            newel(walnut, brass, end, RAIL_HEIGHT + 0.12f)
            start = end
        }
        // Doors to the upstairs rooms.
        for (dx in listOf(-3.0f, -1.15f, 1.15f, 2.95f)) door(meshes, dx)
    }

    private fun door(
        meshes: MeshSet,
        x: Float,
    ) {
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val y0 = GALLERY_Y
        val w = 0.86f
        val h = 2.0f
        val z = BACK + 0.02f
        trim.roundedBox(V3(x, y0 + h / 2f + 0.04f, z + 0.015f), V3(w + 0.14f, h + 0.1f, 0.03f), 0.006f)
        walnut.roundedBox(V3(x, y0 + h / 2f, z + 0.03f), V3(w, h, 0.04f), 0.004f, grain = GrainAxis.Y)
        val panel = listOf(0f to 0f, 0.009f to 0.012f, 0.023f to 0.012f, 0.038f to 0.003f, 0.054f to 0.009f)
        for ((py, ph) in listOf(0.44f to 0.62f, 1.38f to 1.0f)) {
            for (side in listOf(-1f, 1f)) {
                val pos = V3(x + side * 0.172f, y0 + py, z + 0.05f)
                trim.moulding(pos, 0.3f, ph, panel)
                walnut.roundedBox(pos + V3(0f, 0f, 0.004f), V3(0.193f, ph - 0.107f, 0.01f), grain = GrainAxis.Y)
            }
        }
        brass.roundedBox(V3(x + w / 2f - 0.08f, y0 + 0.96f, z + 0.054f), V3(0.042f, 0.15f, 0.008f), 0.003f, steps = 1)
        brass.lathe(V3(x + w / 2f - 0.08f, y0 + 1.0f, z + 0.05f), listOf(0.006f to 0f, 0.006f to 0.03f, 0.022f to 0.045f, 0.02f to 0.06f, 0f to 0.063f), 14, Rot3.aboutX(90f))
        trim.roundedBox(V3(x, y0 + h + 0.104f, z + 0.03f), V3(w + 0.22f, 0.04f, 0.06f), 0.008f, steps = 1)
    }

    /** A turned square-and-round post from [base] up [height] metres. */
    private fun post(
        wood: MeshBuilder,
        trim: MeshBuilder,
        base: V3,
        height: Float,
    ) {
        trim.roundedBox(base + V3(0f, 0.12f, 0f), V3(0.17f, 0.24f, 0.17f), 0.01f)
        wood.roundedBox(base + V3(0f, 0.6f, 0f), V3(0.13f, 0.72f, 0.13f), 0.009f, steps = 1)
        for (a in 0..3) {
            val turn = Rot3.aboutY(a * 90f)
            trim.moulding(base + turn.apply(V3(0f, 0.6f, 0.065f)), 0.09f, 0.59f,
                listOf(0f to 0f, 0.009f to 0.008f, 0.017f to 0f), turn)
        }
        for (y in listOf(0.258f, 0.942f)) {
            trim.roundedBox(base + V3(0f, y, 0f), V3(0.156f, 0.036f, 0.156f), 0.006f, steps = 1)
        }
        wood.lathe(
            base + V3(0f, 0.96f, 0f),
            listOf(
                0.062f to 0f, 0.07f to 0.03f, 0.05f to 0.07f, 0.052f to 0.12f, 0.048f to (height - 1.35f),
                0.058f to (height - 1.29f), 0.05f to (height - 1.24f), 0.065f to (height - 1.17f), 0.065f to (height - 1.14f),
            ),
            20,
        )
        wood.roundedBox(base + V3(0f, height - 0.09f, 0f), V3(0.15f, 0.18f, 0.15f), 0.01f)
    }

    private fun newel(
        wood: MeshBuilder,
        brass: MeshBuilder,
        base: V3,
        height: Float,
    ) {
        wood.roundedBox(base + V3(0f, height * 0.42f, 0f), V3(0.11f, height * 0.84f, 0.11f), 0.008f, steps = 1)
        for (y in listOf(0.12f, height * 0.84f - 0.035f)) {
            wood.roundedBox(base + V3(0f, y, 0f), V3(0.136f, 0.044f, 0.136f), 0.007f, steps = 1)
        }
        wood.lathe(base + V3(0f, height * 0.84f, 0f), listOf(0.07f to 0f, 0.07f to 0.03f, 0.04f to 0.05f, 0.045f to 0.1f, 0.06f to 0.14f, 0.03f to 0.2f, 0f to 0.21f), 20)
        brass.lathe(base + V3(0f, height * 0.84f + 0.2f, 0f), listOf(0.012f to 0f, 0f to 0.02f), 10)
    }

    /** Handrail, bottom rail and turned balusters between two points (may slope). */
    private fun balustrade(
        meshes: MeshSet,
        from: V3,
        to: V3,
        spacing: Float = 0.12f,
    ) {
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val turned = meshes.of(SaloonMaterial.MAHOGANY)
        val d = to - from
        val run = sqrt(d.x * d.x + d.z * d.z)
        PlayerPianoMechanism.tube(walnut, from + V3(0f, RAIL_HEIGHT, 0f), to + V3(0f, RAIL_HEIGHT, 0f), 0.035f, 12)
        val rot = if (d.z == 0f) Rot3.aboutY(90f) else Rot3.aboutX(Math.toDegrees(atan((d.y / run).toDouble())).toFloat())
        val rail = meshes.of(SaloonMaterial.EBONY_TRIM)
        for (y in listOf(RAIL_HEIGHT - 0.031f, 0.081f)) {
            rail.roundedBox((from + to) * 0.5f + V3(0f, y, 0f), V3(0.068f, 0.039f, d.length()),
                0.006f, steps = 1, rotation = rot)
        }
        val count = (run / spacing).toInt()
        for (i in 1 until count) {
            val p = from + d * (i / count.toFloat())
            turned.lathe(
                p + V3(0f, 0.083f, 0f),
                listOf(
                    0.019f to 0f, 0.019f to 0.09f, 0.024f to 0.105f, 0.012f to 0.128f, 0.027f to 0.21f, 0.024f to 0.27f,
                    0.013f to 0.38f, 0.011f to 0.62f, 0.021f to 0.71f, 0.013f to 0.741f, 0.018f to 0.765f, 0.018f to 0.837f,
                ),
                8, capBottom = false, capTop = false,
            )
        }
    }

    /** Seventeen steps up the right wall with a closed stringer, balusters and a turned newel. */
    private fun buildStairs(meshes: MeshSet) {
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val dark = meshes.of(SaloonMaterial.DARK_WOOD)
        val planks = meshes.of(SaloonMaterial.CEILING)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val rise = GALLERY_Y / STAIR_STEPS
        val width = STAIR_X1 - STAIR_X0
        val cx = (STAIR_X0 + STAIR_X1) / 2f
        for (k in 0 until STAIR_STEPS) {
            val zFront = STAIR_BOTTOM_Z - k * STAIR_RUN
            val top = (k + 1) * rise
            // A continuous half-round nosing with a cove beneath the projecting lip.
            walnut.sectionX(V3(cx, top, zFront), width, listOf(
                -0.03f to -STAIR_RUN, 0f to -STAIR_RUN, 0f to 0.021f, -0.006f to 0.029f,
                -0.015f to 0.032f, -0.024f to 0.029f, -0.03f to 0.021f))
            dark.sectionX(V3(cx, top, zFront), width - 0.02f, listOf(-0.048f to 0.005f, -0.03f to 0.005f, -0.03f to 0.019f))
            dark.roundedBox(V3(cx, top - rise / 2f - 0.015f, zFront - 0.005f), V3(width - 0.02f, rise - 0.03f, 0.02f), 0f)
            brass.roundedBox(V3(cx, top + 0.002f, zFront - 0.02f), V3(width - 0.2f, 0.004f, 0.019f))
        }
        // Landing up to the gallery edge.
        val topZ = STAIR_BOTTOM_Z - STAIR_STEPS * STAIR_RUN
        walnut.roundedBox(V3(cx, GALLERY_Y - 0.015f, (topZ + GALLERY_FRONT_Z) / 2f), V3(width, 0.03f, abs(topZ - GALLERY_FRONT_Z) + 0.02f), 0.004f)
        // Sloped stringer on the open side and the sloped soffit underneath.
        val angle = Math.toDegrees(atan((rise / STAIR_RUN).toDouble())).toFloat()
        val length = sqrt((GALLERY_Y * GALLERY_Y) + (STAIR_STEPS * STAIR_RUN) * (STAIR_STEPS * STAIR_RUN))
        val mid = V3(STAIR_X0 - 0.02f, GALLERY_Y / 2f - 0.05f, STAIR_BOTTOM_Z - STAIR_STEPS * STAIR_RUN / 2f)
        walnut.roundedBox(mid, V3(0.05f, 0.32f, length), 0.01f, rotation = Rot3.aboutX(angle), grain = GrainAxis.Z)
        for (y in listOf(-0.15f, 0.15f)) {
            dark.roundedBox(mid + V3(-0.031f, y, 0f), V3(0.022f, 0.035f, length), 0.005f,
                steps = 1, rotation = Rot3.aboutX(angle))
        }
        planks.roundedBox(V3(cx, GALLERY_Y / 2f - 0.2f, mid.z), V3(width, 0.02f, length), 0f, rotation = Rot3.aboutX(angle), grain = GrainAxis.Z)
        // Balustrade following the pitch, from the bottom newel to the gallery.
        val bottom = V3(STAIR_X0 + 0.04f, rise, STAIR_BOTTOM_Z - 0.1f)
        val upper = V3(STAIR_X0 + 0.04f, GALLERY_Y, topZ + 0.05f)
        balustrade(meshes, bottom, upper, spacing = 0.135f)
        balustrade(meshes, upper, V3(upper.x, upper.y, GALLERY_FRONT_Z - 0.04f))
        newel(walnut, brass, upper, RAIL_HEIGHT + 0.12f)
        newel(walnut, brass, V3(bottom.x, 0f, bottom.z + 0.02f), RAIL_HEIGHT + rise + 0.18f)
    }

    /**
     * The bar: a paneled counter with a lacquered top and brass foot rail, and a back bar of
     * mirror panels between turned columns, with shelves of bottles under a dentiled cornice.
     */
    private fun buildBar(meshes: MeshSet) {
        val wood = meshes.of(SaloonMaterial.WALNUT)
        val top = meshes.of(SaloonMaterial.MAHOGANY)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val z0 = BAR_Z0
        val z1 = BAR_Z1
        val cx = BAR_FRONT_X - 0.3f
        wood.roundedBox(V3(cx, 0.53f, (z0 + z1) / 2f), V3(0.6f, 1.06f, z1 - z0), 0.01f, grain = GrainAxis.Z)
        trim.roundedBox(V3(BAR_FRONT_X + 0.02f, 0.08f, (z0 + z1) / 2f), V3(0.04f, 0.16f, z1 - z0), 0.006f, grain = GrainAxis.Z)
        val panels = 6
        val pitch = (z1 - z0) / panels
        for (i in 0 until panels) {
            val c = z0 + pitch * (i + 0.5f)
            val face = V3(BAR_FRONT_X, 0.59f, c)
            trim.moulding(face, pitch - 0.092f, 0.76f,
                listOf(0f to 0f, 0.008f to 0.027f, 0.021f to 0.032f, 0.036f to 0.012f, 0.047f to 0.004f), WallFacing.LEFT.rotation)
            wood.moulding(face, pitch - 0.186f, 0.666f,
                listOf(0f to 0.004f, 0.025f to 0.018f), WallFacing.LEFT.rotation)
            top.roundedBox(face + V3(0.009f, 0f, 0f), V3(0.018f, 0.616f, pitch - 0.236f), grain = GrainAxis.Y)
        }
        for (i in 0..panels) {
            val z = z0 + pitch * i
            wood.roundedBox(V3(BAR_FRONT_X + 0.016f, 0.6f, z), V3(0.036f, 0.88f, 0.062f), 0.005f, steps = 1)
            trim.roundedBox(V3(BAR_FRONT_X + 0.024f, 1.013f, z), V3(0.055f, 0.055f, 0.08f), 0.006f, steps = 1)
            brass.lathe(V3(BAR_FRONT_X + 0.034f, 0.918f, z), listOf(0.018f to 0f, 0.014f to 0.006f, 0.008f to 0.01f), 12, Rot3.aboutZ(-90f))
        }
        top.roundedBox(V3(cx + 0.03f, BAR_TOP - 0.025f, (z0 + z1) / 2f), V3(0.72f, 0.05f, z1 - z0 + 0.1f), 0.016f, steps = 3, grain = GrainAxis.Z)
        trim.roundedBox(V3(BAR_FRONT_X + 0.03f, 1.05f, (z0 + z1) / 2f), V3(0.07f, 0.02f, z1 - z0 + 0.075f), 0.004f, steps = 1)
        // A bullnose cap and a foot rail on flanged, floor-braced stanchions.
        val along = Rot3.aboutX(90f)
        val rail = BAR_FRONT_X + 0.213f
        top.lathe(V3(BAR_FRONT_X + 0.086f, BAR_TOP - 0.025f, z0 - 0.04f),
            listOf(0.018f to 0f, 0.024f to 0.008f, 0.024f to z1 - z0 + 0.072f, 0.018f to z1 - z0 + 0.08f), 14, along)
        brass.lathe(V3(rail, 0.18f, z0), listOf(0.02f to 0f, 0.02f to (z1 - z0)), 16, along)
        for (i in 0..4) {
            val z = z0 + 0.12f + (z1 - z0 - 0.24f) * i / 4f
            val saddle = V3(rail, 0.18f, z)
            brass.lathe(saddle - V3(0f, 0f, 0.021f), listOf(0.022f to 0f, 0.028f to 0.006f, 0.028f to 0.036f, 0.022f to 0.042f), 12, along)
            brass.lathe(V3(BAR_FRONT_X + 0.04f, 0.11f, z), listOf(0.038f to 0f, 0.032f to 0.009f, 0.012f to 0.018f), 12, Rot3.aboutZ(-90f))
            PlayerPianoMechanism.tube(brass, V3(BAR_FRONT_X + 0.055f, 0.11f, z), saddle, 0.011f, 8)
            brass.lathe(V3(rail, 0f, z), listOf(0.041f to 0f, 0.036f to 0.008f, 0.012f to 0.02f, 0.011f to 0.13f, 0.016f to 0.16f), 10)
        }
        // The flared mouths turn back into the bowl, between pairs of stools and clear of the rail.
        for (z in listOf(0.55f, 2.15f)) {
            brass.lathe(V3(BAR_FRONT_X + 0.42f, 0f, z), listOf(0.086f to 0f, 0.092f to 0.012f, 0.086f to 0.022f,
                0.128f to 0.06f, 0.124f to 0.114f, 0.08f to 0.155f, 0.104f to 0.204f, 0.102f to 0.212f,
                0.096f to 0.212f, 0.049f to 0.158f, 0.041f to 0.106f, 0.053f to 0.081f), 22, capTop = false)
        }

        // Back bar.
        val bx = BACK_BAR_X
        val bz0 = BACK_BAR_Z0
        val bz1 = BACK_BAR_Z1
        wood.roundedBox(V3(bx, 0.5f, (bz0 + bz1) / 2f), V3(0.6f, 1.0f, bz1 - bz0), 0.01f, grain = GrainAxis.Z)
        top.roundedBox(V3(bx + 0.02f, 1.02f, (bz0 + bz1) / 2f), V3(0.66f, 0.04f, bz1 - bz0 + 0.06f), 0.01f, grain = GrainAxis.Z)
        val bays = BACK_BAR_BAYS
        val bay = (bz1 - bz0) / bays
        for (i in 0..bays) {
            val z = bz0 + bay * i
            wood.lathe(
                V3(bx + 0.1f, 1.04f, z),
                listOf(0.065f to 0f, 0.065f to 0.039f, 0.052f to 0.06f, 0.052f to 0.11f, 0.06f to 0.125f,
                    0.04f to 0.155f, 0.051f to 0.26f, 0.04f to 1.29f, 0.059f to 1.32f, 0.049f to 1.346f,
                    0.05f to 1.4f, 0.068f to 1.438f, 0.068f to 1.46f),
                18,
            )
            for (y in listOf(1.114f, 2.404f)) {
                brass.lathe(V3(bx + 0.1f, y, z), listOf(0.055f to 0f, 0.057f to 0.004f, 0.055f to 0.018f), 16)
            }
        }
        for (i in 0 until bays) {
            val c = bz0 + bay * (i + 0.5f)
            trim.roundedBox(V3(LEFT + 0.04f, 1.78f, c), V3(0.04f, 1.42f, bay - 0.1f), 0.008f)
            SaloonJoinery.mirror(meshes, V3(LEFT + 0.06f, 1.75f, c), bay - 0.16f)
        }
        for (shelf in BACK_BAR_SHELVES) {
            wood.roundedBox(shelf.center, shelf.size, 0.005f, steps = 1, grain = GrainAxis.Z)
            trim.roundedBox(V3(shelf.x1, shelf.center.y, shelf.center.z), V3(0.015f, 0.026f, shelf.size.z), 0.004f, steps = 1)
            // Brass bottle stop fixed to a side bracket at each end of the shelf.
            val front = shelf.x1 + 0.009f
            val stop = shelf.top + 0.043f
            PlayerPianoMechanism.tube(brass, V3(front, stop, shelf.z0), V3(front, stop, shelf.z1), 0.004f, 8)
            for (end in listOf(shelf.z0, shelf.z1)) {
                PlayerPianoMechanism.tube(brass, V3(front, shelf.center.y, end), V3(front, stop + 0.004f, end), 0.006f, 8)
                wood.roundedBox(V3(shelf.center.x - 0.025f, shelf.center.y - 0.026f, end),
                    V3(shelf.size.x + 0.05f, 0.027f, 0.025f))
                PlayerPianoMechanism.tube(brass, V3(LEFT + 0.063f, shelf.center.y - 0.166f, end),
                    V3(shelf.x1 - 0.045f, shelf.center.y - 0.034f, end), 0.009f, 8)
            }
        }
        // Entablature: frieze, dentils, cornice and a pediment over the middle bay.
        wood.roundedBox(V3(bx, 2.62f, (bz0 + bz1) / 2f), V3(0.6f, 0.24f, bz1 - bz0 + 0.1f), 0.01f, grain = GrainAxis.Z)
        var z = bz0
        while (z < bz1) {
            trim.roundedBox(V3(bx + 0.31f, 2.53f, z), V3(0.03f, 0.04f, 0.035f))
            z += 0.07f
        }
        trim.roundedBox(V3(bx + 0.02f, 2.77f, (bz0 + bz1) / 2f), V3(0.68f, 0.06f, bz1 - bz0 + 0.18f), 0.012f, grain = GrainAxis.Z)
        val mid = (bz0 + bz1) / 2f
        top.roundedBox(V3(bx + 0.305f, 2.568f, mid), V3(0.06f, 0.035f, bz1 - bz0 + 0.12f), 0.005f, steps = 1)
        for (i in 0 until bays) {
            top.moulding(V3(bx + 0.3f, 2.666f, bz0 + bay * (i + 0.5f)), bay - 0.06f, 0.126f,
                listOf(0f to 0f, 0.012f to 0.018f, 0.032f to 0f), WallFacing.LEFT.rotation)
        }
        for (side in listOf(-1f, 1f)) {
            wood.roundedBox(V3(bx + 0.02f, 2.95f, mid + side * 0.32f), V3(0.08f, 0.05f, 0.72f), 0.01f, rotation = Rot3.aboutX(side * 22f))
        }
        brass.lathe(V3(bx + 0.02f, 3.06f, mid), listOf(0.05f to 0f, 0.03f to 0.06f, 0.05f to 0.1f, 0f to 0.16f), 16)
    }

    /** A leather-edged baize table on a turned pedestal, four splayed feet and brass shoes. */
    private fun buildCardTable(meshes: MeshSet) {
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val c = CARD_TABLE
        val at = CARD_TABLE_SURFACE
        val field = CARD_TABLE_RADIUS - 0.05f
        meshes.of(SaloonMaterial.FELT_GREEN).lathe(at, listOf(field to -0.007f, field to 0f), 56, capBottom = false)
        // Roll the profile from the apron up and inward. A top cap here would cover the baize.
        walnut.lathe(at, listOf(
            0.475f to -0.102f, 0.49f to -0.092f, 0.49f to -0.052f, 0.53f to -0.05f,
            0.55f to -0.031f, 0.55f to -0.015f, 0.535f to -0.008f, field to -0.008f,
            field to -0.015f,
        ), 56, capTop = false)
        meshes.of(SaloonMaterial.BELT_LEATHER).lathe(at, listOf(
            0.547f to -0.014f, 0.553f to -0.01f, 0.549f to 0.002f,
            0.536f to 0.009f, 0.512f to 0.008f, field to 0.003f, field to -0.009f,
        ), 56, capBottom = false, capTop = false)
        trim.lathe(at, listOf(0.489f to -0.083f, 0.498f to -0.078f, 0.498f to -0.072f, 0.489f to -0.066f),
            56, capBottom = false, capTop = false)
        walnut.lathe(c, listOf(
            0.069f to 0.046f, 0.092f to 0.064f, 0.092f to 0.125f, 0.074f to 0.144f,
            0.074f to 0.19f, 0.086f to 0.21f, 0.052f to 0.244f, 0.078f to 0.32f,
            0.049f to 0.49f, 0.049f to 0.55f, 0.078f to 0.583f, 0.067f to 0.615f,
            0.125f to 0.646f, 0.125f to CARD_TABLE_TOP - 0.102f,
        ), 20, capTop = false)
        for (k in 0 until 4) {
            val turn = Rot3.aboutY(45f + 90f * k)
            val foot = c + turn.apply(V3(0f, 0f, 0.341f))
            walnut.roundedBox(c + turn.apply(V3(0f, 0.103f, 0.21f)), V3(0.067f, 0.061f, 0.31f),
                0.011f, steps = 1, rotation = turn * Rot3.aboutX(17f))
            brass.lathe(foot, listOf(0.038f to 0f, 0.042f to 0.008f, 0.035f to 0.016f, 0.03f to 0.043f), 12)
            trim.roundedBox(at + turn.apply(V3(0f, -0.128f, 0.215f)), V3(0.04f, 0.052f, 0.3f),
                0.004f, steps = 1, rotation = turn)
        }
        SaloonDecorDesign.deal(meshes)
    }

    /** How deep the window and door linings run out through the (thin) wall, like a real wall. */
    const val REVEAL = 0.22f

    /**
     * Batwing doors and two windows in the front wall and a tall window above the stairs, all
     * real openings with deep linings: through them the guest sees the moonlit street outside
     * ([SaloonOutside]), with parallax, instead of a painted pane.
     */
    private fun buildFrontWall(meshes: MeshSet) {
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val z = FRONT - 0.035f
        trim.roundedBox(V3(0f, 2.56f, z), V3(1.5f, 0.12f, 0.06f), 0.01f)
        lining(walnut, Wall.FRONT, DOOR)
        for (side in listOf(-1f, 1f)) {
            trim.roundedBox(V3(side * 0.7f, 1.25f, z), V3(0.1f, 2.5f, 0.06f), 0.01f)
            SaloonJoinery.batwing(meshes, side, z - 0.03f)
            val wx = side * 2.7f
            walnut.moulding(V3(wx, 1.9f, FRONT - 0.02f), 1.16f, 1.66f,
                listOf(0f to 0f, 0.009f to 0.037f, 0.024f to 0.037f, 0.044f to 0.015f,
                    0.067f to 0.015f, 0.08f to 0.025f, 0.08f to -0.023f), WallFacing.FRONT.rotation)
            trim.roundedBox(V3(wx, 1.9f, FRONT - 0.006f), V3(0.043f, 1.5f, 0.05f), 0.005f, steps = 1)
            for (k in 0..3) trim.roundedBox(V3(wx, 1.15f + k * 0.5f, FRONT - 0.005f),
                V3(1.0f, 0.032f, 0.045f), 0.004f, steps = 1)
            walnut.roundedBox(V3(wx, 1.114f, FRONT - 0.07f), V3(1.177f, 0.043f, 0.126f), 0.009f, steps = 1)
            for (sideX in listOf(-1f, 1f)) {
                walnut.sectionX(V3(wx + sideX * 0.426f, 1.09f, FRONT - 0.036f), 0.055f,
                    listOf(-0.097f to 0f, -0.022f to -0.08f, 0f to -0.08f, 0f to 0f))
            }
            lining(walnut, Wall.FRONT, FRONT_WINDOWS[if (side < 0f) 0 else 1])
        }
        val x = RIGHT - 0.03f
        walnut.moulding(V3(x + 0.01f, 3.95f, 1.6f), 1.06f, 1.46f, listOf(0f to 0f, 0.015f to 0.028f,
            0.035f to 0.028f, 0.064f to 0.015f, 0.08f to 0.021f, 0.08f to -0.023f), WallFacing.RIGHT.rotation)
        for (k in 0..2) trim.roundedBox(V3(x, 3.95f, 1.15f + k * 0.45f), V3(0.055f, 1.36f, 0.05f), 0.006f, steps = 1)
        for (k in 0..2) trim.roundedBox(V3(x, 3.3f + k * 0.65f, 1.6f), V3(0.055f, 0.05f, 0.96f), 0.006f, steps = 1)
        lining(walnut, Wall.RIGHT, STAIR_WINDOW)
    }

    /**
     * The window panes, apart from the shared glass: old wavy crown glass, drawn with its own
     * rough material so a lamp across the room glints in it as a soft smear, not as a ball of
     * light floating in the window (as the smooth case glass showed it).
     */
    fun windowPanes(): MeshBuilder =
        MeshBuilder().apply {
            for (side in listOf(-1f, 1f)) roundedBox(V3(side * 2.7f, 1.9f, FRONT + 0.02f), V3(1.0f, 1.5f, 0.004f), 0f)
            roundedBox(V3(RIGHT + 0.02f, 3.95f, 1.6f), V3(0.004f, 1.3f, 0.9f), 0f)
        }

    /** Head, sill and jambs of an opening, running [REVEAL] out through the wall. */
    private fun lining(
        wood: MeshBuilder,
        wall: Wall,
        o: Opening,
    ) {
        val t = 0.03f
        val plane = if (wall == Wall.FRONT) FRONT else RIGHT
        val mid = plane + REVEAL / 2f - 0.01f
        fun box(
            a: Float,
            y: Float,
            la: Float,
            ly: Float,
        ) = if (wall == Wall.FRONT) {
            wood.roundedBox(V3(a, y, mid), V3(la, ly, REVEAL), 0.004f, steps = 1)
        } else {
            wood.roundedBox(V3(mid, y, a), V3(REVEAL, ly, la), 0.004f, steps = 1)
        }
        box((o.a0 + o.a1) / 2f, o.y1 + t / 2f, o.a1 - o.a0 + 2f * t, t)
        if (o.y0 > 0.01f) box((o.a0 + o.a1) / 2f, o.y0 - t / 2f, o.a1 - o.a0 + 2f * t, t)
        for (a in listOf(o.a0 - t / 2f, o.a1 + t / 2f)) box(a, (o.y0 + o.y1) / 2f, t, o.y1 - o.y0)
    }
}
