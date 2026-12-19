package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How the piano drives its band, besides the drive standards themselves ([MachineDrives]):
 *
 * - a **flyball governor** on each standard, turned 1:1 off the crank by a miter pair: two brass
 *   balls on hinged arms, linked to a sleeve on the spindle, fly out and lift the sleeve as the
 *   tempo rises and drop back when the music stops;
 * - a **wind trunk** on each side: a brass pipe from a flange on the piano's lower case, under the
 *   standard, through a stop valve with a handwheel and a union, round an elbow and along the floor
 *   into the machine's valve chest (the wind that works its pneumatics);
 * - a **tracker bundle** on each side: four lead tubes from the standard's comb (the pinned drum's
 *   reading of the music) over the drum's end, down its bearing post and along the floor into the
 *   machine's valve chest.
 *
 * The governor's own geometry is in its spindle's frame: origin on the spindle's axis at the miter
 * wheel's pitch plane ([MachineDrive.spindleBase]), +Y up.
 */
object BandCouplingDesign {
    // ---- The flyball governor ------------------------------------------------------------------

    /** Height of the arms' hinge pins over the spindle's origin, and their distance off the axis. */
    const val HINGE_Y = 0.498f
    const val HINGE_R = 0.014f

    /** Arm length from hinge to ball centre, and the balls' radius. */
    const val ARM = 0.10f
    const val BALL = 0.022f

    /** Where on the arm the link is pinned, the link's length and the sleeve's pins off the axis. */
    const val LINK_ON_ARM = 0.05f
    const val LINK = 0.052f
    const val SLEEVE_R = 0.012f
    const val SLEEVE_HALF = 0.011f

    /** The arms hang [MIN_DEGREES] off the vertical at rest and stand out to [MAX_DEGREES]. */
    const val MIN_DEGREES = 18f
    const val MAX_DEGREES = 42f

    /** Playback speed (bars a second) at which the balls stand fully out. */
    const val FULL_RATE = 1.0f

    /** The arms' angle off the vertical for the music's pace: a smooth rise from rest to full. */
    fun governorDegrees(barsPerSecond: Float): Float {
        val f = (barsPerSecond / FULL_RATE).coerceIn(0f, 1f)
        return MIN_DEGREES + (MAX_DEGREES - MIN_DEGREES) * f * f * (3f - 2f * f)
    }

    /** The hinge pin of the arm on the [sign] (±1) side of the spindle. */
    fun hinge(sign: Float): V3 = V3(sign * HINGE_R, HINGE_Y, 0f)

    /** A point [along] the arm from its hinge, the arm standing [degrees] off the vertical. */
    fun armPoint(
        degrees: Float,
        sign: Float,
        along: Float,
    ): V3 {
        val a = Math.toRadians(degrees.toDouble())
        return V3(sign * (HINGE_R + along * sin(a).toFloat()), HINGE_Y - along * cos(a).toFloat(), 0f)
    }

    fun ballCentre(
        degrees: Float,
        sign: Float,
    ): V3 = armPoint(degrees, sign, ARM)

    /** Height of the sleeve's pins: the links hold them [LINK] below the arms' link pins. */
    fun sleeveY(degrees: Float): Float {
        val a = armPoint(degrees, 1f, LINK_ON_ARM)
        val dx = a.x - SLEEVE_R
        return a.y - sqrt(LINK * LINK - dx * dx)
    }

    /** Where the [sign] link's foot is pinned to the sleeve. */
    fun linkFoot(
        degrees: Float,
        sign: Float,
    ): V3 = V3(sign * SLEEVE_R, sleeveY(degrees), 0f)

    /** The turn about Z that stands a link (built along +Y) from its foot up to its arm's pin. */
    fun linkDegrees(
        degrees: Float,
        sign: Float,
    ): Float {
        val d = armPoint(degrees, sign, LINK_ON_ARM) - linkFoot(degrees, sign)
        return Math.toDegrees(atan2(-d.x.toDouble(), d.y.toDouble())).toFloat()
    }

    /** The spindle in its own frame: the miter wheel, the rod, thrust collars, the yoke and finial. */
    fun spindleMesh(): MeshBuilder =
        MeshBuilder().apply {
            MachineDrives.spindleMiter(this)
            lathe(V3(0f, 0.008f, 0f), listOf(0.0045f to 0f, 0.0045f to HINGE_Y - 0.008f), 10)
            // Thrust collars riding on the two bearings.
            for (rise in listOf(MachineDrives.LOWER_BEARING_RISE, MachineDrives.UPPER_BEARING_RISE)) {
                lathe(V3(0f, rise - MachineDrives.BEVEL_RADIUS + 0.013f, 0f), listOf(0.008f to 0f, 0.008f to 0.006f), 14)
            }
            // The yoke: two cheeks either side of the arms' hinge pins, and a cap over them.
            for (z in listOf(-0.0085f, 0.0085f)) roundedBox(V3(0f, HINGE_Y, z), V3(2f * (HINGE_R + 0.006f), 0.02f, 0.003f), 0.001f)
            roundedBox(V3(0f, HINGE_Y + 0.012f, 0f), V3(2f * (HINGE_R + 0.006f), 0.006f, 0.02f), 0.0015f)
            lathe(V3(0f, HINGE_Y + 0.015f, 0f), listOf(0.006f to 0f, 0.009f to 0.008f, 0.004f to 0.022f, 0f to 0.03f), 14)
        }

    /** An arm about its hinge pin (the origin), hanging along −Y, with its ball. */
    fun armMesh(): MeshBuilder =
        MeshBuilder().apply {
            lathe(V3(0f, 0f, -0.006f), listOf(0.005f to 0f, 0.005f to 0.012f), 12, Rot3.aboutX(90f))
            PlayerPianoMechanism.tube(this, V3.ZERO, V3(0f, -(ARM - BALL * 0.8f), 0f), 0.0028f, 8)
            bandBall(this, V3(0f, -ARM, 0f), BALL, 20, 10)
        }

    /** A link about its foot pin (the origin), along +Y, with an eye at each end. */
    fun linkMesh(): MeshBuilder =
        MeshBuilder().apply {
            PlayerPianoMechanism.tube(this, V3.ZERO, V3(0f, LINK, 0f), 0.0018f, 6)
            for (y in listOf(0f, LINK)) lathe(V3(0f, y, -0.003f), listOf(0.0032f to 0f, 0.0032f to 0.006f), 10, Rot3.aboutX(90f))
        }

    /** The sleeve: a collar sliding on the spindle with a lug for each link (origin at the pins). */
    fun sleeveMesh(): MeshBuilder =
        MeshBuilder().apply {
            lathe(V3(0f, -SLEEVE_HALF, 0f), listOf(0.0095f to 0f, 0.011f to 0.003f, 0.011f to 2f * SLEEVE_HALF - 0.003f, 0.0095f to 2f * SLEEVE_HALF), 16)
            for (sign in listOf(-1f, 1f)) roundedBox(V3(sign * SLEEVE_R, 0f, 0f), V3(0.007f, 0.008f, 0.004f), 0.001f)
        }

    /** The governor posed in stage space (spindle turned [spin] radians, arms at [degrees]): for the bake and previews. */
    fun posedGovernor(
        drive: MachineDrive,
        degrees: Float,
        spin: Float,
    ): MeshSet =
        MeshSet().also { set ->
            val turn = Rot3.aboutY(Math.toDegrees(spin.toDouble()).toFloat())
            val base = drive.spindleBase
            set.of(SaloonMaterial.BRASS).appendTransformed(spindleMesh(), turn, V3.ZERO, base)
            for (sign in listOf(1f, -1f)) {
                set.of(SaloonMaterial.BRASS).appendTransformed(armMesh(), turn * Rot3.aboutZ(sign * degrees), V3.ZERO, base + turn.apply(hinge(sign)))
                set.of(SaloonMaterial.STEEL).appendTransformed(linkMesh(), turn * Rot3.aboutZ(linkDegrees(degrees, sign)), V3.ZERO, base + turn.apply(linkFoot(degrees, sign)))
            }
            set.of(SaloonMaterial.BRASS).appendTransformed(sleeveMesh(), turn, V3.ZERO, base + V3(0f, sleeveY(degrees), 0f))
        }

    // ---- Wind trunks and tracker bundles (stage space) ------------------------------------------

    /** A band machine as the coupling sees it: its drive, where it stands and its valve chest's inlets. */
    class Coupled(
        val drive: MachineDrive,
        val placement: MachinePlacement,
        /** Where the wind trunk meets the valve chest (machine frame). */
        val windInlet: V3,
        /** Where each tracker tube enters the valve chest (machine frame), front to back. */
        val trackerEntries: List<V3>,
        /** The chest face's outward direction in the machine's frame (toward the drive). */
        val outward: V3,
    ) {
        val out: V3
            get() = placement.rotation.apply(outward)
    }

    val MACHINES: List<Coupled>
        get() =
            listOf(
                Coupled(MachineDrives.DRUMS, DrumMachineDesign.PLACEMENT, DrumMachineDesign.WIND_INLET, DrumMachineDesign.TRACKER_ENTRIES, V3(1f, 0f, 0f)),
                Coupled(MachineDrives.XYLOPHONE, XylophoneAutomatonDesign.PLACEMENT, XylophoneAutomatonDesign.WIND_INLET, XylophoneAutomatonDesign.TRACKER_ENTRIES, V3(-1f, 0f, 0f)),
            )

    const val TRUNK_RADIUS = 0.018f
    const val TRUNK_Y = 0.075f
    const val TRUNK_Z = -1.72f
    const val TRUNK_ELBOW_X = 1.26f
    const val VALVE_X = 1.205f

    const val TUBE_RADIUS = 0.0028f
    const val TUBE_DROP_X = 1.175f
    const val TUBE_SPACING = 0.0075f
    const val TUBE_FLOOR_Y = TUBE_RADIUS + 0.001f

    /**
     * Each wind trunk's centre line: from the flange on the piano's side, straight out under the
     * standard behind its pillars, to an elbow past the bed, then along the floor into the chest.
     */
    val WIND_TRUNKS: List<List<V3>>
        get() =
            MACHINES.map { m ->
                val inlet = m.placement.place(m.windInlet)
                val out = m.out
                listOf(
                    V3(m.drive.x(MachineDrives.PIANO_SIDE_X), TRUNK_Y, TRUNK_Z),
                    V3(m.drive.x(TRUNK_ELBOW_X), TRUNK_Y, TRUNK_Z),
                    V3(inlet.x + out.x * 0.12f, TRUNK_Y, inlet.z + out.z * 0.12f),
                    V3(inlet.x, TRUNK_Y, inlet.z),
                )
            }

    /**
     * Each machine's tracker tubes: off the top of the comb bar, over the drum's end, down beside
     * its bearing post, along the floor and up into the side of the valve chest.
     */
    val TRACKER_TUBES: List<List<List<V3>>>
        get() =
            MACHINES.map { m ->
                val d = m.drive
                val out = m.out
                val n = m.trackerEntries.size
                m.trackerEntries.mapIndexed { k, local ->
                    val entry = m.placement.place(local)
                    val o = (k - (n - 1) / 2f) * TUBE_SPACING
                    val start = d.x(MachineDrives.COMB_TO - 0.014f - k * 0.016f)
                    val top = d.combY + 0.022f + k * 0.008f
                    val drop = d.x(TUBE_DROP_X)
                    listOf(
                        V3(start, d.combY + 0.006f, d.combZ),
                        V3(start, top, d.combZ),
                        V3(drop, top, d.combZ + o),
                        V3(drop, TUBE_FLOOR_Y, d.combZ + o),
                        V3(entry.x + out.x * 0.10f, TUBE_FLOOR_Y, entry.z + out.z * 0.10f),
                        V3(entry.x + out.x * 0.03f, entry.y, entry.z + out.z * 0.03f),
                        entry,
                    )
                }
            }

    private val ALONG_X = Rot3.aboutZ(-90f)

    /** Rotation that turns +Y onto the horizontal direction [d]. */
    private fun alongFlat(d: V3): Rot3 = Rot3.aboutY(Math.toDegrees(atan2(d.x.toDouble(), d.z.toDouble())).toFloat()) * Rot3.aboutX(90f)

    /** The trunks and tracker bundles, with their flanges, elbows, union, valve, saddles and clips. */
    fun buildStatic(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val iron = meshes.of(SaloonMaterial.IRON)
        val lead = meshes.of(SaloonMaterial.IRON)
        for ((i, path) in WIND_TRUNKS.withIndex()) {
            val m = MACHINES[i]
            val side = m.drive.side
            path.zipWithNext { a, b -> PlayerPianoMechanism.tube(brass, a, b, TRUNK_RADIUS, 14) }
            // Flange and bolts on the piano's side.
            val p0 = path[0]
            brass.lathe(V3(minOf(p0.x, p0.x + side * 0.008f), p0.y, p0.z), listOf(0.034f to 0f, 0.034f to 0.008f), 20, ALONG_X)
            for (k in 0 until 4) {
                val bolt = Rot3.aboutX(90f * k + 45f).apply(V3(0f, 0.026f, 0f))
                brass.lathe(V3(minOf(p0.x + side * 0.008f, p0.x + side * 0.012f), p0.y + bolt.y, p0.z + bolt.z), listOf(0.004f to 0f, 0.004f to 0.004f), 6, ALONG_X)
            }
            // Elbows: cast brass knuckles at the bends.
            for (p in path.subList(1, 3)) bandBall(brass, p, TRUNK_RADIUS + 0.006f, 16, 8)
            // A flange where it meets the valve chest's inlet.
            val inlet = path.last()
            val toChest = (path[3] - path[2]).normalized()
            brass.lathe(inlet - toChest * 0.006f, listOf(0.028f to 0f, 0.028f to 0.006f), 18, alongFlat(toChest))
            // A union (a hexagon nut on the pipe) along the floor run.
            val mid = (path[1] + path[2]) * 0.5f
            val run = (path[2] - path[1]).normalized()
            brass.lathe(mid - run * 0.012f, listOf(TRUNK_RADIUS + 0.008f to 0f, TRUNK_RADIUS + 0.008f to 0.024f), 6, alongFlat(run))
            // The stop valve under the standard's outer edge: a globe body, bonnet, stem and handwheel.
            val v = V3(m.drive.x(VALVE_X), TRUNK_Y, TRUNK_Z)
            bandBall(brass, v, 0.028f, 18, 9)
            brass.lathe(v + V3(0f, 0.02f, 0f), listOf(0.014f to 0f, 0.014f to 0.03f, 0.009f to 0.036f, 0.009f to 0.05f), 14)
            meshes.of(SaloonMaterial.STEEL).lathe(v + V3(0f, 0.05f, 0f), listOf(0.004f to 0f, 0.004f to 0.035f), 8)
            val wheel = v + V3(0f, 0.08f, 0f)
            iron.lathe(wheel, listOf(0.03f to 0f, 0.036f to 0f, 0.036f to 0.007f, 0.03f to 0.007f, 0.03f to 0f), 24, capBottom = false, capTop = false)
            for (k in 0 until 4) {
                val rot = Rot3.aboutY(45f + 90f * k)
                iron.roundedBox(wheel + V3(0f, 0.0035f, 0f) + rot.apply(V3(0.018f, 0f, 0f)), V3(0.026f, 0.005f, 0.006f), 0.001f, rotation = rot)
            }
            iron.lathe(wheel, listOf(0.007f to 0f, 0.007f to 0.009f), 10)
            // Iron saddles carrying the pipe: one on the bed, one on the floor run.
            for (p in listOf(V3(m.drive.x(0.95f), TRUNK_Y, TRUNK_Z), path[1] + (path[2] - path[1]) * 0.7f)) {
                val floor = if (abs(p.x) < MachineDrives.BED_OUTER_X) MachineDrives.BED_HEIGHT else 0f
                val h = p.y - TRUNK_RADIUS - floor
                val turn = Rot3.aboutY(Math.toDegrees(atan2(run.x.toDouble(), run.z.toDouble())).toFloat())
                iron.roundedBox(V3(p.x, floor + h / 2f, p.z), V3(0.05f, h, 0.016f), 0.003f, rotation = if (floor > 0f) Rot3.aboutY(90f) else turn)
            }
        }
        for (bundle in TRACKER_TUBES) {
            for (tube in bundle) tube.zipWithNext { a, b -> PlayerPianoMechanism.tube(lead, a, b, TUBE_RADIUS, 6) }
            // Brass clips: where the bundle turns down the post, and twice along the floor.
            val first = bundle.first()
            val last = bundle.last()
            val drop = (first[3] + last[3]) * 0.5f
            brass.roundedBox(V3(drop.x, 0.25f, drop.z), V3(0.012f, 0.012f, bundle.size * TUBE_SPACING + 0.008f), 0.002f)
            val runFrom = (first[3] + last[3]) * 0.5f
            val runTo = (first[4] + last[4]) * 0.5f
            val run = runTo - runFrom
            for (t in listOf(0.3f, 0.7f)) {
                val p = runFrom + run * t
                val turn = Rot3.aboutY(Math.toDegrees(atan2(run.x.toDouble(), run.z.toDouble())).toFloat())
                brass.roundedBox(V3(p.x, TUBE_FLOOR_Y + 0.001f, p.z), V3(bundle.size * TUBE_SPACING + 0.01f, 0.006f, 0.01f), 0.002f, rotation = turn)
            }
        }
    }
}

/**
 * The music's pace in bars a second, as the governor feels it: the change in playback position
 * over each frame, smoothed over about half a second; a seek (a jump of more than half a bar) or a
 * stall is skipped, and a pause lets it run down.
 */
class GovernorRate(
    private val lagSeconds: Float = 0.6f,
) {
    private var lastBar = 0.0
    private var lastNanos = 0L
    private var started = false

    var barsPerSecond = 0f
        private set

    fun update(
        nowNanos: Long,
        bar: Double,
    ): Float {
        if (started) {
            val dt = (nowNanos - lastNanos) / 1e9f
            val step = bar - lastBar
            if (dt > 0f && dt < 0.25f && abs(step) < 0.5) {
                val now = (step / dt).toFloat().coerceAtLeast(0f)
                barsPerSecond += (now - barsPerSecond) * (1f - exp(-dt / lagSeconds))
            }
        }
        started = true
        lastBar = bar
        lastNanos = nowNanos
        return barsPerSecond
    }
}
