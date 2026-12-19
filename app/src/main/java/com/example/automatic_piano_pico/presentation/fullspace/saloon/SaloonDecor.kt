package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Which wall a picture hangs on, by the direction it faces into the room. */
enum class WallFacing(
    val normal: V3,
    val yawDegrees: Float,
) {
    BACK(V3(0f, 0f, 1f), 0f),
    FRONT(V3(0f, 0f, -1f), 180f),
    LEFT(V3(1f, 0f, 0f), 90f),
    RIGHT(V3(-1f, 0f, 0f), -90f),
    ;

    val rotation: Rot3
        get() = Rot3.aboutY(yawDegrees)

    /** The viewer's right, looking at the wall. */
    val right: V3
        get() = rotation.apply(V3(1f, 0f, 0f))
}

/**
 * Surfaces of the dressing that no shared [SaloonMaterial] has, each with its own lit material:
 * old bottle glass, labels and seals, smoke-yellowed bone. Linear base
 * colour, roughness and metalness; nothing glows, they only catch the lamps. [bakeAs] is the
 * material that stands in for it when the bake renders it as an occluder.
 */
enum class DecorFinish(
    val rgb: Rgb,
    val roughness: Float,
    val metallic: Float = 0f,
    val bakeAs: SaloonMaterial,
) {
    /** Bottle glass, dark in the dim room: the colour shows only where the lamps glint on it. */
    AMBER_GLASS(Rgb(0.11f, 0.05f, 0.013f), 0.1f, bakeAs = SaloonMaterial.WHISKEY),
    GREEN_GLASS(Rgb(0.02f, 0.055f, 0.026f), 0.1f, bakeAs = SaloonMaterial.WHISKEY),
    BROWN_GLASS(Rgb(0.05f, 0.026f, 0.011f), 0.12f, bakeAs = SaloonMaterial.WHISKEY),
    OLIVE_GLASS(Rgb(0.04f, 0.045f, 0.016f), 0.11f, bakeAs = SaloonMaterial.WHISKEY),
    STONEWARE(Rgb(0.19f, 0.13f, 0.075f), 0.42f, bakeAs = SaloonMaterial.WHISKEY),
    /** Paper labels, yellowed and smoke-dimmed. */
    LABEL(Rgb(0.27f, 0.22f, 0.15f), 0.9f, bakeAs = SaloonMaterial.PAPER),
    LABEL_DARK(Rgb(0.16f, 0.07f, 0.045f), 0.88f, bakeAs = SaloonMaterial.PAPER),
    /** Sealing wax and a tarnished foil capsule over the corks. */
    SEAL(Rgb(0.17f, 0.03f, 0.02f), 0.5f, bakeAs = SaloonMaterial.CHIP_RED),
    CAPSULE(Rgb(0.36f, 0.28f, 0.15f), 0.45f, 0.7f, bakeAs = SaloonMaterial.BRASS),
    /** The longhorn skull: old bone, yellowed by years of lamp and cigar smoke. */
    BONE(Rgb(0.34f, 0.28f, 0.2f), 0.8f, bakeAs = SaloonMaterial.PARCHMENT),
}

/** The silhouette of a bottle on the back bar, turned about its axis: (radius, height) from the base. */
enum class BottleShape(
    val profile: List<Pair<Float, Float>>,
    /** Where its label runs, from and to (height above the base). */
    val label: ClosedFloatingPointRange<Float>?,
    /** Radius of the neck under the seal and how far down the seal reaches. */
    val neck: Float,
    val seal: Float,
) {
    /** A round-shouldered quart of whiskey. */
    WHISKEY(
        listOf(0.032f to 0f, 0.036f to 0.004f, 0.037f to 0.012f, 0.037f to 0.185f, 0.033f to 0.21f, 0.021f to 0.235f, 0.0135f to 0.25f, 0.0125f to 0.285f, 0.0145f to 0.288f, 0.0145f to 0.296f, 0.011f to 0.298f),
        0.06f..0.15f,
        0.0125f,
        0.04f,
    ),
    /** A tall high-shouldered wine bottle. */
    WINE(
        listOf(0.033f to 0f, 0.0365f to 0.005f, 0.0365f to 0.2f, 0.03f to 0.225f, 0.016f to 0.25f, 0.0135f to 0.265f, 0.0135f to 0.305f, 0.0155f to 0.308f, 0.0155f to 0.318f, 0.012f to 0.32f),
        0.05f..0.13f,
        0.0135f,
        0.05f,
    ),
    /** A squat brandy flask. */
    FLASK(
        listOf(0.04f to 0f, 0.045f to 0.008f, 0.046f to 0.1f, 0.04f to 0.13f, 0.02f to 0.155f, 0.0135f to 0.165f, 0.0125f to 0.2f, 0.0145f to 0.203f, 0.0145f to 0.21f, 0.011f to 0.212f),
        0.03f..0.09f,
        0.0125f,
        0.03f,
    ),
    /** A slim bottle of bitters. */
    BITTERS(
        listOf(0.027f to 0f, 0.03f to 0.004f, 0.03f to 0.15f, 0.026f to 0.168f, 0.013f to 0.185f, 0.0105f to 0.195f, 0.0105f to 0.23f, 0.0125f to 0.233f, 0.0125f to 0.24f, 0.009f to 0.242f),
        0.04f..0.11f,
        0.0105f,
        0.03f,
    ),
    /** A salt-glazed stoneware whiskey jug, corked. */
    JUG(
        listOf(0.045f to 0f, 0.058f to 0.03f, 0.064f to 0.09f, 0.06f to 0.14f, 0.044f to 0.175f, 0.022f to 0.195f, 0.017f to 0.205f, 0.017f to 0.225f, 0.02f to 0.228f, 0.02f to 0.236f, 0.012f to 0.238f),
        null,
        0.017f,
        0.0f,
    ),
    ;

    val radius: Float
        get() = profile.maxOf { it.first }
    val height: Float
        get() = profile.last().second

    /** How far it reaches from its axis, its handle included. */
    val reach: Float
        get() = if (this == JUG) JUG_HANDLE_REACH else radius
}

/** The jug's loop handle stands out this far from its axis. */
private const val JUG_HANDLE_REACH = 0.074f

/** One bottle on a back-bar shelf: its shape and finishes, its base centre and its turn (degrees). */
data class Bottle(
    val shape: BottleShape,
    val glass: DecorFinish,
    val labelFinish: DecorFinish?,
    val sealFinish: DecorFinish?,
    val base: V3,
    val turnDegrees: Float,
    /** Index into [SaloonRoomDesign.BACK_BAR_SHELVES]. */
    val shelf: Int,
)

/**
 * A picture on a wall: an image from `assets/saloon/art` at [center] (on the wall's surface),
 * [width] × [height] metres. Oil paintings hang in carved gilt frames; bills are pinned paper.
 */
data class Picture(
    val asset: String,
    val center: V3,
    val width: Float,
    val height: Float,
    val wall: WallFacing,
    val framed: Boolean,
) {
    /** The image's own surface, just in front of the wall (and of its frame's backing). */
    val surface: V3
        get() = center + wall.normal * (if (framed) 0.022f else 0.004f)
}

/**
 * The saloon's lived-in dressing (concept: `docs/concept/round5/`): oil paintings in gilt
 * frames, bills pinned to the walls, a longhorn skull over the back bar, smouldering cigars in
 * ashtrays; and outside the windows and the batwing doors, the moonlit street: a porch, the dirt
 * street and the false fronts across it, the night sky above the stair window, all closed in by a
 * dark night box so no ray through an opening ever leaves the scene.
 */
object SaloonDecorDesign {
    private val r = SaloonRoomDesign

    /** Wallpaper and its slab stand 2 cm proud of the wall planes. */
    private const val WALL = 0.02f

    val PICTURES: List<Picture> =
        listOf(
            // Over the drum machine, between the bay and the clock-side sconce.
            Picture("painting_mesa", V3(-1.80f, 2.18f, r.BACK + WALL), 0.86f, 0.645f, WallFacing.BACK, framed = true),
            // The house's own bill beside the clock, over the xylophone.
            Picture("poster_bill", V3(2.27f, 1.62f, r.BACK + WALL), 0.34f, 0.51f, WallFacing.BACK, framed = false),
            // The owner's portrait, upstairs between the middle doors, looking down on the hall.
            Picture("painting_portrait", V3(0f, 3.92f, r.BACK + WALL), 0.60f, 0.80f, WallFacing.BACK, framed = true),
            // Behind the guest, either side of the batwing doors.
            Picture("painting_storm", V3(-1.47f, 1.88f, r.FRONT - WALL), 0.60f, 0.80f, WallFacing.FRONT, framed = true),
            Picture("painting_river", V3(1.62f, 1.98f, r.FRONT - WALL), 0.80f, 0.60f, WallFacing.FRONT, framed = true),
            Picture("poster_wanted", V3(0.99f, 1.48f, r.FRONT - WALL), 0.30f, 0.45f, WallFacing.FRONT, framed = false),
        )

    /** Mounted longhorn skull on the left wall over the back bar's pediment, facing the hall. */
    val SKULL = V3(r.LEFT + WALL, 3.52f, 1.35f)

    /** Smouldering cigars: where each one's ember glows (smoke rises from here). */
    val CIGAR_EMBERS: List<V3>
        get() = ASHTRAYS.map { it + CIGAR_TIP }

    val ASHTRAYS: List<V3> =
        listOf(
            r.CARD_TABLE_SURFACE + V3(-0.24f, 0f, 0.22f),
            V3(r.BAR_FRONT_X - 0.33f, r.BAR_TOP, 1.95f),
        )
    private val CIGAR_TIP = V3(0.085f, 0.022f, 0.01f)

    /** Five face-up cards laid clear of the lamp and glasses, and a squared pack with a printed back. */
    fun deal(meshes: MeshSet) {
        val at = r.CARD_TABLE_SURFACE
        val paper = meshes.of(SaloonMaterial.CARD)
        val red = meshes.of(SaloonMaterial.CHIP_RED)
        val black = meshes.of(SaloonMaterial.EBONY_TRIM)
        val deck = at + V3(-0.096f, 0f, -0.265f)
        val turn = Rot3.aboutY(13f)
        paper.roundedBox(deck + V3(0f, 0.009f, 0f), V3(0.063f, 0.018f, 0.088f), 0.002f, steps = 1, rotation = turn)
        red.moulding(deck + V3(0f, 0.0186f, 0f), 0.057f, 0.082f, listOf(0f to 0f, 0.002f to 0f),
            turn * Rot3.aboutX(-90f))
        red.roundedBox(deck + V3(0f, 0.0183f, 0f), V3(0.049f, 0.0006f, 0.074f), rotation = turn)
        for (i in -2..2) {
            val rotation = Rot3.aboutY(-7f * i)
            val pos = at + V3(i * 0.081f, 0f, -0.058f + i * i * 0.007f)
            paper.roundedBox(pos + V3(0f, 0.0004f, 0f), V3(0.063f, 0.0008f, 0.088f), rotation = rotation)
            fun mark(x: Float, z: Float) {
                val p = pos + rotation.apply(V3(x, 0.0014f, z))
                val a = rotation.apply(V3(0.0055f, 0f, 0f))
                val b = rotation.apply(V3(0f, 0f, 0.0075f))
                if (i % 2 == 0) {
                    red.quad(p - a, p + b, p + a, p - b)
                } else {
                    black.tri(p - a + b * 0.5f, p + a + b * 0.5f, p - b)
                    black.tri(p - a * 0.53f + b, p + a * 0.53f + b, p)
                }
            }
            val count = i + 3
            if (count % 2 == 1) mark(0f, 0f)
            for (side in listOf(-1f, 1f)) {
                if (count >= 4) for (x in listOf(-0.014f, 0.014f)) mark(x, side * 0.022f)
                else if (count > 1) mark(0f, side * 0.024f)
            }
        }
        for ((offset, height) in listOf(V3(0.22f, 0f, 0.12f) to 8, V3(0.256f, 0f, 0.152f) to 4,
            V3(-0.178f, 0f, 0.103f) to 3)) {
            for (k in 0 until height) {
                val chip = if (k % 3 == 0) meshes.of(SaloonMaterial.IVORY) else red
                chip.lathe(at + offset + V3(0f, k * 0.0035f, 0f),
                    listOf(0.018f to 0f, 0.019f to 0.0007f, 0.019f to 0.0035f), 16, capBottom = false, capTop = k == height - 1)
            }
        }
    }

    /** Static parts: frames, tacks, the skull and its plaque, ashtrays and cigars. */
    fun build(meshes: MeshSet) {
        for (p in PICTURES) frame(meshes, p)
        skull(meshes)
        for (a in ASHTRAYS) ashtray(meshes, a)
    }

    /** The image quad of [p], UVs 0..1 across it (v up from the image's bottom row). */
    fun canvas(p: Picture): MeshBuilder =
        MeshBuilder().apply {
            val right = p.wall.right * (p.width / 2f)
            val up = V3(0f, p.height / 2f, 0f)
            val c = p.surface
            quadUv(c - right - up, c + right - up, c + right + up, c - right + up, floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
        }

    private fun frame(
        meshes: MeshSet,
        p: Picture,
    ) {
        val local = MeshSet()
        val w = p.width
        val h = p.height
        if (p.framed) {
            // The image is set back into a carved sight edge, with a deep wood cove and a
            // rubbed gilded outer lip. Each member mitres into its neighbours at the corners.
            val gilt = local.of(SaloonMaterial.CAST_GOLD)
            val liner = local.of(SaloonMaterial.EBONY_TRIM)
            val back = local.of(SaloonMaterial.DARK_WOOD)
            val m = 0.075f
            val fw = w + 2f * m
            val fh = h + 2f * m
            back.moulding(V3.ZERO, fw, fh, listOf(0f to 0f, 0f to 0.036f, 0.004f to 0.046f))
            gilt.moulding(V3.ZERO, fw, fh, listOf(0.004f to 0.046f, 0.01f to 0.052f, 0.016f to 0.052f,
                0.02f to 0.046f, 0.024f to 0.047f, 0.027f to 0.043f))
            back.moulding(V3.ZERO, fw, fh, listOf(0.027f to 0.043f, 0.035f to 0.034f, 0.047f to 0.029f, 0.054f to 0.029f))
            gilt.moulding(V3.ZERO, fw, fh, listOf(0.054f to 0.029f, 0.059f to 0.036f, 0.064f to 0.036f, 0.068f to 0.031f))
            liner.moulding(V3.ZERO, fw, fh, listOf(0.068f to 0.031f, m to 0.028f, m to 0.019f))

            // Corner ornaments.
            for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                val corner = V3(sx * (w / 2f + m / 2f), sy * (h / 2f + m / 2f), 0.032f)
                gilt.lathe(corner, listOf(0.023f to 0f, 0.028f to 0.011f, 0.017f to 0.015f, 0.011f to 0.014f, 0.009f to 0.021f),
                    12, Rot3.aboutX(90f), capBottom = false)
                for (k in 0 until 8) {
                    val r = Rot3.aboutZ(k * 45f)
                    val root = corner + r.apply(V3(0f, 0.011f, 0.015f))
                    val end = corner + r.apply(V3(0f, 0.026f, 0.012f))
                    val side = r.apply(V3(0.005f, 0f, 0f))
                    val tip = corner + r.apply(V3(0f, 0.019f, 0.019f))
                    gilt.tri(root - side, tip, end)
                    gilt.tri(root + side, end, tip)
                }
            }
            back.roundedBox(V3(0f, 0f, 0.01f), V3(w + 0.02f, h + 0.02f, 0.02f), 0f)
            val steel = local.of(SaloonMaterial.STEEL)
            val top = h / 2f + m
            val headroom = if (p.wall == WallFacing.BACK && p.center.y < r.GALLERY_Y)
                r.GALLERY_Y - r.GALLERY_THICKNESS - p.center.y - top else 0.15f
            val nail = V3(0f, top + minOf(0.12f, headroom - 0.068f), 0.004f)
            steel.lathe(nail - V3(0f, 0f, 0.004f), listOf(0.004f to 0f, 0.004f to 0.006f, 0.008f to 0.007f, 0.007f to 0.009f),
                8, Rot3.aboutX(90f))
            for (side in listOf(-1f, 1f)) {
                PlayerPianoMechanism.tube(steel, V3(side * w * 0.3f, top, 0.005f), nail, 0.0012f, 4)
            }
        } else {
            // Tacks at the corners of a pinned bill.
            val brass = local.of(SaloonMaterial.BRASS)
            for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                brass.lathe(V3(sx * (w / 2f - 0.015f), sy * (h / 2f - 0.015f), 0.002f), listOf(0.006f to 0f, 0.005f to 0.003f, 0f to 0.004f), 8, Rot3.aboutX(90f))
            }
        }
        for ((material, builder) in local.entries()) meshes.of(material).appendTransformed(builder, p.wall.rotation, V3.ZERO, p.center)
    }

    /**
     * Parts of the dressing with their own finishes ([DecorFinish]): the back bar's bottles and the
     * skull's bone. Attached by the scene with one lit material per finish.
     */
    fun finishes(): Map<DecorFinish, MeshBuilder> {
        val out = java.util.EnumMap<DecorFinish, MeshBuilder>(DecorFinish::class.java)
        for ((f, b) in bottles()) out.getOrPut(f) { MeshBuilder() }.append(b)
        out.getOrPut(DecorFinish.BONE) { MeshBuilder() }.append(skullBone())
        return out
    }

    /** The longhorn skull's bone (cranium, muzzle, horns) in the room, without its plaque and tips. */
    fun skullBone(): MeshBuilder {
        val local = MeshSet()
        skullParts(local)
        return MeshBuilder().apply { appendTransformed(local.of(SaloonMaterial.PARCHMENT), WallFacing.LEFT.rotation, V3.ZERO, SKULL) }
    }

    /** A longhorn skull on a walnut shield: bone cranium and muzzle, horns sweeping out and up. */
    private fun skull(meshes: MeshSet) {
        val local = MeshSet()
        skullParts(local)
        // The bone has its own finish (see [skullBone]); the plaque and the horn tips stay here.
        for ((material, builder) in local.entries()) {
            if (material != SaloonMaterial.PARCHMENT) meshes.of(material).appendTransformed(builder, WallFacing.LEFT.rotation, V3.ZERO, SKULL)
        }
    }

    /** The skull in its own space: bone as [SaloonMaterial.PARCHMENT], tips and plaque. */
    private fun skullParts(local: MeshSet) {
        val bone = local.of(SaloonMaterial.PARCHMENT)
        val tips = local.of(SaloonMaterial.EBONY_TRIM)
        val plaque = local.of(SaloonMaterial.WALNUT)
        plaque.roundedBox(V3(0f, 0f, 0.015f), V3(0.36f, 0.46f, 0.03f), 0.03f, steps = 3)
        bone.roundedBox(V3(0f, 0.05f, 0.09f), V3(0.2f, 0.14f, 0.13f), 0.05f, steps = 3)
        bone.lathe(V3(0f, 0.0f, 0.1f), listOf(0.07f to 0f, 0.075f to 0.08f, 0.06f to 0.2f, 0.045f to 0.28f, 0.02f to 0.31f), 14, Rot3.aboutX(180f))
        // Eye sockets.
        for (side in listOf(-1f, 1f)) tips.roundedBox(V3(side * 0.06f, 0.02f, 0.155f), V3(0.035f, 0.03f, 0.01f), 0.01f)
        for (side in listOf(-1f, 1f)) {
            val path = listOf(V3(0.08f, 0.09f, 0.08f), V3(0.24f, 0.11f, 0.09f), V3(0.42f, 0.16f, 0.08f), V3(0.56f, 0.27f, 0.06f), V3(0.62f, 0.38f, 0.04f)).map { V3(side * it.x, it.y, it.z) }
            val radius = listOf(0.04f, 0.032f, 0.022f, 0.014f, 0.006f)
            for (k in 0 until path.size - 1) {
                val target = if (k == path.size - 2) tips else bone
                target.lathe(path[k], listOf(radius[k] to 0f, radius[k + 1] to (path[k + 1] - path[k]).length()), 10, aim(path[k + 1] - path[k]), capBottom = false)
                bone.lathe(path[k] + V3(0f, -radius[k], 0f), listOf(0f to 0f, radius[k] to radius[k], 0f to 2f * radius[k]), 8)
            }
        }
    }

    // ---- Bottles ---------------------------------------------------------------------------------

    /**
     * The back bar's bottles: a main row along each shelf, gaps where bottles have been drawn,
     * and a few small ones in front. Deterministic, and every bottle stands wholly on its shelf
     * (tested), clear of its neighbours and of the shelf above.
     */
    val BOTTLES: List<Bottle> =
        buildList {
            val glasses = listOf(DecorFinish.AMBER_GLASS, DecorFinish.GREEN_GLASS, DecorFinish.BROWN_GLASS, DecorFinish.OLIVE_GLASS, DecorFinish.AMBER_GLASS, DecorFinish.BROWN_GLASS)
            val main = listOf(BottleShape.WHISKEY, BottleShape.WINE, BottleShape.WHISKEY, BottleShape.FLASK, BottleShape.WINE, BottleShape.BITTERS, BottleShape.WHISKEY, BottleShape.JUG)
            r.BACK_BAR_SHELVES.forEachIndexed { s, shelf ->
                val random = java.util.Random(101L + 37L * s)
                val placed = mutableListOf<Bottle>()
                fun fits(shape: BottleShape, x: Float, z: Float): Boolean {
                    val rad = shape.reach + BOTTLE_LABEL_PROUD
                    if (x - rad < shelf.x0 + SHELF_MARGIN || x + rad > shelf.x1 - SHELF_MARGIN) return false
                    if (z - rad < shelf.z0 + SHELF_MARGIN || z + rad > shelf.z1 - SHELF_MARGIN) return false
                    if (shape.height > shelf.headroom - 0.03f) return false
                    return placed.none { o -> V3(o.base.x - x, 0f, o.base.z - z).length() < o.shape.reach + rad + 0.006f }
                }
                fun bottle(shape: BottleShape, x: Float, z: Float): Bottle {
                    val glass = if (shape == BottleShape.JUG) DecorFinish.STONEWARE else glasses[random.nextInt(glasses.size)]
                    val label = shape.label?.let { if (random.nextFloat() < 0.75f) (if (random.nextFloat() < 0.6f) DecorFinish.LABEL else DecorFinish.LABEL_DARK) else null }
                    val seal = if (shape == BottleShape.JUG) null else if (random.nextFloat() < 0.5f) DecorFinish.SEAL else DecorFinish.CAPSULE
                    return Bottle(shape, glass, label, seal, V3(x, shelf.top + 0.0005f, z), -25f + 50f * random.nextFloat(), s)
                }
                // Main row, nearer the mirror.
                var z = shelf.z0 + SHELF_MARGIN + 0.01f
                while (true) {
                    if (random.nextFloat() < 0.18f) z += 0.05f + 0.06f * random.nextFloat()
                    val shape = main[random.nextInt(main.size)].takeIf { it != BottleShape.JUG || s % 2 == 0 } ?: BottleShape.WHISKEY
                    val rad = shape.reach + BOTTLE_LABEL_PROUD
                    val cz = z + rad
                    if (cz + rad > shelf.z1 - SHELF_MARGIN) break
                    val x = shelf.x0 + SHELF_MARGIN + rad + 0.012f + 0.012f * random.nextFloat()
                    if (fits(shape, x, cz)) placed += bottle(shape, x, cz)
                    z = cz + rad + 0.006f + 0.02f * random.nextFloat()
                }
                // A few small bottles in front, in the main row's gaps.
                repeat(4) {
                    val shape = if (random.nextBoolean()) BottleShape.BITTERS else BottleShape.FLASK
                    val rad = shape.reach + BOTTLE_LABEL_PROUD
                    val x = shelf.x1 - SHELF_MARGIN - rad - 0.004f
                    val cz = shelf.z0 + rad + SHELF_MARGIN + random.nextFloat() * (shelf.size.z - 2f * (rad + SHELF_MARGIN))
                    if (fits(shape, x, cz)) placed += bottle(shape, x, cz)
                }
                addAll(placed)
            }
        }

    /** Labels stand this far proud of the glass. */
    private const val BOTTLE_LABEL_PROUD = 0.001f

    /** Bottles keep this far in from a shelf's edges. */
    private const val SHELF_MARGIN = 0.006f

    /** Every bottle in the room, one builder per finish (glass, labels, seals). */
    fun bottles(): Map<DecorFinish, MeshBuilder> {
        val out = java.util.EnumMap<DecorFinish, MeshBuilder>(DecorFinish::class.java)
        for (b in BOTTLES) {
            val local = java.util.EnumMap<DecorFinish, MeshBuilder>(DecorFinish::class.java)
            fun of(f: DecorFinish) = local.getOrPut(f) { MeshBuilder(0.3f) }
            val shape = b.shape
            of(b.glass).lathe(V3.ZERO, shape.profile, if (shape == BottleShape.JUG) 20 else 16)
            if (shape == BottleShape.JUG) {
                // A loop handle from the shoulder out and back in to the neck.
                val handle = listOf(V3(-0.056f, 0.13f, 0f), V3(-0.068f, 0.155f, 0f), V3(-0.058f, 0.186f, 0f), V3(-0.022f, 0.198f, 0f))
                for (k in 0 until handle.size - 1) PlayerPianoMechanism.tube(of(b.glass), handle[k], handle[k + 1], 0.0055f, 6)
                of(DecorFinish.BROWN_GLASS).lathe(V3(0f, shape.height - 0.004f, 0f), listOf(0.0155f to 0f, 0.0165f to 0.018f, 0.012f to 0.02f), 10)
            }
            b.labelFinish?.let { f -> shape.label?.let { span -> label(of(f), shape, span) } }
            b.sealFinish?.let { f ->
                val top = shape.height
                of(f).lathe(V3(0f, top - shape.seal, 0f), listOf(shape.neck + 0.0015f to 0f, shape.neck + 0.002f to shape.seal - 0.004f, shape.neck + 0.0025f to shape.seal + 0.001f, shape.neck * 0.7f to shape.seal + 0.003f), 12)
            }
            for ((f, builder) in local) out.getOrPut(f) { MeshBuilder(0.3f) }.appendTransformed(builder, Rot3.aboutY(b.turnDegrees), V3.ZERO, b.base)
        }
        return out
    }

    /** A paper label wrapped part way round the body, centred on +X (toward the room). */
    private fun label(
        b: MeshBuilder,
        shape: BottleShape,
        span: ClosedFloatingPointRange<Float>,
    ) {
        val radius = shape.radius + BOTTLE_LABEL_PROUD
        val steps = 8
        val arc = Math.toRadians(110.0).toFloat()
        fun at(a: Float, y: Float) = V3(radius * cos(a), y, radius * sin(a))
        for (k in 0 until steps) {
            val a0 = -arc / 2f + arc * k / steps
            val a1 = -arc / 2f + arc * (k + 1) / steps
            b.quad(at(a1, span.start), at(a0, span.start), at(a0, span.endInclusive), at(a1, span.endInclusive))
        }
    }

    /** Rotation that turns +Y onto [d]. */
    private fun aim(d: V3): Rot3 {
        val tilt = Math.toDegrees(kotlin.math.atan2(kotlin.math.sqrt(d.x * d.x + d.z * d.z).toDouble(), d.y.toDouble())).toFloat()
        val yaw = Math.toDegrees(kotlin.math.atan2(d.x.toDouble(), d.z.toDouble())).toFloat()
        return Rot3.aboutY(yaw) * Rot3.aboutX(tilt)
    }

    /** A brass ashtray with a cigar resting in its notch, ash on the tip and a glowing ember. */
    private fun ashtray(
        meshes: MeshSet,
        at: V3,
    ) {
        meshes.of(SaloonMaterial.BRASS).lathe(at, listOf(0.05f to 0f, 0.058f to 0.004f, 0.06f to 0.016f, 0.052f to 0.018f, 0.045f to 0.008f, 0f to 0.007f), 20)
        val tail = at + V3(-0.03f, 0.018f, -0.004f)
        val tip = at + CIGAR_TIP
        val d = tip - tail
        meshes.of(SaloonMaterial.BELT_LEATHER).lathe(tail, listOf(0.0075f to 0f, 0.0085f to d.length() * 0.9f), 10, aim(d))
        val ashFrom = tail + d * 0.9f
        meshes.of(SaloonMaterial.PAPER).lathe(ashFrom, listOf(0.0085f to 0f, 0.008f to d.length() * 0.08f), 10, aim(d))
        meshes.of(SaloonMaterial.STAINED_AMBER).lathe(tail + d * 0.98f, listOf(0.0075f to 0f, 0.004f to d.length() * 0.03f, 0f to d.length() * 0.035f), 8, aim(d))
    }

    // ---- Outside --------------------------------------------------------------------------------

    /** The false fronts across the street, a picture plane far enough out for real parallax. */
    val STREET_Z = r.FRONT + 7.5f
    const val STREET_WIDTH = 18f
    const val STREET_HEIGHT = STREET_WIDTH * 687f / 1600f
    const val STREET_BASE = -0.45f

    /** The street lies a step below the porch boardwalk, which is level with the saloon floor. */
    const val STREET_Y = -0.35f

    /** The night sky beyond the stair window. */
    val SKY_X = r.RIGHT + 6f
    const val SKY_WIDTH = 12f
    const val SKY_HEIGHT = 6f
    const val SKY_BASE = 2.2f

    /** The street backdrop, facing back into the saloon. */
    fun streetBackdrop(): MeshBuilder =
        MeshBuilder().apply {
            val h = STREET_WIDTH / 2f
            val z = STREET_Z
            quadUv(V3(h, STREET_BASE, z), V3(-h, STREET_BASE, z), V3(-h, STREET_BASE + STREET_HEIGHT, z), V3(h, STREET_BASE + STREET_HEIGHT, z), floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
        }

    /** The sky beyond the stair window, facing back into the saloon. */
    fun skyBackdrop(): MeshBuilder =
        MeshBuilder().apply {
            val x = SKY_X
            val z0 = 1.6f - SKY_WIDTH / 2f
            val z1 = 1.6f + SKY_WIDTH / 2f
            quadUv(V3(x, SKY_BASE, z0), V3(x, SKY_BASE, z1), V3(x, SKY_BASE + SKY_HEIGHT, z1), V3(x, SKY_BASE + SKY_HEIGHT, z0), floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
        }

    /** The dirt street from the porch to the backdrop, metric UVs for a tiling ground texture. */
    fun street(): MeshBuilder =
        MeshBuilder(2.5f).apply {
            val h = STREET_WIDTH / 2f
            quad(V3(-h, STREET_Y, r.FRONT), V3(-h, STREET_Y, STREET_Z), V3(h, STREET_Y, STREET_Z), V3(h, STREET_Y, r.FRONT))
        }

    /** The saloon's porch boardwalk outside the doors, its posts and a hitching rail. */
    fun porch(): MeshBuilder =
        MeshBuilder(1.2f).apply {
            val z0 = r.FRONT
            val z1 = r.FRONT + 1.8f
            roundedBox(V3(0f, (STREET_Y - 0.01f) / 2f, (z0 + z1) / 2f), V3(9.2f, -STREET_Y - 0.01f, z1 - z0), 0.01f, grain = GrainAxis.X)
            for (x in listOf(-4.4f, -1.6f, 1.6f, 4.4f)) roundedBox(V3(x, 1.6f, z1 - 0.1f), V3(0.12f, 3.2f, 0.12f), 0.01f, grain = GrainAxis.Y)
            roundedBox(V3(0f, 3.2f, (z0 + z1) / 2f), V3(9.4f, 0.08f, z1 - z0 + 0.2f), 0.01f, grain = GrainAxis.X)
            // Hitching rail on two posts out on the street.
            for (x in listOf(-1.4f, 1.4f)) roundedBox(V3(x, STREET_Y + 0.5f, z1 + 0.9f), V3(0.1f, 1.0f, 0.1f), 0.01f, grain = GrainAxis.Y)
            roundedBox(V3(0f, STREET_Y + 0.95f, z1 + 0.9f), V3(3.0f, 0.08f, 0.08f), 0.02f, grain = GrainAxis.X)
        }

    /** A dark box around the whole building: any ray out through a window ends in night. */
    fun nightBox(): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(V3(0f, 6f, 5f), V3(26f, 16f, 26f), 0f)
        }

    // Moonlight in the air is drawn by the atmosphere ([SaloonAtmosphereDesign.MOON_BEAMS]).

    /** Points on a circle, for tests and placements. */
    internal fun ring(
        center: V3,
        radius: Float,
        count: Int,
    ): List<V3> = (0 until count).map { k -> center + V3(radius * cos(2f * PI.toFloat() * k / count), 0f, radius * sin(2f * PI.toFloat() * k / count)) }
}
