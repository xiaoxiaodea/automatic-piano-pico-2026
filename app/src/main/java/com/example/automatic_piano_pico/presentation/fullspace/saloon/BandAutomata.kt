package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A ball of [radius] about [centre]: [rings] steps from pole to pole, [segments] around. */
internal fun bandBall(
    b: MeshBuilder,
    centre: V3,
    radius: Float,
    segments: Int,
    rings: Int,
) = b.lathe(
    centre + V3(0f, -radius, 0f),
    (0..rings).map { k ->
        val a = PI.toFloat() * k / rings
        radius * sin(a) to radius * (1f - cos(a))
    },
    segments,
)

/** Where a machine stands: its own frame (origin on the floor, +Z its front) set into the room. */
class MachinePlacement(
    val position: V3,
    val yawDegrees: Float,
) {
    val rotation: Rot3 = Rot3.aboutY(yawDegrees)

    fun place(p: V3): V3 = position + rotation.apply(p)
}

/**
 * A pneumatic striker in its machine's frame: an arm pivoted on a horizontal axle (along X) with a
 * ball head, and a crank lever on the same axle. A bellows (a pneumatic motor) mounted right under
 * the crank collapses when the note's valve opens and pulls the crank down through a short push
 * rod, which throws the head onto the instrument; a spring in the bellows lets it fall back.
 * Everything turns about X, so each striker, its rod and its bellows lie in one YZ plane.
 *
 * The head touches the instrument at [contact]; at rest it hangs [gap] off it, toward [away]. The
 * bellows' bottom board sits on [motorBase]; its moving board is [board] thick.
 */
class Striker(
    val name: String,
    val pivot: V3,
    contact: V3,
    away: V3,
    gap: Float,
    val motorBase: Float,
    val ballRadius: Float,
    val ball: SaloonMaterial,
    val arm: SaloonMaterial = SaloonMaterial.BRASS,
    val armRadius: Float = 0.004f,
    bellowsWidth: Float = 0.08f,
    val crankLength: Float = CRANK,
    val bellowsDepth: Float = BELLOWS_DEPTH,
    val board: Float = BOARD,
) {
    /** Darker than the maple striker crossing the lid. */
    val boardWood = SaloonMaterial.SPRUCE

    /** Head centre at the moment of the blow, relative to the pivot. */
    val contactHead: V3 = contact - pivot

    /** Turn about X (degrees) from rest to the blow. */
    val strikeDegrees: Float

    /** Head centre at rest, relative to the pivot. */
    val headRest: V3

    /** Where the push rod takes the crank, relative to the pivot; it drops as the arm strikes. */
    val crank: V3

    val bellows: BellowsSpec

    init {
        val turn = Math.toDegrees((gap / contactHead.length()).toDouble()).toFloat()
        // A small turn +a about X moves the head along (−z, y) in (y, z): rest is the side of
        // the contact that lies toward [away].
        val towardAway = -contactHead.z * away.y + contactHead.y * away.z
        val sign = if (towardAway > 0f) 1f else -1f
        headRest = Rot3.aboutX(sign * turn).apply(contactHead)
        strikeDegrees = -sign * turn
        // A crank pointing along +Z drops under a positive turn, along −Z under a negative one.
        crank = V3(0f, 0f, if (strikeDegrees > 0f) crankLength else -crankLength)
        val drop = crankLength * sin(Math.toRadians(abs(strikeDegrees).toDouble())).toFloat()
        val open = CLOSED_DEGREES + Math.toDegrees(asin((drop / bellowsDepth).toDouble())).toFloat()
        bellows = BellowsSpec(V3(pivot.x, motorBase + BOTTOM_BOARD, pivot.z + crank.z - bellowsDepth), bellowsWidth, bellowsDepth, CLOSED_DEGREES, open)
    }

    /** Head centre at strike fraction [f] (0 rest, 1 on the instrument), relative to the pivot. */
    fun head(f: Float): V3 = Rot3.aboutX(strikeDegrees * f).apply(headRest)

    fun crankAt(f: Float): V3 = pivot + Rot3.aboutX(strikeDegrees * f).apply(crank)

    /** Bellows opening: wide open at rest, collapsed on the blow. */
    fun bellowsDegrees(f: Float): Float = bellows.maxDegrees + (bellows.minDegrees - bellows.maxDegrees) * f

    /** Where the moving board's mesh is placed: its hinge line, at the board's mid-thickness. */
    val boardOrigin: V3
        get() = bellows.hinge + V3(0f, board / 2f, 0f)

    /** The top of the bellows board's front edge, where the push rod is pinned. */
    fun lidTip(degrees: Float): V3 = boardOrigin + PlayerPianoMechanism.rotateX(V3(0f, board / 2f, bellowsDepth), -degrees)

    /** The push rod's length at rest; it stays within a millimetre or so through the blow. */
    val rodLength: Float
        get() = (crankAt(0f) - lidTip(bellowsDegrees(0f))).length()

    companion object {
        const val CRANK = 0.08f
        const val BELLOWS_DEPTH = 0.11f
        const val CLOSED_DEGREES = 3f
        const val BOARD = 0.014f
        const val BOTTOM_BOARD = 0.014f
    }
}

/**
 * The mechanical drum kit, the left wing of the orchestrion (concept:
 * `docs/concept/round4/v4_drum_machine.png`): an iron frame carrying a deck, a calfskin bass drum
 * standing on a cradle, a snare on its stand, a cymbal on a tall stand, a woodblock on a post and
 * a triangle on a gooseneck. Every instrument has its own striker, bellows and push rod on the
 * deck; a valve chest under the deck takes the wind trunk and the tracker tubes from the left drive
 * standard ([MachineDrives.DRUMS], [BandCouplingDesign]), which stands between the kit and the piano.
 * In its own frame: origin on the floor, +X to its right, +Z toward the guest.
 */
object DrumMachineDesign {
    /**
     * Right beside the left drive standard, its right end (triangle, woodblock) a few centimetres
     * off the standard's bed, turned 25 degrees toward the guest: from the guest the piano, the
     * standard and the kit read as one machine, the bass drum's head toward the guest.
     */
    val PLACEMENT = MachinePlacement(V3(-2.11f, 0f, -1.19f), 25f)

    const val DECK_TOP = 0.43f
    const val DECK_X0 = -0.64f
    const val DECK_X1 = 0.84f
    const val DECK_Z0 = -0.44f
    const val DECK_Z1 = 0.28f

    val BASS_DRUM = V3(-0.34f, 0.78f, -0.06f)
    const val BASS_RADIUS = 0.26f
    const val BASS_DEPTH = 0.22f
    val SNARE = V3(0.13f, 0.84f, -0.04f)
    const val SNARE_RADIUS = 0.15f
    const val SNARE_DEPTH = 0.12f
    const val SNARE_TILT = 12f
    val CYMBAL = V3(0.38f, 1.32f, -0.16f)
    const val CYMBAL_RADIUS = 0.19f
    const val CYMBAL_TILT = 10f
    val WOODBLOCK = V3(0.58f, 0.93f, -0.04f)
    val WOODBLOCK_SIZE = V3(0.18f, 0.06f, 0.07f)
    val TRIANGLE_HOOK = V3(0.76f, 1.36f, -0.08f)
    const val TRIANGLE_SIDE = 0.18f

    val VALVE_CHEST = V3(0.08f, 0.10f, -0.06f)
    val VALVE_CHEST_SIZE = V3(0.40f, 0.14f, 0.18f)

    /** How far below its axle each striker's pneumatic motor hangs (never below the deck). */
    const val MOTOR_DROP = 0.13f

    private fun motorBase(pivotY: Float) = if (pivotY - MOTOR_DROP > DECK_TOP + VALVE_BOX + 0.01f) pivotY - MOTOR_DROP else DECK_TOP

    /** A raised motor stands on a wooden valve box this tall, the hose entering its side. */
    const val VALVE_BOX = 0.05f

    /** Whether [s]'s motor hangs on its post (with a valve box) rather than standing on the deck. */
    fun raised(s: Striker): Boolean = s.motorBase > DECK_TOP + VALVE_BOX + 0.01f

    /** Which side of its motor a striker's post stands: the left snare stick's on the outside. */
    fun postSide(s: Striker): Float = if (s.name == "snare_stick_0") -1f else 1f

    /** The iron post carrying a striker's axle, beside its motor. */
    fun postX(s: Striker): Float = s.pivot.x + postSide(s) * (s.bellows.width / 2f + 0.016f)

    private val snareTilt = Rot3.aboutX(SNARE_TILT)
    private val cymbalTilt = Rot3.aboutX(CYMBAL_TILT)

    /** Lowest point of the triangle's bottom bar, below its hook. */
    val TRIANGLE_BOTTOM_Y = TRIANGLE_HOOK.y - 0.04f - TRIANGLE_SIDE * 0.866f

    val BASS = Striker("bass_beater", V3(BASS_DRUM.x, 0.54f, 0.19f), V3(BASS_DRUM.x, BASS_DRUM.y, BASS_DRUM.z + BASS_DEPTH / 2f + 0.003f + 0.04f), V3(0f, 0f, 1f), 0.04f, motorBase(0.54f), 0.04f, SaloonMaterial.FELT_WHITE, armRadius = 0.005f)
    val STICKS: List<Striker> =
        listOf(-1f, 1f).mapIndexed { i, side ->
            val pivot = V3(SNARE.x + side * 0.05f, 1.04f, -0.38f)
            val contact = SNARE + snareTilt.apply(V3(side * 0.035f, SNARE_DEPTH / 2f + 0.002f + 0.008f, 0.03f))
            Striker("snare_stick_$i", pivot, contact, snareTilt.apply(V3(0f, 1f, 0f)), 0.035f, motorBase(pivot.y), 0.008f, SaloonMaterial.MAPLE, SaloonMaterial.MAPLE, 0.0045f, bellowsWidth = 0.07f, crankLength = 0.12f)
        }
    val CYMBAL_BEATER =
        Striker(
            "cymbal_beater",
            V3(CYMBAL.x, 1.0f, 0.08f),
            CYMBAL + cymbalTilt.apply(V3(0f, -0.0225f, 0.12f)),
            cymbalTilt.apply(V3(0f, -1f, 0f)),
            0.03f,
            motorBase(1.0f),
            0.022f,
            SaloonMaterial.FELT,
        )
    val WOODBLOCK_MALLET =
        Striker(
            "woodblock_mallet",
            V3(WOODBLOCK.x, 1.06f, -0.26f),
            V3(WOODBLOCK.x, WOODBLOCK.y + WOODBLOCK_SIZE.y / 2f + 0.002f + 0.018f, WOODBLOCK.z),
            V3(0f, 1f, 0f),
            0.035f,
            motorBase(1.06f),
            0.018f,
            SaloonMaterial.ROSEWOOD_BAR,
            SaloonMaterial.MAPLE,
        )
    val TRIANGLE_BEATER =
        Striker(
            "triangle_beater",
            V3(TRIANGLE_HOOK.x, 0.98f, 0.12f),
            V3(TRIANGLE_HOOK.x, TRIANGLE_BOTTOM_Y, TRIANGLE_HOOK.z + 0.004f + 0.006f),
            V3(0f, 0f, 1f),
            0.03f,
            motorBase(0.98f),
            0.006f,
            SaloonMaterial.STEEL,
            SaloonMaterial.STEEL,
            0.003f,
            bellowsWidth = 0.07f,
        )

    val STRIKERS: List<Striker> = listOf(BASS) + STICKS + listOf(CYMBAL_BEATER, WOODBLOCK_MALLET, TRIANGLE_BEATER)

    /** Where the wind trunk from the piano meets the valve chest's inlet, on its right face (machine frame). */
    val WIND_INLET = VALVE_CHEST + V3(VALVE_CHEST_SIZE.x / 2f + 0.025f, -0.025f, 0f)

    /** Where the tracker tubes from the drive's comb enter the valve chest's right face, back to front. */
    val TRACKER_ENTRIES: List<V3> =
        (0 until TRACKERS).map { VALVE_CHEST + V3(VALVE_CHEST_SIZE.x / 2f, 0.03f, 0.042f + it * BandCouplingDesign.TUBE_SPACING) }

    /** Static parts in the machine's frame. */
    fun build(meshes: MeshSet) {
        val iron = meshes.of(SaloonMaterial.IRON)
        MusicBarrel.buildStand(meshes)
        // Deck, valve chest and boxes in the piano case's dark old veneer, grain along each board.
        val dark = meshes.of(SaloonMaterial.VENEER)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val rubber = meshes.of(SaloonMaterial.RUBBER)
        val maple = meshes.of(SaloonMaterial.MAPLE)
        // Iron frame: four legs with feet, top and bottom rails, the deck on top.
        val lx = listOf(DECK_X0 + 0.03f, DECK_X1 - 0.03f)
        val lz = listOf(DECK_Z0 + 0.03f, DECK_Z1 - 0.03f)
        for (x in lx) for (z in lz) {
            iron.roundedBox(V3(x, (DECK_TOP - 0.03f) / 2f, z), V3(0.032f, DECK_TOP - 0.03f, 0.032f), 0.005f)
            iron.roundedBox(V3(x, 0.012f, z), V3(0.07f, 0.024f, 0.07f), 0.006f)
        }
        for (y in listOf(0.12f, DECK_TOP - 0.05f)) {
            for (z in lz) iron.roundedBox(V3((lx[0] + lx[1]) / 2f, y, z), V3(lx[1] - lx[0], 0.025f, 0.02f), 0.004f, grain = GrainAxis.X)
            for (x in lx) iron.roundedBox(V3(x, y, (lz[0] + lz[1]) / 2f), V3(0.02f, 0.025f, lz[1] - lz[0]), 0.004f, grain = GrainAxis.Z)
        }
        dark.roundedBox(V3((DECK_X0 + DECK_X1) / 2f, DECK_TOP - 0.015f, (DECK_Z0 + DECK_Z1) / 2f), V3(DECK_X1 - DECK_X0, 0.03f, DECK_Z1 - DECK_Z0), 0.006f, grain = GrainAxis.X)
        // Valve chest under the deck, a hose up to every bellows.
        dark.roundedBox(VALVE_CHEST, VALVE_CHEST_SIZE, 0.008f, grain = GrainAxis.X)
        brass.roundedBox(VALVE_CHEST + V3(0f, VALVE_CHEST_SIZE.y / 2f + 0.003f, 0f), V3(VALVE_CHEST_SIZE.x - 0.04f, 0.006f, VALVE_CHEST_SIZE.z - 0.04f), 0.002f)
        brass.lathe(WIND_INLET + V3(-0.025f, 0f, 0f), listOf(0.016f to 0f, 0.016f to 0.025f), 12, Rot3.aboutZ(-90f))
        // A brass plate where the tracker tubes enter the chest.
        val tubes = TRACKER_ENTRIES
        brass.roundedBox(V3(VALVE_CHEST.x + VALVE_CHEST_SIZE.x / 2f + 0.002f, tubes.first().y, (tubes.first().z + tubes.last().z) / 2f), V3(0.004f, 0.022f, tubes.last().z - tubes.first().z + 0.02f), 0.0015f)
        // Each striker's pneumatic motor: the bellows' bottom board on an iron shelf off its post
        // (or on the deck), the post up to a bearing block, the axle through the arm's hub with a
        // collar, and a vacuum hose from the valve chest under the deck up the post into the motor.
        STRIKERS.forEachIndexed { i, s ->
            val b = s.bellows
            val px = postX(s)
            val side = postSide(s)
            val z0 = b.hinge.z
            val z1 = b.hinge.z + b.depth
            dark.roundedBox(b.hinge + V3(0f, -Striker.BOTTOM_BOARD / 2f, b.depth / 2f), V3(b.width + 0.01f, Striker.BOTTOM_BOARD, b.depth + 0.01f), 0.003f)
            if (raised(s)) {
                // The valve box: the note's valve sits in it, under the bellows.
                dark.roundedBox(V3(s.pivot.x, s.motorBase - VALVE_BOX / 2f, (z0 + z1) / 2f), V3(b.width + 0.012f, VALVE_BOX, b.depth + 0.012f), 0.005f)
                brass.roundedBox(V3(s.pivot.x, s.motorBase - VALVE_BOX / 2f, z1 + 0.008f), V3(b.width * 0.6f, VALVE_BOX * 0.5f, 0.004f), 0.0015f)
                val y = s.motorBase - VALVE_BOX - 0.004f
                val x0 = minOf(s.pivot.x - side * (b.width / 2f + 0.006f), px + side * 0.009f)
                val x1 = maxOf(s.pivot.x - side * (b.width / 2f + 0.006f), px + side * 0.009f)
                iron.roundedBox(V3((x0 + x1) / 2f, y, (z0 + z1) / 2f), V3(x1 - x0, 0.008f, b.depth + 0.012f), 0.002f)
                if (s.pivot.z < z0 || s.pivot.z > z1) {
                    val a = minOf(s.pivot.z, z0)
                    val c = maxOf(s.pivot.z, z1)
                    iron.roundedBox(V3(px, y, (a + c) / 2f), V3(0.018f, 0.008f, c - a), 0.002f)
                }
                // A diagonal brace from the post up under the shelf.
                PlayerPianoMechanism.tube(iron, V3(px, y - 0.09f, s.pivot.z), V3(px - side * 0.004f, y - 0.004f, (z0 + z1) / 2f), 0.004f, 6)
            }
            iron.roundedBox(V3(px, (DECK_TOP + s.pivot.y) / 2f + 0.01f, s.pivot.z), V3(0.018f, s.pivot.y - DECK_TOP + 0.04f, 0.024f), 0.004f)
            brass.roundedBox(V3(px, s.pivot.y, s.pivot.z), V3(0.03f, 0.03f, 0.034f), 0.006f)
            val axleFrom = minOf(s.pivot.x - side * 0.018f, px)
            val axleTo = maxOf(s.pivot.x - side * 0.018f, px)
            steel.lathe(V3(axleFrom, s.pivot.y, s.pivot.z), listOf(0.0045f to 0f, 0.0045f to axleTo - axleFrom), 8, Rot3.aboutZ(-90f))
            brass.lathe(V3(s.pivot.x - side * 0.02f - 0.004f, s.pivot.y, s.pivot.z), listOf(0.008f to 0f, 0.008f to 0.008f), 10, Rot3.aboutZ(-90f))
            val from = VALVE_CHEST + V3(-VALVE_CHEST_SIZE.x / 2f + 0.04f + i * (VALVE_CHEST_SIZE.x - 0.08f) / (STRIKERS.size - 1), VALVE_CHEST_SIZE.y / 2f, 0f)
            brass.lathe(from, listOf(0.006f to 0f, 0.006f to 0.012f), 8)
            val hx = px + side * 0.02f
            val hz = s.pivot.z + 0.016f
            val under = DECK_TOP - 0.065f
            // Up the post and into the side of the valve box (or, on the deck, under the bellows).
            val inlet = if (raised(s)) V3(s.pivot.x + side * (b.width / 2f + 0.006f), s.motorBase - VALVE_BOX / 2f, (z0 + z1) / 2f) else V3(s.pivot.x, s.motorBase - 0.02f, (z0 + z1) / 2f)
            val path =
                listOf(
                    from + V3(0f, 0.01f, 0f),
                    V3(from.x, under, from.z),
                    V3(hx, under, hz),
                    V3(hx, inlet.y, hz),
                    inlet,
                )
            if (raised(s)) brass.lathe(inlet, listOf(0.008f to 0f, 0.008f to 0.012f), 10, Rot3.aboutZ(-side * 90f))
            path.zipWithNext { a, c -> PlayerPianoMechanism.tube(rubber, a, c, 0.0055f, 8) }
            for (p in path.subList(1, path.size - 1)) rubber.lathe(p + V3(0f, -0.0065f, 0f), listOf(0f to 0f, 0.0065f to 0.0065f, 0f to 0.013f), 8)
        }
        buildBassDrum(meshes)
        buildSnare(meshes)
        buildCymbalStand(iron, brass)
        buildWoodblock(dark, maple)
        buildTriangleStand(iron)
    }

    /** Lead tubes from the drive's comb to the valve chest. */
    const val TRACKERS = 4

    private fun buildBassDrum(meshes: MeshSet) {
        val shell = meshes.of(SaloonMaterial.MAHOGANY)
        val head = meshes.of(SaloonMaterial.PARCHMENT)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val iron = meshes.of(SaloonMaterial.IRON)
        val c = BASS_DRUM
        val alongZ = Rot3.aboutX(90f)
        val back = c + V3(0f, 0f, -BASS_DEPTH / 2f)
        shell.lathe(back, listOf(BASS_RADIUS to 0f, BASS_RADIUS to BASS_DEPTH), 48, alongZ, capBottom = false, capTop = false)
        drumHead(head, back + V3(0f, 0f, -0.001f), BASS_RADIUS - 0.004f, Rot3.IDENTITY, -1f)
        drumHead(head, back + V3(0f, 0f, BASS_DEPTH + 0.002f), BASS_RADIUS - 0.004f, Rot3.IDENTITY, 1f)
        // Wooden hoops with brass counter-hoops and twelve tension rods.
        for (z in listOf(-0.012f, BASS_DEPTH - 0.018f)) {
            shell.lathe(back + V3(0f, 0f, z), listOf(BASS_RADIUS + 0.01f to 0f, BASS_RADIUS + 0.01f to 0.03f), 48, alongZ, capBottom = false, capTop = false)
            brass.lathe(back + V3(0f, 0f, z + 0.012f), listOf(BASS_RADIUS + 0.013f to 0f, BASS_RADIUS + 0.013f to 0.006f), 48, alongZ, capBottom = false, capTop = false)
        }
        for (k in 0 until 12) {
            val a = 2f * PI.toFloat() * k / 12
            val p = V3((BASS_RADIUS + 0.022f) * cos(a), (BASS_RADIUS + 0.022f) * sin(a), 0f)
            PlayerPianoMechanism.tube(steel, c + p + V3(0f, 0f, -BASS_DEPTH / 2f - 0.01f), c + p + V3(0f, 0f, BASS_DEPTH / 2f + 0.01f), 0.003f, 6)
        }
        // Cradle: two iron saddles from the deck up to the shell.
        val saddleY = c.y - kotlin.math.sqrt(BASS_RADIUS * BASS_RADIUS - 0.16f * 0.16f)
        for (side in listOf(-1f, 1f)) {
            iron.roundedBox(V3(c.x + side * 0.16f, (DECK_TOP + saddleY) / 2f, c.z), V3(0.025f, saddleY - DECK_TOP, BASS_DEPTH * 0.8f), 0.005f)
        }
    }

    private fun buildSnare(meshes: MeshSet) {
        val shell = meshes.of(SaloonMaterial.MAHOGANY)
        val head = meshes.of(SaloonMaterial.PARCHMENT)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val iron = meshes.of(SaloonMaterial.IRON)
        val t = snareTilt
        val c = SNARE
        shell.lathe(c + t.apply(V3(0f, -SNARE_DEPTH / 2f, 0f)), listOf(SNARE_RADIUS to 0f, SNARE_RADIUS to SNARE_DEPTH), 40, t, capBottom = false, capTop = false)
        // The heads lie across the shell's axis (its Y): the disc's own Z turned onto it.
        val across = t * Rot3.aboutX(-90f)
        drumHead(head, c + t.apply(V3(0f, -SNARE_DEPTH / 2f - 0.001f, 0f)), SNARE_RADIUS - 0.003f, across, -1f)
        drumHead(head, c + t.apply(V3(0f, SNARE_DEPTH / 2f + 0.001f, 0f)), SNARE_RADIUS - 0.003f, across, 1f)
        for (y in listOf(-SNARE_DEPTH / 2f - 0.008f, SNARE_DEPTH / 2f - 0.01f)) {
            brass.lathe(c + t.apply(V3(0f, y, 0f)), listOf(SNARE_RADIUS + 0.006f to 0f, SNARE_RADIUS + 0.006f to 0.018f), 40, t, capBottom = false, capTop = false)
        }
        for (k in 0 until 8) {
            val a = 2f * PI.toFloat() * k / 8
            val p = V3((SNARE_RADIUS + 0.012f) * cos(a), 0f, (SNARE_RADIUS + 0.012f) * sin(a))
            PlayerPianoMechanism.tube(steel, c + t.apply(p + V3(0f, -SNARE_DEPTH / 2f, 0f)), c + t.apply(p + V3(0f, SNARE_DEPTH / 2f, 0f)), 0.0022f, 5)
        }
        // Stand: a post from the deck and a three-armed basket under the shell.
        val bottom = c + t.apply(V3(0f, -SNARE_DEPTH / 2f - 0.01f, 0f))
        iron.roundedBox(V3(c.x, (DECK_TOP + bottom.y) / 2f, bottom.z), V3(0.02f, bottom.y - DECK_TOP, 0.02f), 0.004f)
        for (k in 0 until 3) {
            val a = 2f * PI.toFloat() * k / 3 + 0.4f
            val rim = c + t.apply(V3(SNARE_RADIUS * 0.9f * cos(a), -SNARE_DEPTH / 2f - 0.01f, SNARE_RADIUS * 0.9f * sin(a)))
            PlayerPianoMechanism.tube(iron, V3(c.x, bottom.y - 0.05f, bottom.z), rim, 0.004f, 6)
        }
    }

    /**
     * A calfskin head: a disc of [radius] in the XY plane of [rotation] about [centre], facing
     * its local +Z when [outward] is 1 and −Z when it is −1, with the painted hide spread once
     * across it (the hide's centre on the head's centre), so every head shows its beater-worn
     * centre and darker collar. Rings of quads; a pinhole at the centre is far below a pixel.
     */
    private fun drumHead(
        b: MeshBuilder,
        centre: V3,
        radius: Float,
        rotation: Rot3,
        outward: Float,
    ) {
        val rings = floatArrayOf(0.002f, 0.14f, 0.32f, 0.52f, 0.7f, 0.84f, 0.93f, 1f)
        val n = 48
        fun at(p: Pair<Float, Float>) = centre + rotation.apply(V3(p.first * radius * cos(p.second), p.first * radius * sin(p.second), 0f))
        fun uv(p: Pair<Float, Float>) = listOf(0.5f + outward * 0.5f * p.first * cos(p.second), 0.5f + 0.5f * p.first * sin(p.second))
        for (i in 0 until rings.size - 1) {
            for (k in 0 until n) {
                val a0 = 2f * PI.toFloat() * k / n
                val a1 = 2f * PI.toFloat() * (k + 1) / n
                val r0 = rings[i]
                val r1 = rings[i + 1]
                // Counter-clockwise seen from the side the head faces.
                val quad = if (outward > 0f) listOf(r0 to a0, r1 to a0, r1 to a1, r0 to a1) else listOf(r0 to a0, r0 to a1, r1 to a1, r1 to a0)
                b.quadUv(at(quad[0]), at(quad[1]), at(quad[2]), at(quad[3]), quad.flatMap(::uv).toFloatArray())
            }
        }
    }

    private fun buildCymbalStand(
        iron: MeshBuilder,
        brass: MeshBuilder,
    ) {
        val c = CYMBAL
        iron.roundedBox(V3(c.x, (DECK_TOP + c.y - 0.02f) / 2f, c.z), V3(0.018f, c.y - 0.02f - DECK_TOP, 0.018f), 0.004f)
        brass.lathe(V3(c.x, c.y - 0.03f, c.z), listOf(0.012f to 0f, 0.012f to 0.012f), 10)
    }

    private fun buildWoodblock(
        dark: MeshBuilder,
        maple: MeshBuilder,
    ) {
        val w = WOODBLOCK
        dark.roundedBox(V3(w.x, (DECK_TOP + w.y - WOODBLOCK_SIZE.y / 2f) / 2f, w.z), V3(0.04f, w.y - WOODBLOCK_SIZE.y / 2f - DECK_TOP, 0.04f), 0.006f)
        maple.roundedBox(w, WOODBLOCK_SIZE, 0.012f, steps = 3, grain = GrainAxis.X)
    }

    private fun buildTriangleStand(iron: MeshBuilder) {
        val h = TRIANGLE_HOOK
        val base = V3(0.80f, DECK_TOP, -0.30f)
        val top = V3(base.x, 1.48f, base.z)
        iron.roundedBox(V3(base.x, (base.y + top.y) / 2f, base.z), V3(0.018f, top.y - base.y, 0.018f), 0.004f)
        PlayerPianoMechanism.tube(iron, top, V3(h.x, top.y, h.z), 0.006f, 8)
        PlayerPianoMechanism.tube(iron, V3(h.x, top.y, h.z), h + V3(0f, 0.01f, 0f), 0.0025f, 6)
    }

    // ---- Moving parts, built about their own origin -------------------------------------------

    /** A striker's arm from the pivot to its head, its crank lever and the hub on the axle. */
    fun arm(s: Striker): MeshBuilder =
        MeshBuilder().apply {
            PlayerPianoMechanism.tube(this, V3.ZERO, s.headRest, s.armRadius, 8)
            PlayerPianoMechanism.tube(this, V3.ZERO, s.crank, 0.0045f, 8)
            lathe(V3(-0.012f, 0f, 0f), listOf(0.011f to 0f, 0.011f to 0.024f), 14, Rot3.aboutZ(-90f))
        }

    /** A striker's ball head about its own centre, fine enough to read round at arm's length. */
    fun ballHead(radius: Float): MeshBuilder = MeshBuilder().apply { bandBall(this, V3.ZERO, radius, 28, 14) }

    /** The cymbal dish centred on its bell, facing +Y (the stand's tilt is applied at runtime). */
    fun cymbal(): MeshBuilder =
        MeshBuilder().apply {
            lathe(V3.ZERO, listOf(0f to 0.022f, 0.025f to 0.02f, 0.035f to 0.008f, CYMBAL_RADIUS to 0f, CYMBAL_RADIUS - 0.002f to -0.003f, 0f to 0.004f), 48)
        }

    /** An open triangle of steel rod hanging from its top corner (the origin), in the XY plane. */
    fun triangle(): MeshBuilder =
        MeshBuilder().apply {
            val s = TRIANGLE_SIDE
            val h = s * 0.866f
            val top = V3(0f, -0.04f, 0f)
            val left = top + V3(-s / 2f, -h, 0f)
            val right = top + V3(s / 2f, -h, 0f)
            PlayerPianoMechanism.tube(this, top + V3(-0.006f, -0.01f, 0f), left, 0.004f, 8)
            PlayerPianoMechanism.tube(this, left, right + V3(-0.012f, 0f, 0f), 0.004f, 8)
            PlayerPianoMechanism.tube(this, right, top + V3(0.006f, -0.01f, 0f), 0.004f, 8)
            PlayerPianoMechanism.tube(this, V3.ZERO, top, 0.0012f, 5)
        }
}

/**
 * The xylophone automaton, the right wing of the orchestrion: 44 rosewood bars (F4–C8, the
 * xylophone part of the band) laid out like a keyboard, naturals in front and the raised
 * accidentals behind, on felt-topped rails over a row of brass resonator tubes, on a frame with
 * turned legs. Each bar has its own small mallet hinged on a rail, the naturals' from the front
 * rail, the accidentals' from the back, each lifted by a pneumatic hanging under its hinge. A valve
 * chest under the frame takes the wind trunk and the tracker tubes from the right drive standard
 * ([MachineDrives.XYLOPHONE]). In its own frame, like the drums.
 */
object XylophoneAutomatonDesign {
    /**
     * Right beside the right drive standard, its bass end toward the piano, turned 25 degrees
     * toward the guest so the bars and mallets face them.
     */
    val PLACEMENT = MachinePlacement(V3(1.85f, 0f, -1.27f), -25f)

    const val FIRST_MIDI = 65
    const val LAST_MIDI = 108
    const val BARS = LAST_MIDI - FIRST_MIDI + 1
    const val PITCH = 0.036f
    const val NATURAL_Z = 0.10f
    const val ACCIDENTAL_Z = -0.20f
    const val NATURAL_TOP = 0.84f
    const val ACCIDENTAL_TOP = 0.86f
    const val BAR_THICKNESS = 0.022f
    const val MALLET_RADIUS = 0.011f
    const val MALLET_GAP = 0.025f
    val FRONT_RAIL = V3(0f, 0.96f, 0.36f)
    val BACK_RAIL = V3(0f, 0.98f, -0.46f)
    const val FRAME_TOP = 0.78f
    const val HALF_WIDTH = 0.52f

    fun isAccidental(midi: Int): Boolean = PianoKeyboardGeometry.isBlack(midi)

    private val naturals = (FIRST_MIDI..LAST_MIDI).filter { !isAccidental(it) }

    /** Centre of [midi]'s bar along the frame: naturals evenly spaced, accidentals between. */
    fun barX(midi: Int): Float {
        if (!isAccidental(midi)) return -PITCH * (naturals.size - 1) / 2f + naturals.indexOf(midi) * PITCH
        return (barX(midi - 1) + barX(midi + 1)) / 2f
    }

    fun barZ(midi: Int) = if (isAccidental(midi)) ACCIDENTAL_Z else NATURAL_Z

    fun barTop(midi: Int) = if (isAccidental(midi)) ACCIDENTAL_TOP else NATURAL_TOP

    /** Bars shorten from 0.28 m at F4 to 0.15 m at C8. */
    fun barLength(midi: Int): Float = 0.28f - 0.13f * (midi - FIRST_MIDI) / (LAST_MIDI - FIRST_MIDI)

    fun barWidth(midi: Int) = if (isAccidental(midi)) 0.029f else 0.031f

    /** Quarter-wave resonator under each bar, tuned to its note, at least 3 cm. */
    fun resonatorLength(midi: Int): Float {
        val hz = 440.0 * Math.pow(2.0, (midi - 69) / 12.0)
        return (343.0 / (4.0 * hz)).toFloat().coerceAtLeast(0.03f)
    }

    fun malletPivot(midi: Int): V3 {
        val rail = if (isAccidental(midi)) BACK_RAIL else FRONT_RAIL
        return V3(barX(midi), rail.y, rail.z)
    }

    /** A mallet for the natural or accidental row; all of a row share one shape. */
    val NATURAL_MALLET = mallet(false)
    val ACCIDENTAL_MALLET = mallet(true)

    fun striker(midi: Int): Striker = if (isAccidental(midi)) ACCIDENTAL_MALLET else NATURAL_MALLET

    private fun mallet(accidental: Boolean): Striker {
        val midi = if (accidental) FIRST_MIDI + 1 else FIRST_MIDI
        val pivot = V3(0f, malletPivot(midi).y, malletPivot(midi).z)
        val contact = V3(0f, barTop(midi) + MALLET_RADIUS, barZ(midi))
        return Striker(
            if (accidental) "accidental_mallet" else "natural_mallet",
            pivot,
            contact,
            V3(0f, 1f, 0f),
            MALLET_GAP,
            motorBase = pivot.y - MOTOR_DROP,
            ballRadius = MALLET_RADIUS,
            ball = SaloonMaterial.EBONY_TRIM,
            arm = SaloonMaterial.MAPLE,
            armRadius = 0.0025f,
            bellowsWidth = if (accidental) 0.024f else 0.026f,
            crankLength = 0.05f,
            bellowsDepth = 0.05f,
            board = 0.006f,
        )
    }

    /** Each mallet's pneumatic hangs this far below its hinge, on the row's wind chest. */
    const val MOTOR_DROP = 0.085f

    /** The wind chest under a row's pneumatics: (x0, x1, y0, y1, z0, z1) in the machine frame. */
    fun windChest(accidental: Boolean): FloatArray {
        val s = if (accidental) ACCIDENTAL_MALLET else NATURAL_MALLET
        val b = s.bellows
        return floatArrayOf(-HALF_WIDTH + 0.01f, HALF_WIDTH - 0.01f, s.motorBase - 0.03f, b.hinge.y, b.hinge.z - 0.006f, b.hinge.z + b.depth + 0.006f)
    }

    /** A shelf on the frame's treble end carrying a chimney oil lamp over the bars (machine frame). */
    val LAMP_SHELF = V3(HALF_WIDTH + 0.09f, FRAME_TOP, 0.02f)

    /** Where the lamp stands, in the room. */
    val LAMP: V3
        get() = PLACEMENT.place(LAMP_SHELF + V3(0f, 0.012f, 0f))

    /** Valve chest on the floor under the frame, below the lower stretcher. */
    val VALVE_CHEST = V3(0f, 0.09f, -0.05f)
    val VALVE_CHEST_SIZE = V3(0.5f, 0.10f, 0.2f)

    /** Where the wind trunk from the piano meets the valve chest's inlet, on its bass end (machine frame). */
    val WIND_INLET = VALVE_CHEST + V3(-VALVE_CHEST_SIZE.x / 2f - 0.025f, -0.015f, -0.04f)

    /** Where the tracker tubes from the drive's comb enter the valve chest's bass end, back to front. */
    val TRACKER_ENTRIES: List<V3> =
        (0 until DrumMachineDesign.TRACKERS).map { VALVE_CHEST + V3(-VALVE_CHEST_SIZE.x / 2f, 0.025f, 0.05f + it * BandCouplingDesign.TUBE_SPACING) }

    fun build(meshes: MeshSet) {
        val bars = meshes.of(SaloonMaterial.ROSEWOOD_BAR)
        val felt = meshes.of(SaloonMaterial.FELT)
        val dark = meshes.of(SaloonMaterial.DARK_WOOD)
        val wood = meshes.of(SaloonMaterial.MAHOGANY)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val cloth = meshes.of(SaloonMaterial.LEATHER)
        val rubber = meshes.of(SaloonMaterial.RUBBER)
        for (midi in FIRST_MIDI..LAST_MIDI) {
            val x = barX(midi)
            val l = barLength(midi)
            bars.roundedBox(V3(x, barTop(midi) - BAR_THICKNESS / 2f, barZ(midi)), V3(barWidth(midi), BAR_THICKNESS, l), 0.004f, grain = GrainAxis.Z)
            val tube = resonatorLength(midi)
            val top = barTop(midi) - BAR_THICKNESS - 0.03f
            brass.lathe(V3(x, top - tube, barZ(midi)), listOf(0.0125f to 0f, 0.0125f to tube), 12, capBottom = true, capTop = false)
        }
        // Felt-topped rails under the bars' nodes (22% in from each end), following the taper.
        for (accidental in listOf(false, true)) {
            val row = (FIRST_MIDI..LAST_MIDI).filter { isAccidental(it) == accidental }
            val first = row.first()
            val last = row.last()
            val z = if (accidental) ACCIDENTAL_Z else NATURAL_Z
            val top = (if (accidental) ACCIDENTAL_TOP else NATURAL_TOP) - BAR_THICKNESS
            for (end in listOf(-1f, 1f)) {
                val a = V3(barX(first) - 0.03f, top, z + end * 0.276f * barLength(first))
                val b = V3(barX(last) + 0.03f, top, z + end * 0.276f * barLength(last))
                val d = b - a
                val rot = Rot3.aboutY(Math.toDegrees(atan2(-d.z.toDouble(), d.x.toDouble())).toFloat())
                val mid = (a + b) * 0.5f
                dark.roundedBox(mid + V3(0f, -0.016f, 0f), V3(d.length(), 0.028f, 0.022f), 0.004f, rotation = rot)
                felt.roundedBox(mid + V3(0f, -0.001f, 0f), V3(d.length(), 0.002f, 0.018f), 0f, rotation = rot)
                // Posts from the frame up to the rail's ends.
                for (p in listOf(a, b)) dark.roundedBox(V3(p.x, (FRAME_TOP + p.y - 0.03f) / 2f, p.z), V3(0.02f, p.y - 0.03f - FRAME_TOP, 0.02f), 0.003f)
            }
        }
        // Frame: aprons on four turned legs.
        val z0 = -0.40f
        val z1 = 0.30f
        for (z in listOf(z0, z1)) wood.roundedBox(V3(0f, FRAME_TOP - 0.04f, z), V3(HALF_WIDTH * 2f, 0.08f, 0.025f), 0.006f, grain = GrainAxis.X)
        for (x in listOf(-HALF_WIDTH, HALF_WIDTH)) wood.roundedBox(V3(x, FRAME_TOP - 0.04f, (z0 + z1) / 2f), V3(0.025f, 0.08f, z1 - z0), 0.006f, grain = GrainAxis.Z)
        dark.roundedBox(V3(0f, FRAME_TOP - 0.06f, (z0 + z1) / 2f), V3(HALF_WIDTH * 2f - 0.03f, 0.015f, 0.05f), 0.003f, grain = GrainAxis.X)
        for (x in listOf(-HALF_WIDTH, HALF_WIDTH)) for (z in listOf(z0, z1)) {
            wood.lathe(
                V3(x, 0f, z),
                listOf(0.022f to 0f, 0.03f to 0.03f, 0.02f to 0.06f, 0.024f to 0.3f, 0.034f to 0.42f, 0.022f to 0.52f, 0.02f to 0.62f, 0.03f to 0.68f, 0.028f to FRAME_TOP - 0.08f),
                18,
            )
        }
        dark.roundedBox(V3(0f, 0.16f, (z0 + z1) / 2f), V3(HALF_WIDTH * 2f, 0.02f, 0.04f), 0.004f, grain = GrainAxis.X)
        // Mallet rails on posts at both ends.
        for (rail in listOf(FRONT_RAIL, BACK_RAIL)) {
            PlayerPianoMechanism.tube(brass, V3(-HALF_WIDTH + 0.02f, rail.y, rail.z), V3(HALF_WIDTH - 0.02f, rail.y, rail.z), 0.006f, 10)
            for (x in listOf(-HALF_WIDTH + 0.02f, HALF_WIDTH - 0.02f)) {
                dark.roundedBox(V3(x, (FRAME_TOP + rail.y) / 2f, rail.z), V3(0.025f, rail.y - FRAME_TOP + 0.02f, 0.025f), 0.004f)
            }
        }
        // The lamp shelf on a bracket off the treble-end legs.
        wood.roundedBox(LAMP_SHELF + V3(0f, 0.006f, 0f), V3(0.16f, 0.012f, 0.16f), 0.004f)
        wood.roundedBox(V3((HALF_WIDTH + LAMP_SHELF.x) / 2f, FRAME_TOP - 0.03f, LAMP_SHELF.z), V3(LAMP_SHELF.x - HALF_WIDTH + 0.04f, 0.06f, 0.025f), 0.004f)
        brass.roundedBox(V3(LAMP_SHELF.x, FRAME_TOP - 0.07f, LAMP_SHELF.z), V3(0.012f, 0.1f, 0.012f), 0.003f, rotation = Rot3.aboutZ(40f))
        // A wind chest under each row's pneumatics, from rail post to rail post, with a fixed lower
        // cloth for every pneumatic (the moving board and its upper cloth are moving parts).
        for (accidental in listOf(false, true)) {
            val c = windChest(accidental)
            val rail = if (accidental) BACK_RAIL else FRONT_RAIL
            dark.roundedBox(V3((c[0] + c[1]) / 2f, (c[2] + c[3]) / 2f, (c[4] + c[5]) / 2f), V3(c[1] - c[0], c[3] - c[2], c[5] - c[4]), 0.004f, grain = GrainAxis.X)
            for (x in listOf(-HALF_WIDTH + 0.02f, HALF_WIDTH - 0.02f)) {
                val za = minOf(rail.z, c[4])
                val zb = maxOf(rail.z, c[5])
                dark.roundedBox(V3(x, (c[2] + c[3]) / 2f, (za + zb) / 2f), V3(0.03f, c[3] - c[2], zb - za), 0.003f)
            }
            val s = if (accidental) ACCIDENTAL_MALLET else NATURAL_MALLET
            val low = s.bellows.depth * kotlin.math.tan(Math.toRadians(s.bellows.minDegrees.toDouble())).toFloat()
            for (midi in (FIRST_MIDI..LAST_MIDI).filter { isAccidental(it) == accidental }) {
                cloth.roundedBox(V3(barX(midi), s.bellows.hinge.y + low / 2f + 0.001f, s.bellows.hinge.z + s.bellows.depth / 2f), V3(s.bellows.width * 0.94f, low + 0.002f, s.bellows.depth * 0.96f), 0.001f)
            }
        }
        // Valve chest, the wind trunk's inlet and the tracker tubes' plate on its bass end, and a
        // bundle of tubes up into each row's wind chest.
        dark.roundedBox(VALVE_CHEST, VALVE_CHEST_SIZE, 0.008f, grain = GrainAxis.X)
        brass.lathe(WIND_INLET, listOf(0.016f to 0f, 0.016f to 0.025f), 12, Rot3.aboutZ(-90f))
        val tubes = TRACKER_ENTRIES
        brass.roundedBox(V3(VALVE_CHEST.x - VALVE_CHEST_SIZE.x / 2f - 0.002f, tubes.first().y, (tubes.first().z + tubes.last().z) / 2f), V3(0.004f, 0.022f, tubes.last().z - tubes.first().z + 0.02f), 0.0015f)
        for (accidental in listOf(false, true)) {
            val c = windChest(accidental)
            for (k in 0 until 6) {
                val x = -0.35f + k * 0.14f
                val from = VALVE_CHEST + V3(x * 0.5f, VALVE_CHEST_SIZE.y / 2f, if (accidental) -0.06f else 0.06f)
                val to = V3(x, c[2], (c[4] + c[5]) / 2f)
                val bend = V3(x, FRAME_TOP - 0.1f, (from.z + to.z) / 2f)
                PlayerPianoMechanism.tube(rubber, from, bend, 0.004f, 6)
                PlayerPianoMechanism.tube(rubber, bend, to, 0.004f, 6)
            }
        }
    }

    /** Both finishes turn about the same hinge and share one instance transform per note. */
    fun malletHead(s: Striker) = MeshBuilder().apply { bandBall(this, s.headRest, s.ballRadius, 16, 8) }

    fun malletArm(s: Striker): MeshBuilder =
        MeshBuilder().apply {
            PlayerPianoMechanism.tube(this, V3.ZERO, s.headRest, s.armRadius, 6)
            lathe(V3(-0.008f, 0f, 0f), listOf(0.006f to 0f, 0.006f to 0.016f), 10, Rot3.aboutZ(-90f))
            roundedBox(s.crank * 0.5f, V3(0.004f, 0.006f, s.crankLength), 0.0015f)
            lathe(s.crank + V3(-0.004f, 0f, 0f), listOf(0.0022f to 0f, 0.0022f to 0.008f), 6, Rot3.aboutZ(-90f))
        }

    /** A pneumatic's moving board, hinged at its back edge (the origin), along +Z. */
    fun pneumaticBoard(s: Striker): MeshBuilder =
        MeshBuilder(0.3f).apply {
            roundedBox(V3(0f, 0f, s.bellowsDepth / 2f), V3(s.bellows.width, s.board, s.bellowsDepth), 0.0015f)
        }

    /**
     * The pneumatic's upper cloth, hanging from the moving board: deep enough at the open
     * position to meet the fixed lower cloth, it slides into the wind chest as the board closes.
     */
    fun pneumaticCloth(s: Striker): MeshBuilder =
        MeshBuilder(0.3f).apply {
            val w = s.bellows.width * 0.47f
            val d = s.bellowsDepth * 0.97f
            val top = -s.board / 2f
            val drop = s.bellowsDepth * kotlin.math.tan(Math.toRadians(s.bellows.maxDegrees.toDouble())).toFloat() + 0.002f
            quad(V3(-w, top - drop, d), V3(w, top - drop, d), V3(w, top, d), V3(-w, top, d))
            for (side in listOf(-1f, 1f)) tri(V3(side * w, top, 0.002f), V3(side * w, top - drop, d), V3(side * w, top, d))
        }

    /** A push rod of the mallet's rest length, along +Y from the board's tip. */
    fun pushRod(s: Striker): MeshBuilder =
        MeshBuilder().apply { lathe(V3.ZERO, listOf(0.0018f to 0f, 0.0018f to s.rodLength), 6) }
}

/**
 * The band's static parts in the room: one orchestrion with the piano at its centre. A drive
 * standard against each of the piano's flanks takes the turn out of the case ([MachineDrives]),
 * a wind trunk and a tracker bundle carry wind and music on to each wing ([BandCouplingDesign]),
 * and the two machines stand right beside the standards, turned toward the guest: the drum kit
 * left, the xylophone right. A running lantern on each standard lights its wheels.
 */
object BandAutomataDesign {
    fun build(meshes: MeshSet) {
        for ((placement, build) in listOf(DrumMachineDesign.PLACEMENT to DrumMachineDesign::build, XylophoneAutomatonDesign.PLACEMENT to XylophoneAutomatonDesign::build)) {
            val local = MeshSet().also(build)
            for (bank in BandClockwork.ALL) if (bank.placement === placement) bank.buildStand(local)
            for ((material, builder) in local.entries()) meshes.of(material).appendTransformed(builder, placement.rotation, V3.ZERO, placement.position)
        }
        for (drive in MachineDrives.ALL) MachineDrives.buildStatic(meshes, drive)
        BandCouplingDesign.buildStatic(meshes)
        for (flame in LANTERN_FLAMES) lantern(meshes, flame)
    }

    /** Height of a running lantern's flame over its base, and the radius of its glass. */
    const val LANTERN_FLAME_HEIGHT = 0.105f
    const val LANTERN_GLASS_RADIUS = 0.032f

    /**
     * Where the running lanterns stand (stage space), drums' first: each on its iron column at the
     * inner front corner of its drive standard's bed, beside the key cheek and below the guest's
     * line of sight to the wheels, so the faces of the wheels, the flywheel and the drum that the
     * guest sees are the lit ones.
     */
    val LANTERN_BASES: List<V3>
        get() = MachineDrives.ALL.map { it.lanternBase }

    val LANTERN_FLAMES: List<V3>
        get() = LANTERN_BASES.map { it + V3(0f, LANTERN_FLAME_HEIGHT, 0f) }

    /** Highest point of a lantern over its base (the bail). */
    const val LANTERN_TOP = 0.235f

    /** A little brass hurricane lantern standing on its tray, its flame at [flame]. */
    private fun lantern(
        meshes: MeshSet,
        flame: V3,
    ) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val glass = meshes.of(SaloonMaterial.GLASS)
        val b = V3(flame.x, flame.y - LANTERN_FLAME_HEIGHT, flame.z)
        val r = LANTERN_GLASS_RADIUS
        // Font and burner.
        brass.lathe(b, listOf(0.05f to 0f, 0.052f to 0.006f, 0.046f to 0.012f, 0.048f to 0.04f, 0.036f to 0.056f, 0.02f to 0.064f, 0.016f to 0.082f, 0.011f to 0.09f), 28)
        // Glass globe, open top and bottom.
        glass.lathe(b + V3(0f, 0.066f, 0f), listOf(r * 0.72f to 0f, r to 0.03f, r to 0.06f, r * 0.7f to 0.1f), 28, capBottom = false, capTop = false)
        // Cap with its vent, and the wire guards and bail.
        brass.lathe(b + V3(0f, 0.166f, 0f), listOf(r * 0.74f to 0f, r * 0.8f to 0.006f, r * 0.5f to 0.022f, 0.012f to 0.03f, 0.014f to 0.04f, 0.006f to 0.046f), 24)
        for (side in listOf(-1f, 1f)) {
            val x = side * (r + 0.008f)
            PlayerPianoMechanism.tube(steel, b + V3(x, 0.05f, 0f), b + V3(x, 0.17f, 0f), 0.002f, 6)
            PlayerPianoMechanism.tube(steel, b + V3(x, 0.17f, 0f), b + V3(side * 0.016f, 0.2f, 0f), 0.002f, 6)
            PlayerPianoMechanism.tube(steel, b + V3(x, 0.14f, 0f), b + V3(side * 0.03f, LANTERN_TOP, 0f), 0.0018f, 6)
        }
        PlayerPianoMechanism.tube(steel, b + V3(-0.03f, LANTERN_TOP, 0f), b + V3(0.03f, LANTERN_TOP, 0f), 0.0018f, 6)
    }
}
