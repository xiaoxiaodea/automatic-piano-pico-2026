package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A band machine's drive standard, in stage space: a cast-iron frame on its own bed, standing
 * against the piano's flank, that takes its turn straight out of the piano and hands the music on
 * to its machine. Outward from the piano's side (all of it beside the keyboard's end, in front of
 * the case's corner, so the guest sees every wheel):
 *
 * - the crank comes out of the piano's side through a bolted brass take-off flange and a bolted
 *   flange coupling;
 * - an inner cast-iron standard, a compound gear train (12:48, then 14:56; axles along X like the
 *   piano's gear bays, so the guest sees the wheels stacked one behind another), and the outer
 *   standard (the bridge), whose upright also carries the governor's bearings;
 * - outboard of the bridge: an iron flywheel on the crank, a miter pair at the crank's end turning
 *   a vertical spindle up to a flyball governor (see [BandCouplingDesign]), and the brass
 *   distributor drum studded with pins on the last shaft, a comb of brass fingers riding on it and
 *   its outboard bearing post. The comb sends the beat down a bundle of lead tubes to the machine.
 *
 * [side] is −1 left of the piano (drums) and +1 right (xylophone); [MachineDrives] holds every
 * dimension measured outward from the piano's centre line ([x] signs it).
 */
class MachineDrive(
    val name: String,
    val side: Float,
    val train: GearTrain,
) {
    /** Stage x of a distance [outward] from the piano's centre line on this drive's side. */
    fun x(outward: Float): Float = side * outward

    val crank: GearShaft
        get() = train.shafts.first()

    val drum: GearShaft
        get() = train.shafts.last()

    /** The input (crank) angle for a playback position of [bar] bars: the drum turns half a turn a bar. */
    fun inputRadians(bar: Double): Float = ((bar * PI) / drum.ratio).toFloat()

    /** The governor spindle's angle (about +Y) for a crank angle: the miter pair turns it 1:1. */
    fun spindleRadians(crankRadians: Float): Float = side * crankRadians + spindlePhase

    /**
     * At crank angle 0 a tooth of the crank's miter wheel stands at the contact (straight up from
     * the crank's axis), so the spindle's wheel shows a gap there: its teeth sit half a pitch past
     * the contact, which lies toward the piano from the spindle's axis.
     */
    val spindlePhase: Float
        get() = (if (side > 0f) PI.toFloat() else 0f) + PI.toFloat() / MachineDrives.BEVEL_TEETH

    /** The governor spindle's origin (stage space): its miter wheel's pitch plane on its axis. */
    val spindleBase: V3
        get() = V3(x(MachineDrives.SPINDLE_X), crank.y + MachineDrives.BEVEL_RADIUS, crank.z)

    /** Height of the comb over the drum's axis, and its z (just behind the drum's crown). */
    val combY: Float
        get() = drum.y + MachineDrives.DRUM_RADIUS + 0.035f

    val combZ: Float
        get() = drum.z - 0.012f

    /** Where the running lantern stands: on an iron column at the bed's inner front corner. */
    val lanternBase: V3
        get() = V3(x(MachineDrives.LANTERN_X), MachineDrives.LANTERN_BASE_Y, MachineDrives.LANTERN_Z)

    /** The bed on the floor: x0, x1, z0, z1 (stage space). */
    val bed: List<Float>
        get() {
            val a = x(MachineDrives.BED_INNER_X)
            val b = x(MachineDrives.BED_OUTER_X)
            return listOf(min(a, b), max(a, b), crank.z - MachineDrives.BED_BACK, MachineDrives.BED_FRONT_Z)
        }
}

/** The two drive standards beside the piano and their geometry (moving and static), in stage space. */
object MachineDrives {
    /** The piano's flank: the drive takes its turn out of the case here. */
    const val PIANO_SIDE_X = PlayerPianoDesign.CASE_WIDTH / 2f

    // Along the crank, outward from the piano's centre line.
    const val FLANGE_RADIUS = 0.04f
    const val TAKE_OFF_BOSS_X = 0.846f
    const val COUPLING_X = 0.864f
    const val INNER_X = 0.890f
    const val FIRST_LAYER_X = 0.912f
    const val LAYER_SPACING = 0.024f
    const val OUTER_X = 1.000f
    const val FLYWHEEL_X = 1.032f
    const val SPINDLE_X = 1.076f
    const val DRUM_FROM = 1.016f
    const val DRUM_TO = 1.128f
    const val DRUM_POST_X = 1.146f
    const val BED_INNER_X = 0.835f
    const val BED_OUTER_X = 1.165f

    /** The crank's axis: out of the front stile of the piano's side, just above the key cheek. */
    const val CRANK_Y = 0.86f
    const val CRANK_Z = -1.635f

    /** The bed runs from behind the crank to in front of the lantern's column. */
    const val BED_BACK = 0.125f
    const val BED_FRONT_Z = -1.30f
    const val BED_HEIGHT = 0.03f

    const val PITCH = 0.012f
    const val THICKNESS = 0.009f
    const val STANDARD = 0.022f
    const val FLYWHEEL_RADIUS = 0.10f
    const val DRUM_RADIUS = 0.05f

    /** The miter pair: pitch radius and teeth of both wheels. */
    const val BEVEL_RADIUS = 0.022f
    const val BEVEL_TEETH = 18

    /** The spindle's bearings, over the crank's axis. */
    const val LOWER_BEARING_RISE = 0.118f
    const val UPPER_BEARING_RISE = 0.36f

    /** The comb's bar runs over the drum between these, held by brackets off the bridge and the drum's post. */
    const val COMB_FROM = 1.030f
    const val COMB_TO = 1.116f

    /** Height of the tie rods between the two standards. */
    const val TIE_Y = 0.45f

    /** The running lantern: in front of the train, beside the key cheek, below the guest's view of the wheels. */
    const val LANTERN_X = 0.89f
    const val LANTERN_Z = -1.36f
    const val LANTERN_BASE_Y = 0.615f

    /** A 12:48 then 14:56 reduction, climbing up and forward: the crank turns 16 times for one turn of the drum. */
    private fun build(
        name: String,
        side: Float,
    ): MachineDrive {
        val b = GearTrainBuilder(side, PITCH, FIRST_LAYER_X, LAYER_SPACING, THICKNESS)
        val crank = b.input("${name}_crank", CRANK_Y, CRANK_Z, listOf(b.wheel(0, 12)))
        val mid = b.driven("${name}_intermediate", crank, 0, 48, 20f, listOf(b.wheel(1, 14)))
        b.driven("${name}_drum", mid, 1, 56, 40f, emptyList())
        return MachineDrive(name, side, b.build())
    }

    /** Left of the piano: drives the drum machine. */
    val DRUMS: MachineDrive = build("drums", -1f)

    /** Right of the piano: drives the xylophone. */
    val XYLOPHONE: MachineDrive = build("xylophone", 1f)

    val ALL: List<MachineDrive> = listOf(DRUMS, XYLOPHONE)

    private val ALONG_X = Rot3.aboutZ(-90f)

    /**
     * Turning parts of one shaft, about its own axis (stage x; the shaft's y and z at the origin):
     * its wheels, and on the crank the coupling, the flywheel and the miter wheel, on the last
     * shaft the pinned drum.
     */
    fun shaftMesh(
        drive: MachineDrive,
        shaft: GearShaft,
    ): MeshBuilder =
        PlayerPianoGears.shaftWheels(drive.train, shaft).also { b ->
            if (shaft === drive.crank) {
                coupling(b, drive)
                flywheel(b, drive)
                crankMiter(b, drive)
            }
            if (shaft === drive.drum) drum(b, drive)
        }

    /** The crank's turning parts are iron (pinion, coupling, flywheel, miter); the other shafts brass. */
    fun material(
        drive: MachineDrive,
        shaft: GearShaft,
    ): SaloonMaterial = if (shaft === drive.crank) SaloonMaterial.IRON else SaloonMaterial.BRASS

    /** Two bolted flanges on the crank just outside the piano's take-off: the coupling. */
    private fun coupling(
        b: MeshBuilder,
        drive: MachineDrive,
    ) {
        for (dx in listOf(-0.006f, 0.006f)) {
            val at = drive.x(COUPLING_X + dx)
            b.lathe(V3(at - 0.004f, 0f, 0f), listOf(0.032f to 0f, 0.032f to 0.008f), 24, ALONG_X)
        }
        b.lathe(V3(drive.x(COUPLING_X) - 0.013f, 0f, 0f), listOf(0.016f to 0f, 0.016f to 0.026f), 14, ALONG_X)
        // Four bolts through both flanges, so the turning shows.
        for (k in 0 until 4) {
            val rot = Rot3.aboutX(90f * k + 45f)
            b.roundedBox(V3(drive.x(COUPLING_X), 0f, 0f) + rot.apply(V3(0f, 0.024f, 0f)), V3(0.024f, 0.007f, 0.007f), 0.0015f, rotation = rot)
        }
    }

    /** Where the crank's miter wheel has its pitch circle (outward distance). */
    const val CRANK_MITER_X = SPINDLE_X - BEVEL_RADIUS

    /** The crank's miter wheel at the crank's outer end: hub toward the piano, the cone toward the spindle. */
    private fun crankMiter(
        b: MeshBuilder,
        drive: MachineDrive,
    ) {
        val pitch = drive.x(CRANK_MITER_X)
        val back = drive.x(CRANK_MITER_X - 0.008f)
        b.lathe(V3(min(back, pitch), 0f, 0f), listOf(BEVEL_RADIUS - 0.003f to 0f, BEVEL_RADIUS - 0.003f to 0.008f), 24, ALONG_X)
        miterCone(b, V3(pitch, 0f, 0f), drive.side, ALONG_X)
        for (k in 0 until BEVEL_TEETH) {
            miterTooth(b, Rot3.aboutX(360f * k / BEVEL_TEETH), V3(pitch, 0f, 0f), V3(0f, 1f, 0f), V3(drive.side, 0f, 0f), -drive.side * 45f)
        }
    }

    /**
     * The spindle's miter wheel about its own origin (the pitch plane on the spindle's axis), the
     * cone down toward the crank, the hub up: part of the governor's spindle mesh.
     */
    fun spindleMiter(b: MeshBuilder) {
        b.lathe(V3.ZERO, listOf(BEVEL_RADIUS - 0.003f to 0f, BEVEL_RADIUS - 0.003f to 0.008f), 24)
        miterCone(b, V3.ZERO, -1f, Rot3.IDENTITY)
        for (k in 0 until BEVEL_TEETH) {
            miterTooth(b, Rot3.aboutY(360f * k / BEVEL_TEETH), V3.ZERO, V3(1f, 0f, 0f), V3(0f, -1f, 0f), 45f)
        }
    }

    /** The toothed cone from the pitch circle toward the apex ([toward] ±1 along the wheel's axis). */
    private fun miterCone(
        b: MeshBuilder,
        pitch: V3,
        toward: Float,
        axis: Rot3,
    ) {
        val profile = listOf(BEVEL_RADIUS - 0.004f to 0f, BEVEL_RADIUS - 0.011f to 0.007f, 0.006f to 0.009f)
        b.lathe(pitch, profile, 24, if (toward > 0f) axis else axis * Rot3.aboutX(180f))
    }

    /**
     * One miter tooth: a block lying along the pitch cone's generator. [radial] is the tooth's
     * direction from the axis and [apex] the axis direction toward the apex (both before [turn]);
     * the block is tilted [tilt] degrees about Z onto the generator before turning.
     */
    private fun miterTooth(
        b: MeshBuilder,
        turn: Rot3,
        pitchCentre: V3,
        radial: V3,
        apex: V3,
        tilt: Float,
    ) {
        val mid = radial * (BEVEL_RADIUS - 0.0035f) + apex * 0.0035f
        val width = 2f * PI.toFloat() * (BEVEL_RADIUS - 0.0035f) / BEVEL_TEETH * 0.46f
        b.roundedBox(pitchCentre + turn.apply(mid), V3(0.0095f, 0.004f, width), 0f, rotation = turn * Rot3.aboutZ(tilt))
    }

    /** A heavy-rimmed iron flywheel with six spokes, its hub on the crank. */
    private fun flywheel(
        b: MeshBuilder,
        drive: MachineDrive,
    ) {
        val x = drive.x(FLYWHEEL_X)
        val r = FLYWHEEL_RADIUS
        val t = 0.012f
        b.lathe(V3(x - t / 2f, 0f, 0f), listOf(r - 0.016f to 0f, r to 0.002f, r to t - 0.002f, r - 0.016f to t, r - 0.016f to 0f), 40, ALONG_X, capBottom = false, capTop = false)
        b.lathe(V3(x - t, 0f, 0f), listOf(0.015f to 0f, 0.015f to 2f * t), 16, ALONG_X)
        for (k in 0 until 6) {
            val rot = Rot3.aboutX(60f * k)
            b.roundedBox(V3(x, 0f, 0f) + rot.apply(V3(0f, (0.015f + r - 0.016f) / 2f, 0f)), V3(t * 0.55f, r - 0.031f, 0.009f), 0.002f, rotation = rot)
        }
    }

    /**
     * The distributor drum: a brass cylinder with flanged ends, studded with pins in a fixed
     * pseudo-random pattern, like a barrel organ's, so its turning is easy to see.
     */
    private fun drum(
        b: MeshBuilder,
        drive: MachineDrive,
    ) {
        val r = DRUM_RADIUS
        val x0 = min(drive.x(DRUM_FROM), drive.x(DRUM_TO))
        val x1 = max(drive.x(DRUM_FROM), drive.x(DRUM_TO))
        b.lathe(V3(x0, 0f, 0f), listOf(r to 0f, r to x1 - x0), 32, ALONG_X)
        for (x in listOf(x0, x1 - 0.008f)) b.lathe(V3(x, 0f, 0f), listOf(r + 0.006f to 0f, r + 0.006f to 0.008f), 32, ALONG_X)
        val random = java.util.Random(drive.name.hashCode().toLong())
        val pins = ((x1 - x0) * 130f).toInt()
        for (k in 0 until pins) {
            val x = x0 + 0.016f + random.nextFloat() * (x1 - x0 - 0.032f)
            val rot = Rot3.aboutX(random.nextFloat() * 360f)
            b.roundedBox(V3(x, 0f, 0f) + rot.apply(V3(0f, r + 0.003f, 0f)), V3(0.004f, 0.007f, 0.004f), 0.0012f, rotation = rot)
        }
    }

    /** Stage y of the spindle's lower and upper bearings. */
    fun lowerBearingY(drive: MachineDrive): Float = drive.crank.y + LOWER_BEARING_RISE

    fun upperBearingY(drive: MachineDrive): Float = drive.crank.y + UPPER_BEARING_RISE

    /**
     * The standard's static parts (stage space): the take-off flange on the piano's side, the bed,
     * both cast-iron standards with a brass bearing at every shaft, the steel axles, the bridge's
     * upright with the governor spindle's two bearings, the drum's outboard bearing post, the comb
     * of brass fingers resting on the drum, and the lantern's column.
     */
    fun buildStatic(
        meshes: MeshSet,
        drive: MachineDrive,
    ) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val iron = meshes.of(SaloonMaterial.IRON)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val t = drive.train
        val c = drive.crank
        val d = drive.drum
        // The take-off: a stepped brass flange screwed to the piano's side, a bearing boss on it.
        val sideFace = drive.x(PIANO_SIDE_X)
        val flangeFace = drive.x(PIANO_SIDE_X + 0.008f)
        brass.lathe(V3(min(sideFace, flangeFace), c.y, c.z), listOf(FLANGE_RADIUS to 0f, FLANGE_RADIUS to 0.008f), 24, ALONG_X)
        brass.lathe(V3(min(flangeFace, drive.x(TAKE_OFF_BOSS_X)), c.y, c.z), listOf(0.024f to 0f, 0.024f to TAKE_OFF_BOSS_X - PIANO_SIDE_X - 0.008f), 20, ALONG_X)
        for (k in 0 until 6) {
            val rot = Rot3.aboutX(60f * k + 30f)
            brass.lathe(V3(min(flangeFace, drive.x(PIANO_SIDE_X + 0.012f)), c.y, c.z) + rot.apply(V3(0f, 0.032f, 0f)), listOf(0.0045f to 0f, 0.0045f to 0.004f), 6, ALONG_X)
        }
        // Steel axles: the crank from inside the piano's side to its miter, the others from the
        // inner standard out to the bridge (the drum's on to its outboard post).
        axle(steel, drive.x(PIANO_SIDE_X - 0.01f), drive.x(CRANK_MITER_X + 0.006f), c.y, c.z, 0.0065f)
        for (sh in t.shafts.drop(1)) {
            val end = if (sh === d) DRUM_POST_X + 0.012f else OUTER_X + 0.008f
            axle(steel, drive.x(INNER_X - 0.012f), drive.x(end), sh.y, sh.z, 0.0055f)
        }
        val (bx0, bx1, bz0, bz1) = drive.bed
        // A wooden plinth on the floor (a bare iron top mirrored the lamps), a moulded edge.
        val plinth = meshes.of(SaloonMaterial.VENEER)
        plinth.roundedBox(V3((bx0 + bx1) / 2f, BED_HEIGHT / 2f - 0.004f, (bz0 + bz1) / 2f), V3(bx1 - bx0, BED_HEIGHT - 0.008f, bz1 - bz0), 0.006f)
        plinth.roundedBox(V3((bx0 + bx1) / 2f, BED_HEIGHT - 0.006f, (bz0 + bz1) / 2f), V3(bx1 - bx0 - 0.03f, 0.012f, bz1 - bz0 - 0.03f), 0.005f)
        // The two cast-iron standards: a column under the crank on a base block, a front leg up to
        // the drum's bearing, a brace, the bearings joined by cast ribs, and a foot along the bed.
        for (outward in listOf(INNER_X, OUTER_X)) {
            val x = drive.x(outward)
            for (sh in t.shafts) brass.lathe(V3(x - 0.009f, sh.y, sh.z), listOf(0.013f to 0f, 0.013f to 0.018f), 14, ALONG_X)
            for ((a, b, _) in t.meshes) {
                val p = t.shafts[a]
                val q = t.shafts[b]
                PlayerPianoMechanism.tube(iron, V3(x, p.y, p.z), V3(x, q.y, q.z), 0.014f, 10)
            }
            // The bridge's column runs on up past the crank to carry the governor's bearings and the comb.
            val top = if (outward == OUTER_X) upperBearingY(drive) + 0.012f else c.y
            iron.roundedBox(V3(x, (BED_HEIGHT + top) / 2f, c.z), V3(STANDARD, top - BED_HEIGHT, 0.055f), 0.008f)
            iron.roundedBox(V3(x, BED_HEIGHT + 0.04f, c.z), V3(0.034f, 0.08f, 0.1f), 0.008f)
            PlayerPianoMechanism.tube(iron, V3(x, BED_HEIGHT, d.z + 0.05f), V3(x, d.y - 0.012f, d.z + 0.004f), 0.016f, 12)
            PlayerPianoMechanism.tube(iron, V3(x, c.y - 0.05f, c.z + 0.01f), V3(x, (BED_HEIGHT + d.y) * 0.42f, d.z + 0.044f), 0.012f, 10)
            iron.roundedBox(V3(x, BED_HEIGHT + 0.012f, (c.z - 0.04f + d.z + 0.07f) / 2f), V3(0.034f, 0.024f, d.z + 0.07f - c.z + 0.04f), 0.005f)
        }
        // Steel tie rods between the standards, with a nut outside each.
        for (z in listOf(c.z, d.z + 0.03f)) {
            axle(steel, drive.x(INNER_X - 0.016f), drive.x(OUTER_X + 0.016f), TIE_Y, z, 0.005f)
            for (outward in listOf(INNER_X - 0.018f, OUTER_X + 0.012f)) iron.lathe(V3(min(drive.x(outward), drive.x(outward + 0.006f)), TIE_Y, z), listOf(0.009f to 0f, 0.009f to 0.006f), 6, ALONG_X)
        }
        // The governor spindle's two bearings on brackets off the bridge's upright.
        val spindle = drive.spindleBase
        for (y in listOf(lowerBearingY(drive), upperBearingY(drive))) {
            brass.lathe(V3(spindle.x, y - 0.012f, spindle.z), listOf(0.012f to 0f, 0.012f to 0.024f), 14)
            PlayerPianoMechanism.tube(iron, V3(drive.x(OUTER_X), y, c.z), V3(spindle.x - drive.side * 0.011f, y, spindle.z), 0.006f, 8)
        }
        // The drum's outboard bearing post, running on up to carry the comb's outer end.
        val post = drive.x(DRUM_POST_X)
        val postTop = drive.combY + 0.006f
        iron.roundedBox(V3(post, (BED_HEIGHT + postTop) / 2f, d.z), V3(0.022f, postTop - BED_HEIGHT, 0.04f), 0.006f)
        iron.roundedBox(V3(post, BED_HEIGHT + 0.03f, d.z), V3(0.05f, 0.06f, 0.1f), 0.006f)
        brass.lathe(V3(post - 0.009f, d.y, d.z), listOf(0.013f to 0f, 0.013f to 0.018f), 14, ALONG_X)
        // The comb: a brass bar over the drum, held by an iron bracket off the bridge's column and
        // an arm off the drum's post, a finger onto the drum every two centimetres.
        val x0 = min(drive.x(COMB_FROM), drive.x(COMB_TO))
        val x1 = max(drive.x(COMB_FROM), drive.x(COMB_TO))
        brass.roundedBox(V3((x0 + x1) / 2f, drive.combY, drive.combZ), V3(x1 - x0, 0.012f, 0.016f), 0.003f)
        val fingers = ((x1 - x0) / 0.02f).toInt()
        for (k in 0..fingers) {
            val x = x0 + 0.004f + (x1 - x0 - 0.008f) * k / fingers
            PlayerPianoMechanism.tube(brass, V3(x, drive.combY - 0.004f, drive.combZ), V3(x, d.y + DRUM_RADIUS + 0.009f, d.z - 0.004f), 0.0018f, 5)
        }
        PlayerPianoMechanism.tube(iron, V3(drive.x(OUTER_X), drive.combY, c.z + 0.012f), V3(drive.x(COMB_FROM + 0.006f), drive.combY, drive.combZ), 0.006f, 8)
        PlayerPianoMechanism.tube(iron, V3(post, drive.combY, d.z), V3(drive.x(COMB_TO - 0.004f), drive.combY, drive.combZ), 0.006f, 8)
        // The lantern's column on the bed's inner front corner, a foot and a tray.
        val lamp = drive.lanternBase
        iron.lathe(V3(lamp.x, BED_HEIGHT, lamp.z), listOf(0.04f to 0f, 0.04f to 0.008f, 0.016f to 0.02f, 0.011f to 0.05f, 0.011f to lamp.y - BED_HEIGHT - 0.03f, 0.03f to lamp.y - BED_HEIGHT - 0.012f, 0.056f to lamp.y - BED_HEIGHT - 0.004f, 0.058f to lamp.y - BED_HEIGHT), 20)
    }

    private fun axle(
        b: MeshBuilder,
        x0: Float,
        x1: Float,
        y: Float,
        z: Float,
        radius: Float,
    ) = b.lathe(V3(min(x0, x1), y, z), listOf(radius to 0f, radius to abs(x1 - x0)), 10, ALONG_X)

    /** Points on a circle round a shaft, for tests. */
    internal fun rim(
        s: GearShaft,
        radius: Float,
        count: Int,
    ): List<Pair<Float, Float>> = (0 until count).map { k -> (s.y + radius * cos(2f * PI.toFloat() * k / count)) to (s.z + radius * sin(2f * PI.toFloat() * k / count)) }
}
