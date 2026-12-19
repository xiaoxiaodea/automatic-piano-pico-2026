package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import java.util.EnumMap
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin

/** Every material used by the saloon; one merged mesh per material keeps draw calls low. */
enum class SaloonMaterial(
    val uvTileMeters: Float,
    /** Real size of the texture across the grain, for scans that are not square. */
    val uvTileV: Float = uvTileMeters,
) {
    // Tile sizes are the real-world size of each scanned or painted surface, so grain, wear and
    // pattern read at true scale on every part.
    MAHOGANY(1.0f, 0.5f),
    WALNUT(2.1f),
    WAINSCOT(1.4f),
    WALLPAPER(0.17f),
    TIN_CEILING(0.30f),
    EBONY_TRIM(1.2f),
    BRASS(0.35f),
    COPPER(0.35f),
    STEEL(0.35f),
    IRON(0.5f),
    CAST_GOLD(0.5f),
    SPRUCE(1f),
    MAPLE(1.05f),
    DARK_WOOD(1.2f),
    FELT(0.25f),
    FELT_GREEN(0.25f),
    FELT_WHITE(0.12f),
    LEATHER(0.4f),
    BELT_LEATHER(0.4f),
    RUBBER(1f),
    IVORY(1f),
    PAPER(1f),
    FLOOR(2.03f),
    CEILING(1.5f),
    MIRROR(1f),
    NIGHT_WINDOW(1f),
    CARD(1f),
    CHIP_RED(1f),
    WHISKEY(1f),
    PARCHMENT(1f),
    ROSEWOOD_BAR(0.5f),
    // A painted veneer tile: 1.6 m along the grain, 0.4 m across it (about 9 grain lines a decimetre).
    VENEER(1.6f, 0.4f),
    // The same veneer for lathe-turned parts, whose grain runs along V: 0.4 m around, 1.6 m along.
    VENEER_TURNED(0.4f, 1.6f),
    STAINED_AMBER(1f),
    STAINED_GREEN(1f),
    GLASS(1f),
    BLUED_STEEL(0.35f),
    PETROL_ENAMEL(0.35f),
}

/** Per-material builders for one static group (the piano case or the room). */
class MeshSet {
    private val builders = EnumMap<SaloonMaterial, MeshBuilder>(SaloonMaterial::class.java)

    fun of(material: SaloonMaterial): MeshBuilder =
        builders.getOrPut(material) { MeshBuilder(material.uvTileMeters, material.uvTileV) }

    fun entries(): Map<SaloonMaterial, MeshBuilder> = builders.filterValues { !it.isEmpty }
}

/**
 * An upright player piano of the 1900s, built to real proportions in piano space: origin on the
 * floor at the centre, +Y up, +Z towards the player, the upper case front at Z = 0.
 *
 * The case is a glazed cabinet: the upper glass shows the spoolbox, the air motor and tempo box
 * either side of it, the two-deck pneumatic stack and, behind it, the hammers, dampers, strings
 * and gold plate; the lower glass shows the wind supply (see [PlayerPianoMechanism]). Keys pivot about a hidden balance rail behind the fallboard, so a press
 * tips the key front down like the real action. Black keys stand 12 mm above the whites and, sharing
 * the same pivot, dip less at their shorter fronts, so they are never hidden by the white keys.
 */
object PlayerPianoDesign {
    /** Wide enough for a gear bay inside the case on each side of the action. */
    const val CASE_WIDTH = 1.64f
    const val CASE_HEIGHT = 1.48f
    const val CASE_BACK_Z = -0.34f

    const val WHITE_TOP_Y = 0.735f
    const val WHITE_HEIGHT = 0.022f
    const val WHITE_WIDTH = 0.0225f
    const val WHITE_FRONT_Z = 0.155f
    const val KEY_BACK_Z = 0.004f
    const val KEYBED_TOP = 0.700f
    const val BLACK_RISE = 0.012f
    const val BLACK_WIDTH = 0.0125f
    const val BLACK_LENGTH = 0.095f
    const val PIVOT_Z = -0.20f

    /** White key front dips 10 mm, the real touch depth. */
    const val WHITE_DIP_METERS = 0.010f
    val PRESS_DEGREES: Float =
        Math.toDegrees(atan(WHITE_DIP_METERS / (WHITE_FRONT_Z - PIVOT_Z)).toDouble()).toFloat()

    val WHITE_KEY_SIZE = V3(WHITE_WIDTH, WHITE_HEIGHT, WHITE_FRONT_Z - KEY_BACK_Z)
    val BLACK_KEY_SIZE = V3(BLACK_WIDTH, WHITE_HEIGHT, BLACK_LENGTH)

    private const val PIVOT_Y = WHITE_TOP_Y - WHITE_HEIGHT / 2f
    private val cheekInnerX = PianoKeyboardGeometry.WHITE_KEY_COUNT * PianoKeyboardGeometry.WHITE_KEY_WIDTH / 2f

    // Cabinet frame: side walls, front stiles and the glazing in front of the mechanism.
    const val SIDE_INNER_X = 0.69f
    const val UPPER_GLASS_HALF_WIDTH = 0.66f
    const val UPPER_GLASS_BOTTOM = 0.82f
    const val UPPER_GLASS_TOP = 1.33f
    const val FRAME_FRONT_Z = 0.036f
    const val GLASS_Z = 0.028f
    const val FRIEZE_TOP = 1.43f
    const val LOWER_GLASS_HALF_WIDTH = 0.57f
    const val LOWER_GLASS_BOTTOM = 0.14f
    const val LOWER_GLASS_TOP = 0.645f
    const val LOWER_GLASS_Z = -0.012f
    private val MULLION_X = 0.262f

    /**
     * The gear bays ([PlayerPianoGears]) inside the case either side of the action: from the
     * action's side board out to the glazed side wall, over the key cheeks up to the frieze, with
     * a narrow front window (glass at [GEAR_BAY_GLASS_Z]) beside each pilaster.
     */
    const val GEAR_BAY_BOTTOM = 0.80f
    const val GEAR_BAY_GLASS_Z = 0.028f

    /** A small lamp at the top front of each gear bay, so the wheels read through the glass. */
    val GEAR_LIGHTS = listOf(-1f, 1f).map { V3(it * 0.75f, 1.37f, -0.06f) }

    /** Paper window of the roll box (a real 88-note roll is 286 mm wide). */
    val ROLL_CENTER = V3(0f, 1.17f, 0.014f)
    const val ROLL_WIDTH = 0.286f
    const val ROLL_HEIGHT = 0.20f
    val TOP_SPOOL_CENTER = V3(0f, 1.288f, -0.022f)
    val BOTTOM_SPOOL_CENTER = V3(0f, 1.052f, -0.022f)
    const val SPOOL_RADIUS = 0.018f
    const val GUIDE_RADIUS = 0.004f
    val TOP_EDGE = ROLL_CENTER + V3(0f, ROLL_HEIGHT / 2f, 0f)
    val BOTTOM_EDGE = ROLL_CENTER - V3(0f, ROLL_HEIGHT / 2f, 0f)
    const val ROLL_BOX_HALF_WIDTH = 0.245f


    /**
     * The pilasters stand on the stiles between the action's glass and the gear bays, just clear
     * of the bays' front windows as seen from the guest, so the wheels show through; the candle
     * sconces on their faces.
     */
    const val SCONCE_X = 0.668f
    private const val SCONCE_Z = 0.06f
    val CANDLE_FLAMES = listOf(V3(-SCONCE_X, 1.137f, SCONCE_Z + 0.088f), V3(SCONCE_X, 1.137f, SCONCE_Z + 0.088f))
    val SOUND_SOURCE = V3(0f, 0.95f, -0.15f)

    /**
     * Small lamps inside the cabinet so the brass and felt read through the glass; the upper one
     * sits deep among the action, away from the frieze and roll box it would otherwise flare on.
     */
    val CABINET_LIGHTS = listOf(V3(0f, 1.20f, -0.21f), V3(0f, 0.56f, -0.05f), V3(0f, 0.99f, -0.005f))

    /** Centre of a key's mesh relative to its pivot. */
    fun keyOffset(isBlack: Boolean): V3 =
        if (isBlack) {
            V3(0f, BLACK_RISE, KEY_BACK_Z + BLACK_LENGTH / 2f - PIVOT_Z)
        } else {
            V3(0f, 0f, (KEY_BACK_Z + WHITE_FRONT_Z) / 2f - PIVOT_Z)
        }

    fun keyPivot(midi: Int): V3 {
        val layout = PianoKeyboardGeometry.keys[midi - PianoKeyboardGeometry.FIRST_MIDI]
        return V3(layout.x, PIVOT_Y, PIVOT_Z)
    }

    /** Mesh centre of a key tipped forward by [degrees] about its pivot (positive dips the front). */
    fun keyCenter(
        midi: Int,
        degrees: Float,
    ): V3 {
        val black = PianoKeyboardGeometry.isBlack(midi)
        val offset = keyOffset(black)
        val a = Math.toRadians(degrees.toDouble()).toFloat()
        val c = cos(a)
        val s = sin(a)
        // Rotation about +X: y' = y·c − z·s, z' = y·s + z·c.
        val rotated = V3(offset.x, offset.y * c - offset.z * s, offset.y * s + offset.z * c)
        return keyPivot(midi) + rotated
    }

    /** Top of a key's front edge at [degrees], used by tests to prove black keys stay visible. */
    fun keyFrontTopY(
        midi: Int,
        degrees: Float,
    ): Float {
        val black = PianoKeyboardGeometry.isBlack(midi)
        val size = if (black) BLACK_KEY_SIZE else WHITE_KEY_SIZE
        val front = keyOffset(black) + V3(0f, size.y / 2f, size.z / 2f)
        val a = Math.toRadians(degrees.toDouble()).toFloat()
        return keyPivot(midi).y + front.y * cos(a) - front.z * sin(a)
    }

    /** Static case geometry, grouped by material. Glass is kept apart so it can be drawn last. */
    fun buildCase(meshes: MeshSet) {
        // One continuous dark veneer, its grain along every board (a plank scan tiled on these
        // boards read as a brick grid of seams).
        val wood = meshes.of(SaloonMaterial.VENEER)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val halfW = CASE_WIDTH / 2f

        // Cabinet shell: back board, side walls, a floor and a ceiling for each compartment.
        box(wood, -halfW, halfW, 0.10f, FRIEZE_TOP, CASE_BACK_Z, CASE_BACK_Z + 0.018f, 0.003f)
        val glass = meshes.of(SaloonMaterial.GLASS)
        for (side in listOf(-1f, 1f)) {
            fun sideBox(
                b: MeshBuilder,
                inner: Float,
                outer: Float,
                y0: Float,
                y1: Float,
                z0: Float,
                z1: Float,
                r: Float = 0.004f,
            ) {
                val (x0, x1) = span(side, inner, outer)
                box(b, x0, x1, y0, y1, z0, z1, r)
            }
            val bay = GEAR_BAY_BOTTOM
            // Solid below the gear bay, the bay's floor on top of it.
            sideBox(wood, SIDE_INNER_X, halfW, 0.10f, bay, CASE_BACK_Z, 0f)
            // The action's side board between the action and the bay.
            sideBox(wood, SIDE_INNER_X, SIDE_INNER_X + 0.01f, bay, FRIEZE_TOP, CASE_BACK_Z, 0f, 0.002f)
            // The glazed outer side: back and front stiles, top and bottom rails, glass, brass bead.
            sideBox(wood, halfW - 0.02f, halfW, bay, FRIEZE_TOP, CASE_BACK_Z, CASE_BACK_Z + 0.045f)
            sideBox(wood, halfW - 0.02f, halfW, bay, FRIEZE_TOP, -0.045f, FRAME_FRONT_Z)
            sideBox(wood, halfW - 0.02f, halfW, bay, bay + 0.04f, CASE_BACK_Z, FRAME_FRONT_Z)
            sideBox(wood, halfW - 0.02f, halfW, FRIEZE_TOP - 0.045f, FRIEZE_TOP, CASE_BACK_Z, FRAME_FRONT_Z)
            sideBox(glass, halfW - 0.012f, halfW - 0.008f, bay + 0.04f, FRIEZE_TOP - 0.045f, CASE_BACK_Z + 0.045f, -0.045f, 0f)
            for ((y, z0, z1) in listOf(Triple(bay + 0.04f, CASE_BACK_Z + 0.045f, -0.045f), Triple(FRIEZE_TOP - 0.045f, CASE_BACK_Z + 0.045f, -0.045f))) {
                sideBox(brass, halfW - 0.003f, halfW + 0.002f, y - 0.003f, y + 0.003f, z0, z1, 0.0015f)
            }
            // The bay's narrow front window, between the action's frame and the side wall.
            sideBox(wood, SIDE_INNER_X, halfW - 0.02f, bay, bay + 0.03f, -0.01f, FRAME_FRONT_Z)
            sideBox(wood, SIDE_INNER_X, halfW - 0.02f, FRIEZE_TOP - 0.05f, FRIEZE_TOP, -0.01f, FRAME_FRONT_Z)
            sideBox(glass, SIDE_INNER_X + 0.01f, halfW - 0.02f, bay + 0.03f, FRIEZE_TOP - 0.05f, GEAR_BAY_GLASS_Z - 0.002f, GEAR_BAY_GLASS_Z + 0.002f, 0f)
            sideBox(brass, SIDE_INNER_X + 0.01f, halfW - 0.02f, bay + 0.03f, bay + 0.036f, GEAR_BAY_GLASS_Z + 0.002f, GEAR_BAY_GLASS_Z + 0.006f, 0.0015f)
        }
        box(wood, -SIDE_INNER_X, SIDE_INNER_X, 0.664f, 0.684f, CASE_BACK_Z, -0.03f, 0f)
        box(wood, -halfW, halfW, FRIEZE_TOP - 0.012f, FRIEZE_TOP, CASE_BACK_Z, FRAME_FRONT_Z, 0f)

        buildUpperFront(meshes, wood, trim, brass)
        buildLowerFront(meshes, wood, trim, brass)
        PlayerPianoCasework.build(meshes)

        // Pilasters with capitals and bases at the case corners, carrying the candle sconces.
        for (side in listOf(-1f, 1f)) {
            val x = side * SCONCE_X
            box(wood, x - 0.025f, x + 0.025f, 0.80f, FRIEZE_TOP - 0.03f, GEAR_BAY_GLASS_Z + 0.008f, SCONCE_Z, 0.008f)
            box(trim, x - 0.034f, x + 0.034f, FRIEZE_TOP - 0.03f, FRIEZE_TOP, GEAR_BAY_GLASS_Z + 0.004f, SCONCE_Z + 0.008f, 0.004f)
            box(trim, x - 0.034f, x + 0.034f, 0.77f, 0.80f, GEAR_BAY_GLASS_Z + 0.004f, SCONCE_Z + 0.008f, 0.004f)
        }
        // Crown: cornice and a flat lid that carries the brass candelabra set.
        box(trim, -halfW - 0.01f, halfW + 0.01f, FRIEZE_TOP, FRIEZE_TOP + 0.02f, CASE_BACK_Z - 0.005f, FRAME_FRONT_Z + 0.014f, 0.004f)
        box(wood, -halfW - 0.025f, halfW + 0.025f, FRIEZE_TOP + 0.02f, CASE_HEIGHT, CASE_BACK_Z - 0.02f, FRAME_FRONT_Z + 0.03f, 0.009f)

        // Candle sconces on the pilasters.
        val ivory = meshes.of(SaloonMaterial.IVORY)
        for (flame in CANDLE_FLAMES) {
            val base = V3(flame.x, 1.0f, SCONCE_Z)
            brass.lathe(base, listOf(0.005f to 0f, 0.005f to 0.07f), segments = 12, rotation = Rot3.aboutX(90f))
            brass.lathe(
                base + V3(0f, -0.006f, 0.085f),
                listOf(0f to 0f, 0.028f to 0.004f, 0.032f to 0.010f, 0.012f to 0.010f, 0.012f to 0.018f),
                segments = 20,
                capTop = false,
            )
            ivory.lathe(base + V3(0f, 0.012f, 0.085f), listOf(0.0105f to 0f, 0.0105f to 0.105f, 0.008f to 0.112f), segments = 16)
        }

        // Keybed, cheek blocks, key slip and the red felt strip behind the keys.
        val felt = meshes.of(SaloonMaterial.FELT)
        // The trough clears the dipped front by 3 mm. A felted stop sits below the ivory tips.
        box(wood, -cheekInnerX, cheekInnerX, 0.684f, KEYBED_TOP, -0.03f, 0.165f, 0.002f)
        box(felt, -cheekInnerX, cheekInnerX, KEYBED_TOP, 0.703f, 0.134f, 0.15f, 0.0008f)
        box(wood, -cheekInnerX - 0.006f, cheekInnerX + 0.006f, 0.676f, 0.716f, 0.163f, 0.186f, 0.004f)
        for (side in listOf(-1f, 1f)) {
            val (x0, x1) = span(side, cheekInnerX, halfW)
            box(wood, x0, x1, 0.676f, 0.770f, -0.03f, 0.196f, 0.012f)
        }
        box(felt, -cheekInnerX, cheekInnerX, WHITE_TOP_Y - 0.004f, WHITE_TOP_Y + 0.006f, -0.006f, KEY_BACK_Z, 0.001f)

        // Plinth, the two brass pedals between the treadles, and turned front legs in the case's
        // own veneer (grain along the leg) and satin finish.
        val turned = meshes.of(SaloonMaterial.VENEER_TURNED)
        // Mortises in the plinth and the sill clear the treadle arms and their pitmans.
        // Rear and bottom rails remain continuous. Brass pillow blocks carry each hinge.
        val iron = meshes.of(SaloonMaterial.IRON)
        box(trim, -halfW, halfW, 0f, 0.028f, CASE_BACK_Z - 0.005f, 0.012f, 0.004f)
        box(trim, -halfW, halfW, 0.028f, 0.10f, CASE_BACK_Z - 0.005f, -0.215f, 0f)
        box(wood, -SIDE_INNER_X, SIDE_INNER_X, 0.10f, 0.12f, CASE_BACK_Z, -0.215f, 0f)
        val slot = 0.016f
        val pedal = PlayerPianoMechanism.TREADLE_HINGES.last().x
        for ((x0, x1) in listOf(-halfW to -pedal - slot, -pedal + slot to pedal - slot, pedal + slot to halfW)) {
            box(trim, x0, x1, 0.028f, 0.10f, -0.215f, 0.012f, 0.003f)
            box(wood, maxOf(x0, -SIDE_INNER_X), minOf(x1, SIDE_INNER_X), 0.10f, 0.12f, -0.215f, LOWER_GLASS_Z, 0f)
        }
        for (p in PlayerPianoMechanism.TREADLE_HINGES) {
            for (sign in listOf(-1f, 1f)) {
                val x = p.x + sign * 0.078f
                iron.roundedBox(V3(x, p.y, 0.012f), V3(0.018f, 0.052f, 0.018f), 0.002f, steps = 1)
                brass.lathe(V3(x - 0.008f, p.y, p.z), listOf(0.013f to 0f, 0.013f to 0.016f), 14, Rot3.aboutZ(-90f))
            }
        }
        box(brass, -0.10f, 0.10f, 0.035f, 0.085f, 0.012f, 0.015f, 0.002f)
        for (side in listOf(-1f, 1f)) {
            val origin = V3(side * 0.05f, 0.061f, 0.013f)
            val tilt = Rot3.aboutX(-7f)
            brass.roundedBox(origin + tilt.apply(V3(0f, 0f, 0.044f)), V3(0.014f, 0.011f, 0.088f), 0.0035f, rotation = tilt)
            brass.roundedBox(origin + tilt.apply(V3(0f, 0f, 0.092f)), V3(0.034f, 0.015f, 0.060f), 0.007f, steps = 3, rotation = tilt)
        }
        for (side in listOf(-1f, 1f)) {
            val x = side * (CASE_WIDTH / 2f - 0.096f)
            box(trim, x - 0.045f, x + 0.045f, 0f, 0.10f, 0.03f, 0.21f, 0.008f)
            turned.lathe(
                V3(x, 0.10f, 0.13f),
                listOf(
                    0.034f to 0f, 0.036f to 0.02f, 0.024f to 0.035f, 0.028f to 0.09f,
                    0.044f to 0.18f, 0.046f to 0.21f, 0.040f to 0.25f, 0.024f to 0.31f,
                    0.021f to 0.42f, 0.030f to 0.47f, 0.034f to 0.50f, 0.026f to 0.53f,
                    0.036f to 0.555f, 0.038f to 0.576f,
                ),
                segments = 28,
            )
        }
    }

    /** Fallboard rail, glazed upper door with brass mullions, and the frieze with its gauges. */
    private fun buildUpperFront(
        meshes: MeshSet,
        wood: MeshBuilder,
        trim: MeshBuilder,
        brass: MeshBuilder,
    ) {
        val glass = meshes.of(SaloonMaterial.GLASS)
        box(wood, -SIDE_INNER_X, SIDE_INNER_X, 0.757f, UPPER_GLASS_BOTTOM, -0.03f, FRAME_FRONT_Z, 0.004f)
        box(brass, -0.30f, 0.30f, 0.80f, 0.803f, FRAME_FRONT_Z, FRAME_FRONT_Z + 0.002f, 0f)
        for (side in listOf(-1f, 1f)) {
            val (x0, x1) = span(side, UPPER_GLASS_HALF_WIDTH, SIDE_INNER_X)
            box(wood, x0, x1, UPPER_GLASS_BOTTOM, UPPER_GLASS_TOP, -0.03f, FRAME_FRONT_Z, 0.004f)
        }
        // The glass itself, a brass bead around it and two slim mullions over the roll box edges.
        box(glass, -UPPER_GLASS_HALF_WIDTH, UPPER_GLASS_HALF_WIDTH, UPPER_GLASS_BOTTOM, UPPER_GLASS_TOP, GLASS_Z - 0.002f, GLASS_Z + 0.002f, 0f)
        bead(brass, UPPER_GLASS_HALF_WIDTH, UPPER_GLASS_BOTTOM, UPPER_GLASS_TOP, GLASS_Z + 0.002f)
        for (side in listOf(-1f, 1f)) {
            val x = side * MULLION_X
            box(brass, x - 0.005f, x + 0.005f, UPPER_GLASS_BOTTOM, UPPER_GLASS_TOP, GLASS_Z - 0.003f, GLASS_Z + 0.006f, 0.002f)
        }

        // Frieze: a mahogany band with a brass maker's plate.
        box(wood, -SIDE_INNER_X, SIDE_INNER_X, UPPER_GLASS_TOP, FRIEZE_TOP, -0.06f, FRAME_FRONT_Z, 0.004f)
        box(trim, -SIDE_INNER_X, SIDE_INNER_X, UPPER_GLASS_TOP, UPPER_GLASS_TOP + 0.008f, FRAME_FRONT_Z - 0.004f, FRAME_FRONT_Z + 0.004f, 0.002f)
        brass.roundedBox(V3(0f, 1.38f, FRAME_FRONT_Z + 0.003f), V3(0.30f, 0.05f, 0.006f), 0.004f, steps = 3)
        trim.roundedBox(V3(0f, 1.38f, FRAME_FRONT_Z + 0.0062f), V3(0.27f, 0.028f, 0.001f), 0.001f)
        for (side in listOf(-1f, 1f)) {
            brass.lathe(V3(side * 0.13f, 1.38f, FRAME_FRONT_Z + 0.006f), listOf(0.004f to 0f, 0.003f to 0.002f, 0f to 0.003f), 8, Rot3.aboutX(90f))
        }
    }

    /** Glazed lower door in front of the wind system. */
    private fun buildLowerFront(
        meshes: MeshSet,
        wood: MeshBuilder,
        trim: MeshBuilder,
        brass: MeshBuilder,
    ) {
        val glass = meshes.of(SaloonMaterial.GLASS)
        val frontZ = 0f
        val backZ = -0.03f
        box(wood, -SIDE_INNER_X, SIDE_INNER_X, 0.10f, LOWER_GLASS_BOTTOM, backZ, frontZ, 0.004f)
        box(wood, -SIDE_INNER_X, SIDE_INNER_X, LOWER_GLASS_TOP, 0.684f, backZ, frontZ, 0.004f)
        for (side in listOf(-1f, 1f)) {
            val (x0, x1) = span(side, LOWER_GLASS_HALF_WIDTH, SIDE_INNER_X)
            box(wood, x0, x1, LOWER_GLASS_BOTTOM, LOWER_GLASS_TOP, backZ, frontZ, 0.004f)
            // Brass hinges on the door stiles.
            for (y in listOf(0.22f, 0.56f)) {
                brass.lathe(V3(side * (LOWER_GLASS_HALF_WIDTH + 0.02f), y, frontZ + 0.004f), listOf(0.005f to 0f, 0.005f to 0.05f), 10)
            }
        }
        box(glass, -LOWER_GLASS_HALF_WIDTH, LOWER_GLASS_HALF_WIDTH, LOWER_GLASS_BOTTOM, LOWER_GLASS_TOP, LOWER_GLASS_Z - 0.002f, LOWER_GLASS_Z + 0.002f, 0f)
        bead(brass, LOWER_GLASS_HALF_WIDTH, LOWER_GLASS_BOTTOM, LOWER_GLASS_TOP, LOWER_GLASS_Z + 0.002f)
        trim.roundedBox(V3(0f, LOWER_GLASS_TOP + 0.02f, frontZ + 0.002f), V3(LOWER_GLASS_HALF_WIDTH * 2f, 0.006f, 0.004f), 0.002f)
    }

    /** A brass bezel with an ivory dial and tick marks; the needle is a moving part. */
    internal fun gauge(
        meshes: MeshSet,
        center: V3,
        radius: Float,
    ) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val face = meshes.of(SaloonMaterial.IVORY)
        val ink = meshes.of(SaloonMaterial.EBONY_TRIM)
        val red = meshes.of(SaloonMaterial.CHIP_RED)
        brass.lathe(
            center,
            listOf(radius to 0f, radius to 0.008f, radius * 0.92f to 0.011f, radius * 0.86f to 0.011f, radius * 0.86f to 0.006f),
            segments = 32,
            rotation = Rot3.aboutX(90f),
            capBottom = false,
            capTop = false,
        )
        face.lathe(center, listOf(radius * 0.86f to 0f, radius * 0.86f to 0.006f), segments = 32, rotation = Rot3.aboutX(90f))
        // 270° scale with 11 ticks, clockwise from lower left; the last ticks are the red zone.
        for (k in 0..10) {
            val r = Rot3.aboutZ(PlayerPianoMotion.gaugeDegrees(k / 10f) - 90f)
            val major = k % 5 == 0
            val length = if (major) radius * 0.22f else radius * 0.13f
            val target = if (k >= 8) red else ink
            target.roundedBox(
                center + V3(0f, 0f, 0.0065f) + r.apply(V3(0f, radius * 0.72f, 0f)),
                V3(if (major) 0.0022f else 0.0013f, length, 0.001f),
                0f,
                rotation = r,
            )
        }
    }

    private fun bead(
        brass: MeshBuilder,
        halfWidth: Float,
        bottom: Float,
        top: Float,
        z: Float,
    ) {
        val t = 0.006f
        box(brass, -halfWidth, halfWidth, bottom, bottom + t, z - 0.001f, z + 0.004f, 0.0015f)
        box(brass, -halfWidth, halfWidth, top - t, top, z - 0.001f, z + 0.004f, 0.0015f)
        for (side in listOf(-1f, 1f)) {
            val (x0, x1) = span(side, halfWidth - t, halfWidth)
            box(brass, x0, x1, bottom, top, z - 0.001f, z + 0.004f, 0.0015f)
        }
    }

    /** The [inner]..[outer] span on one side of the centre line, ordered low to high. */
    private fun span(
        side: Float,
        inner: Float,
        outer: Float,
    ): Pair<Float, Float> {
        val a = side * inner
        val b = side * outer
        return minOf(a, b) to maxOf(a, b)
    }

    private fun box(
        builder: MeshBuilder,
        x0: Float,
        x1: Float,
        y0: Float,
        y1: Float,
        z0: Float,
        z1: Float,
        radius: Float,
    ) {
        builder.roundedBox(
            V3((x0 + x1) / 2f, (y0 + y1) / 2f, (z0 + z1) / 2f),
            V3(x1 - x0, y1 - y0, z1 - z0),
            radius,
        )
    }
}
