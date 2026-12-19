package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** A bellows hinged at its back edge: board [width] × [depth], opening between two angles. */
data class BellowsSpec(
    val hinge: V3,
    val width: Float,
    val depth: Float,
    val minDegrees: Float,
    val maxDegrees: Float,
)

/** A 2D point in the plane a belt or chain runs in. */
data class P2(
    val u: Float,
    val v: Float,
)

/**
 * A belt or chain wrapped round two pulleys (external tangents), parameterised by distance along
 * it. Travel is clockwise in (u, v): along the upper straight from pulley 1 to pulley 2, round
 * the far side of pulley 2, back along the lower straight and round pulley 1.
 */
class BeltLoop(
    private val c1: P2,
    private val r1: Float,
    private val c2: P2,
    private val r2: Float,
) {
    private val ux: Float
    private val uy: Float
    private val beta: Float
    private val straight: Float
    val length: Float

    init {
        val du = c2.u - c1.u
        val dv = c2.v - c1.v
        val d = sqrt(du * du + dv * dv)
        ux = du / d
        uy = dv / d
        val k = (r1 - r2) / d
        beta = acos(k.coerceIn(-1f, 1f))
        straight = sqrt(d * d - (r1 - r2) * (r1 - r2))
        length = 2f * straight + r2 * 2f * beta + r1 * (2f * PI.toFloat() - 2f * beta)
    }

    // Only the distance along the loop changes. Preserve the original endpoint and
    // normalisation arithmetic, including its rounding for unequal sprocket radii.
    private val arc2 = r2 * 2f * beta
    private val upperStart: P2
    private val upperDelta: P2
    private val upperDir: P2
    private val lowerStart: P2
    private val lowerDelta: P2
    private val lowerDir: P2

    init {
        val up = normal(beta) { u, v -> P2(u, v) }
        val down = normal(-beta) { u, v -> P2(u, v) }
        upperStart = P2(c1.u + r1 * up.u, c1.v + r1 * up.v)
        upperDelta = P2(c2.u + r2 * up.u - upperStart.u, c2.v + r2 * up.v - upperStart.v)
        upperDir = unit(upperDelta)
        lowerStart = P2(c2.u + r2 * down.u, c2.v + r2 * down.v)
        lowerDelta = P2(c1.u + r1 * down.u - lowerStart.u, c1.v + r1 * down.v - lowerStart.v)
        lowerDir = unit(lowerDelta)
    }

    private fun unit(d: P2): P2 {
        val length = sqrt(d.u * d.u + d.v * d.v).coerceAtLeast(1e-9f)
        return P2(d.u / length, d.v / length)
    }

    private inline fun <T> normal(angle: Float, emit: (Float, Float) -> T): T {
        // Unit vector at [angle] measured from the c1→c2 direction.
        val c = cos(angle)
        val s = sin(angle)
        return emit(c * ux - s * uy, c * uy + s * ux)
    }

    /**
     * Identical links repeat every pitch. Within one pitch the links on a
     * straight translate together and those on a sprocket rotate together.
     * Only a link crossing a tangent needs a transform of its own.
     */
    internal fun linkRuns(count: Int): List<IntRange> {
        val pitch = length / count
        val cuts = sortedSetOf(0, count)
        for (boundary in listOf(straight, straight + arc2, 2f * straight + arc2)) {
            val i = (boundary / pitch).toInt().coerceIn(0, count - 1)
            cuts += i
            cuts += i + 1
        }
        return cuts.zipWithNext { start, end -> start until end }
    }

    /** Point and unit travel direction at distance [s] along the loop. */
    fun at(s: Float): Pair<P2, P2> = sample(s) { u, v, du, dv -> P2(u, v) to P2(du, dv) }

    /** The rig consumes the four coordinates directly, without a pair or points for each link. */
    internal inline fun <T> sample(s: Float, emit: (Float, Float, Float, Float) -> T): T {
        var x = s % length
        if (x < 0f) x += length
        return when {
            x < straight -> {
                val t = x / straight
                emit(upperStart.u + upperDelta.u * t, upperStart.v + upperDelta.v * t, upperDir.u, upperDir.v)
            }
            x < straight + arc2 -> normal(beta - (x - straight) / r2) { u, v ->
                // Clockwise travel: the direction is the normal turned by −90°.
                emit(c2.u + r2 * u, c2.v + r2 * v, v, -u)
            }
            x < 2f * straight + arc2 -> {
                val t = (x - straight - arc2) / straight
                emit(lowerStart.u + lowerDelta.u * t, lowerStart.v + lowerDelta.v * t, lowerDir.u, lowerDir.v)
            }
            else -> normal(-beta - (x - 2f * straight - arc2) / r1) { u, v ->
                emit(c1.u + r1 * u, c1.v + r1 * v, v, -u)
            }
        }
    }
}

/**
 * The player action of an upright player piano c. 1910, in piano space (see [PlayerPianoDesign]),
 * laid out the way real ones are built (White, *The Player Piano Up-To-Date*, 1914; Reblitz,
 * *Player Piano*):
 *
 * - **Spoolbox** above the keys, centred: the music roll on the upper chucks, the take-up spool
 *   below, the paper pulled down over the brass tracker bar (88 holes, 9 to the inch).
 * - **Tubing** from the back of the tracker bar to the primary valve block just below the
 *   spoolbox.
 * - **Stack** in front of the piano action, above the keys: two decks of 44 striking pneumatics
 *   on their secondary-valve chests, with the bleed screws along each chest front. A collapsing
 *   pneumatic lifts its wippen through a finger hidden behind the chest; the key, relieved of the
 *   action's weight, tips down by itself.
 * - **Air motor** beside the spoolbox: five pneumatics with slide valves on a crankshaft, driving
 *   the take-up spool through a chain. **Tempo box** (governor bellows, knife valve, tempo scale)
 *   on the other side. **Sustain pneumatic** at the bass end of the stack lifts every damper.
 * - **Wind**: two exhausters, one per treadle, under the pumper shelf in the lower case, pulled
 *   by pitman rods; a spring-loaded reservoir above the shelf; wind trunks up the case sides.
 *
 * The piano action behind the stack (hammers, dampers, strings, gold plate) is the ordinary
 * upright action; its hammer heads show above the stack either side of the spoolbox.
 */
object PlayerPianoMechanism {
    // ---- Piano action and strings -----------------------------------------------------------
    const val STRING_Z = -0.27f
    const val BASS_STRING_Z = -0.256f
    private val bassSlope = tan(Math.toRadians(14.0).toFloat())
    const val BASS_NOTES = 20
    private const val UNDAMPED_TOP_NOTES = 18

    const val HAMMER_PIVOT_Y = 0.86f
    const val HAMMER_PIVOT_Z = -0.15f
    private val HAMMER_HEAD = V3(0f, 0.175f, -0.035f)
    private const val HAMMER_FELT_DEPTH = 0.026f
    val HAMMER_FELT_FRONT = V3(0f, HAMMER_HEAD.y, HAMMER_HEAD.z - 0.018f - HAMMER_FELT_DEPTH / 2f)

    const val DAMPER_PIVOT_Y = 0.94f
    val DAMPER_HEAD = V3(0f, 0.165f, -0.064f)
    private const val DAMPER_FELT_FRONT = -0.0055f
    const val DAMPER_LIFT_DEGREES = 8f

    // ---- Stack -------------------------------------------------------------------------------
    /** Top surfaces of the two secondary-valve chests (decks). */
    val DECK_TOP_Y = floatArrayOf(0.835f, 0.905f)
    const val DECK_THICKNESS = 0.025f
    const val DECK_FRONT_Z = -0.015f
    const val DECK_BACK_Z = -0.145f
    const val STACK_HALF_WIDTH = 0.594f
    const val PNEUMATIC_HINGE_Z = -0.115f
    const val PNEUMATIC_DEPTH = 0.095f
    const val PNEUMATIC_WIDTH = 0.024f
    /** A pneumatic at rest stands open about 13° (22 mm at the front); playing closes it to 2°. */
    const val PNEUMATIC_OPEN_DEGREES = 13f
    const val PNEUMATIC_CLOSED_DEGREES = 2f
    private const val COLUMNS = PianoKeyboardGeometry.KEY_COUNT / 2

    /** Primary valve block under the spoolbox, fed by the tracker-bar tubes. */
    val PRIMARY_MIN = V3(-0.255f, 0.942f, -0.14f)
    val PRIMARY_MAX = V3(0.255f, 1.0f, -0.03f)

    /** Sustain pneumatic at the bass end of the stack, hammer-rail (soft) pneumatic at the treble. */
    val SUSTAIN = BellowsSpec(V3(-0.645f, DECK_TOP_Y[0], -0.115f), 0.06f, 0.10f, 3f, 16f)
    val SOFT = BellowsSpec(V3(0.645f, DECK_TOP_Y[0], -0.115f), 0.06f, 0.10f, 3f, 16f)
    val DAMPER_LIFT_TOP = V3(-0.645f, 0.985f, -0.09f)

    // ---- Spoolbox drive ----------------------------------------------------------------------
    const val TRANSMISSION_X = 0.205f
    const val TAKE_UP_SPROCKET_TEETH = 32
    const val MOTOR_SPROCKET_TEETH = 9
    // 78 equal pitches close the loop between these axle centres, including both tangent arcs.
    // Derive both pitch circles from that pitch so each turn moves a whole number of teeth.
    const val CHAIN_LINKS = 78
    const val CHAIN_PITCH = 0.007860602f
    val TAKE_UP_SPROCKET_RADIUS = CHAIN_PITCH * TAKE_UP_SPROCKET_TEETH / (2f * PI.toFloat())
    val MOTOR_SPROCKET_RADIUS = CHAIN_PITCH * MOTOR_SPROCKET_TEETH / (2f * PI.toFloat())

    // ---- Air motor (right of the spoolbox) ---------------------------------------------------
    val CRANKSHAFT_CENTER = V3(0f, 1.276f, -0.03f)
    const val CRANK_THROW = 0.012f
    const val MOTOR_PNEUMATICS = 5
    private const val MOTOR_FIRST_X = 0.31f
    private const val MOTOR_SPACING = 0.066f
    const val MOTOR_CRANK_END_X = 0.60f
    const val MOTOR_LID_DEPTH = 0.09f
    const val MOTOR_LID_WIDTH = 0.052f
    const val MOTOR_HINGE_Y = 1.12f
    const val MOTOR_HINGE_Z = -0.115f
    private const val MOTOR_ROD_ATTACH_Y = 0.011f
    private const val MOTOR_REST_DEGREES = 12f
    const val ECCENTRIC_THROW = 0.004f
    const val SLIDE_VALVE_Z = -0.006f
    const val VALVE_ROD_LENGTH = 0.165f
    val VALVE_EYE = V3(0f, 0.01f, 0f)

    // ---- Tempo box (left of the spoolbox) ----------------------------------------------------
    val GOVERNOR = BellowsSpec(V3(-0.44f, 1.13f, -0.115f), 0.13f, 0.10f, 5f, 11f)
    val TEMPO_DIAL = V3(-0.44f, 1.262f, -0.004f)
    const val TEMPO_DIAL_RADIUS = 0.034f
    val KNIFE_VALVE = V3(-0.44f, 1.112f, -0.008f)
    const val KNIFE_VALVE_TRAVEL = 0.03f

    // ---- Wind supply (lower case) ------------------------------------------------------------
    const val SHELF_Y = 0.40f
    const val SHELF_THICKNESS = 0.03f
    /** Exhausters hang under the pumper shelf and open downwards; closing them pumps. */
    val EXHAUSTERS =
        listOf(-1f, 1f).map { side ->
            BellowsSpec(V3(side * 0.27f, SHELF_Y, -0.31f), 0.24f, 0.24f, 3f, 20f)
        }
    /** The reservoir sits on the shelf, held open by two coil springs against the vacuum. */
    val RESERVOIR = BellowsSpec(V3(0f, SHELF_Y + SHELF_THICKNESS, -0.31f), 0.34f, 0.22f, 5f, 14f)
    val TREADLE_HINGES = listOf(V3(-0.20f, 0.06f, 0.02f), V3(0.20f, 0.06f, 0.02f))
    /** Treadle arm reaching back into the case, where the pitman rod hangs. */
    val TREADLE_ARM = V3(0f, 0.06f, -0.2f)
    /** The pin in the clevis below the moving board, measured from its rotation axis. */
    val EXHAUSTER_PITMAN = V3(0f, -0.013f, 0.15047606f)
    const val PITMAN_LENGTH = 0.2817626f

    fun exhausterPivot(foot: Int) = EXHAUSTERS[foot].hinge + V3(0f, -0.007f, 0f)

    fun pitmanGrip(foot: Int, degrees: Float): V3 {
        val p = exhausterPivot(foot)
        return V3(TREADLE_HINGES[foot].x, p.y, p.z) + rotateX(EXHAUSTER_PITMAN, degrees)
    }

    /** Close the four-bar linkage using the length of the steel rod and the current arm tip. */
    fun exhausterAngle(foot: Int, arm: V3): Float {
        val h = exhausterPivot(foot)
        val dy = h.y - arm.y
        val dz = h.z - arm.z
        val d = sqrt(dy * dy + dz * dz)
        val r = EXHAUSTER_PITMAN.length()
        val sine = (d * d + r * r - PITMAN_LENGTH * PITMAN_LENGTH) / (2f * d * r)
        val angle = asin(sine.coerceIn(-1f, 1f)) + atan2(dz, dy) + atan2(EXHAUSTER_PITMAN.y, EXHAUSTER_PITMAN.z)
        return angle * (180f / PI.toFloat())
    }

    fun index(midi: Int): Int = midi - PianoKeyboardGeometry.FIRST_MIDI

    /** Hammers and strings run evenly across, with a gap for the plate strut after the bass. */
    fun hammerX(midi: Int): Float {
        val i = index(midi)
        return if (i < BASS_NOTES) {
            -0.60f + i * (0.27f / (BASS_NOTES - 1))
        } else {
            -0.295f + (i - BASS_NOTES) * (0.895f / (PianoKeyboardGeometry.KEY_COUNT - 1 - BASS_NOTES))
        }
    }

    fun hasDamper(midi: Int): Boolean = index(midi) < PianoKeyboardGeometry.KEY_COUNT - UNDAMPED_TOP_NOTES

    /** Front face of the strings a note's hammer meets (the bass is overstrung in front). */
    fun stringFrontZ(midi: Int): Float =
        if (index(midi) < BASS_NOTES) BASS_STRING_Z + bassStringRadius(index(midi)) else STRING_Z + trebleStringRadius(index(midi))

    fun hammerPivot(midi: Int) = V3(hammerX(midi), HAMMER_PIVOT_Y, HAMMER_PIVOT_Z)

    /** Overstrung bass courses run diagonally down towards the centre of the plate. */
    fun strikeHeight(midi: Int): Float {
        val r = HAMMER_FELT_FRONT.length()
        val dz = stringFrontZ(midi) - HAMMER_PIVOT_Z
        return HAMMER_PIVOT_Y + sqrt(r * r - dz * dz)
    }

    fun stringX(midi: Int, y: Float) =
        hammerX(midi) + if (index(midi) < BASS_NOTES) (strikeHeight(midi) - y) * bassSlope else 0f

    /** Centre the damper on its course up at the resting felt, including the bass offset. */
    fun damperPivot(midi: Int) = V3(
        stringX(midi, DAMPER_PIVOT_Y + DAMPER_HEAD.y),
        DAMPER_PIVOT_Y,
        stringFrontZ(midi) - DAMPER_HEAD.z - DAMPER_FELT_FRONT,
    )

    /** Notes alternate between the decks, so each column holds a semitone pair. */
    fun pneumaticDeck(midi: Int): Int = index(midi) % 2

    fun pneumaticHinge(midi: Int): V3 {
        val column = index(midi) / 2
        val x = -STACK_HALF_WIDTH + column * (2f * STACK_HALF_WIDTH / (COLUMNS - 1))
        return V3(x, DECK_TOP_Y[pneumaticDeck(midi)], PNEUMATIC_HINGE_Z)
    }

    /** Lid angle (front up, degrees) of a pneumatic [collapse] of the way closed. */
    fun pneumaticDegrees(collapse: Float): Float =
        PNEUMATIC_OPEN_DEGREES + (PNEUMATIC_CLOSED_DEGREES - PNEUMATIC_OPEN_DEGREES) * collapse.coerceIn(0f, 1f)

    /** Swing about +X (negative, towards the strings) that lands this note's felt on its string. */
    fun strikeDegrees(midi: Int): Float {
        val target = stringFrontZ(midi) - HAMMER_PIVOT_Z
        val angle = asin(target / HAMMER_FELT_FRONT.length()) - atan2(HAMMER_FELT_FRONT.z, HAMMER_FELT_FRONT.y)
        return angle * (180f / PI.toFloat())
    }

    fun hammerFeltFrontZ(
        midi: Int,
        degrees: Float,
    ): Float = HAMMER_PIVOT_Z + rotateX(HAMMER_FELT_FRONT, degrees).z

    fun damperFeltFrontZ(
        midi: Int,
        degrees: Float,
    ): Float = damperPivot(midi).z + rotateX(DAMPER_HEAD + V3(0f, 0f, DAMPER_FELT_FRONT), degrees).z

    // ---- Motor kinematics --------------------------------------------------------------------

    fun motorX(k: Int): Float = MOTOR_FIRST_X + k * MOTOR_SPACING

    fun motorLidHinge(k: Int): V3 = V3(motorX(k), MOTOR_HINGE_Y, MOTOR_HINGE_Z)

    /** Crank pin of motor pneumatic [k] with the shaft turned by [radians] about +X. */
    fun crankPin(
        k: Int,
        radians: Float,
    ): V3 {
        val a = radians + k * 2f * PI.toFloat() / MOTOR_PNEUMATICS
        return V3(motorX(k), CRANKSHAFT_CENTER.y - CRANK_THROW * cos(a), CRANKSHAFT_CENTER.z - CRANK_THROW * sin(a))
    }

    /** Where pneumatic [k]'s connecting rod grips its lid, with the lid open [degrees]. */
    fun motorLidAttach(
        k: Int,
        degrees: Float,
    ): V3 = motorLidHinge(k) + rotateX(V3(0f, MOTOR_ROD_ATTACH_Y, MOTOR_LID_DEPTH * 0.9f), -degrees)

    /** Connecting-rod length: the rod holds the lid at its rest angle with the pin level with the shaft. */
    val MOTOR_ROD_LENGTH: Float =
        (V3(0f, CRANKSHAFT_CENTER.y, CRANKSHAFT_CENTER.z) - V3(0f, motorLidAttach(0, MOTOR_REST_DEGREES).y, motorLidAttach(0, MOTOR_REST_DEGREES).z)).length()

    /** The lid angle that keeps the connecting rod at its length for this crank position. */
    fun motorLidDegrees(
        k: Int,
        crankRadians: Float,
    ): Float {
        // Cosine rule for the triangle hinge–pin–eye. The open lid is the lower of
        // the two possible intersections. This runs five times per moving frame.
        val pin = crankPin(k, crankRadians) - motorLidHinge(k)
        val z = MOTOR_LID_DEPTH * 0.9f
        val r = sqrt(MOTOR_ROD_ATTACH_Y * MOTOR_ROD_ATTACH_Y + z * z)
        val d = pin.length()
        val cosine = (d * d + r * r - MOTOR_ROD_LENGTH * MOTOR_ROD_LENGTH) / (2f * r * d)
        val angle = atan2(z, MOTOR_ROD_ATTACH_Y) - atan2(pin.z, pin.y) - acos(cosine.coerceIn(-1f, 1f))
        return angle * (180f / PI.toFloat())
    }

    /** Eccentric of pneumatic [k]'s slide valve, a quarter turn ahead of its crank. */
    fun eccentric(
        k: Int,
        radians: Float,
    ): V3 {
        val a = radians + k * 2f * PI.toFloat() / MOTOR_PNEUMATICS + PI.toFloat() / 2f
        return V3(motorX(k) + 0.02f, CRANKSHAFT_CENTER.y - ECCENTRIC_THROW * cos(a), CRANKSHAFT_CENTER.z - ECCENTRIC_THROW * sin(a))
    }

    fun slideValve(
        k: Int,
        radians: Float,
    ): V3 {
        val pin = eccentric(k, radians)
        val dz = pin.z - SLIDE_VALVE_Z
        val rise = sqrt(VALVE_ROD_LENGTH * VALVE_ROD_LENGTH - dz * dz)
        return V3(pin.x, pin.y - rise - VALVE_EYE.y, SLIDE_VALVE_Z)
    }

    /** The roller chain from the motor sprocket down to the take-up spool sprocket, in (y, z). */
    val CHAIN: BeltLoop =
        BeltLoop(
            P2(PlayerPianoDesign.BOTTOM_SPOOL_CENTER.y, PlayerPianoDesign.BOTTOM_SPOOL_CENTER.z),
            TAKE_UP_SPROCKET_RADIUS,
            P2(CRANKSHAFT_CENTER.y, CRANKSHAFT_CENTER.z),
            MOTOR_SPROCKET_RADIUS,
        )

    fun rotateX(
        v: V3,
        degrees: Float,
    ): V3 {
        val a = degrees * PI.toFloat() / 180f
        val c = cos(a)
        val s = sin(a)
        return V3(v.x, v.y * c - v.z * s, v.y * s + v.z * c)
    }

    private fun bassStringRadius(i: Int) = 0.0022f - i * 0.00004f

    private fun trebleStringRadius(i: Int) = 0.00075f - (i - BASS_NOTES) * 0.000004f

    // ---- Static geometry -------------------------------------------------------------------

    fun buildStatic(meshes: MeshSet) {
        buildStringsAndPlate(meshes)
        buildActionRails(meshes)
        buildStack(meshes)
        buildTubing(meshes)
        buildSpoolbox(meshes)
        buildMotorFrame(meshes)
        buildTempoBox(meshes)
        buildWindSupply(meshes)
        PlayerPianoWindwork.build(meshes)
        PlayerPianoCounter.build(meshes)
        PlayerPianoGears.buildStatic(meshes)
    }

    private fun buildStringsAndPlate(meshes: MeshSet) {
        val spruce = meshes.of(SaloonMaterial.SPRUCE)
        val gold = meshes.of(SaloonMaterial.CAST_GOLD)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val copper = meshes.of(SaloonMaterial.COPPER)
        val felt = meshes.of(SaloonMaterial.FELT_GREEN)

        spruce.roundedBox(V3(0f, 0.97f, -0.318f), V3(1.36f, 0.76f, 0.008f), 0f, grain = GrainAxis.Y)
        gold.roundedBox(V3(0f, 1.255f, -0.292f), V3(1.36f, 0.09f, 0.02f), 0.01f)
        gold.roundedBox(V3(0f, 0.625f, -0.292f), V3(1.36f, 0.07f, 0.02f), 0.01f)
        for (x in listOf(-0.655f, 0.655f)) gold.roundedBox(V3(x, 0.94f, -0.292f), V3(0.05f, 0.66f, 0.02f), 0.01f)
        gold.roundedBox(V3(-0.313f, 0.94f, -0.29f), V3(0.022f, 0.62f, 0.024f), 0.008f)
        gold.roundedBox(V3(0.16f, 0.94f, -0.29f), V3(0.018f, 0.62f, 0.022f), 0.006f, rotation = Rot3.aboutZ(-6f))
        for (x in listOf(-0.62f, -0.313f, 0.16f, 0.62f)) {
            for (y in listOf(0.66f, 1.22f)) {
                steel.lathe(V3(x, y, -0.282f), listOf(0.008f to 0f, 0.008f to 0.004f, 0.005f to 0.007f, 0f to 0.008f), 10, Rot3.aboutX(90f))
            }
        }
        // Two bearing heights for the crossed courses. Each string continues past the
        // pressure bar to its own staggered tuning pin. The hitch rail captures both layers.
        val barY = 1.212f
        gold.roundedBox(V3(-0.503f, barY, -0.271f), V3(0.315f, 0.008f, 0.029f), 0.002f)
        gold.roundedBox(V3(0.155f, barY, -0.276f), V3(0.935f, 0.008f, 0.012f), 0.002f)
        felt.roundedBox(V3(0f, 0.657f, -0.267f), V3(1.24f, 0.012f, 0.030f), 0.002f)

        for (midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI) {
            val i = index(midi)
            val bass = i < BASS_NOTES
            val strings = if (i < 8) 1 else if (bass) 2 else 3
            val wire = if (bass) copper else steel
            val radius = if (bass) bassStringRadius(i) else trebleStringRadius(i)
            val z = if (bass) BASS_STRING_Z else STRING_Z
            for (k in 0 until strings) {
                val indexInCourse = k - (strings - 1) / 2f
                val dx = indexInCourse * if (bass) 0.0045f else 0.0029f
                val bearing = V3(stringX(midi, barY) + dx, barY, z)
                val pinY = 1.228f + (i % 2) * 0.030f + k * 0.008f
                val px = stringX(midi, barY) + indexInCourse * 0.0045f
                tube(wire, V3(stringX(midi, 0.66f) + dx, 0.66f, z), bearing, radius, 5)
                tube(steel, bearing, V3(px, pinY, -0.265f), min(radius, 0.0009f), 4)
                steel.lathe(V3(px, pinY, -0.283f), listOf(0.0028f to 0f, 0.0028f to 0.022f, 0.0035f to 0.024f, 0f to 0.026f), 6, Rot3.aboutX(90f))
            }
        }
    }

    /** Action brackets, the felt hammer-rest rail in front of the shanks, the damper lift rail. */
    private fun buildActionRails(meshes: MeshSet) {
        val iron = meshes.of(SaloonMaterial.IRON)
        val maple = meshes.of(SaloonMaterial.MAPLE)
        val felt = meshes.of(SaloonMaterial.FELT_GREEN)
        val steel = meshes.of(SaloonMaterial.STEEL)
        for (x in listOf(-0.64f, -0.313f, 0.64f)) {
            iron.roundedBox(V3(x, 0.93f, -0.19f), V3(0.016f, 0.26f, 0.05f), 0.004f)
        }
        maple.roundedBox(V3(0f, 0.975f, -0.158f), V3(1.30f, 0.016f, 0.01f), 0.003f, grain = GrainAxis.X)
        felt.roundedBox(V3(0f, 0.975f, -0.165f), V3(1.30f, 0.014f, 0.004f), 0.0015f, grain = GrainAxis.X)
        maple.roundedBox(V3(0f, 0.845f, -0.17f), V3(1.30f, 0.022f, 0.03f), 0.004f, grain = GrainAxis.X)
        steel.lathe(V3(-0.65f, 0.95f, -0.215f), listOf(0.004f to 0f, 0.004f to 1.30f), 8, Rot3.aboutZ(-90f))
    }

    /**
     * Two decks: the secondary-valve chest of each deck, a bleed screw for every pneumatic along
     * its front, and the fixed half of each pneumatic's black bellows cloth. The lids are moving
     * parts. The sustain and soft pneumatics stand at the two ends of the lower deck.
     */
    private fun buildStack(meshes: MeshSet) {
        val chest = meshes.of(SaloonMaterial.DARK_WOOD)
        val cloth = meshes.of(SaloonMaterial.LEATHER)
        val brass = meshes.of(SaloonMaterial.BRASS)
        for (top in DECK_TOP_Y) {
            chest.roundedBox(
                V3(0f, top - DECK_THICKNESS / 2f, (DECK_FRONT_Z + DECK_BACK_Z) / 2f),
                V3(2f * STACK_HALF_WIDTH + 0.04f, DECK_THICKNESS, DECK_FRONT_Z - DECK_BACK_Z),
                0.003f,
                grain = GrainAxis.X,
            )
            // Brass edge strip with the deck's bleed screws.
            brass.roundedBox(V3(0f, top - DECK_THICKNESS + 0.004f, DECK_FRONT_Z + 0.001f), V3(2f * STACK_HALF_WIDTH + 0.03f, 0.003f, 0.002f), 0f)
        }
        for (midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI) {
            val h = pneumaticHinge(midi)
            cloth.lathe(V3(h.x, h.y - DECK_THICKNESS / 2f, DECK_FRONT_Z), listOf(0.0028f to 0f, 0.0028f to 0.002f, 0f to 0.0025f), 8, Rot3.aboutX(90f))
            // Fixed lower half of the cloth: a low wedge rising toward the front.
            val w = PNEUMATIC_WIDTH * 0.92f / 2f
            val d = PNEUMATIC_DEPTH * 0.97f
            val rise = d * tan(Math.toRadians(PNEUMATIC_CLOSED_DEGREES + 1.0).toFloat()) + 0.004f
            cloth.quad(V3(h.x - w, h.y, h.z + d), V3(h.x + w, h.y, h.z + d), V3(h.x + w, h.y + rise, h.z + d), V3(h.x - w, h.y + rise, h.z + d))
            for (side in listOf(-1f, 1f)) {
                cloth.tri(V3(h.x + side * w, h.y, h.z), V3(h.x + side * w, h.y, h.z + d), V3(h.x + side * w, h.y + rise, h.z + d))
            }
        }
        for (spec in listOf(SUSTAIN, SOFT)) {
            chest.roundedBox(
                V3(spec.hinge.x, spec.hinge.y - DECK_THICKNESS / 2f, (DECK_FRONT_Z + DECK_BACK_Z) / 2f),
                V3(spec.width + 0.012f, DECK_THICKNESS, DECK_FRONT_Z - DECK_BACK_Z),
                0.003f,
            )
        }
        // Primary valve block with a brass plate across its front.
        chest.roundedBox((PRIMARY_MIN + PRIMARY_MAX) * 0.5f, PRIMARY_MAX - PRIMARY_MIN, 0.004f, grain = GrainAxis.X)
        brass.roundedBox(V3(0f, (PRIMARY_MIN.y + PRIMARY_MAX.y) / 2f, PRIMARY_MAX.z + 0.001f), V3(0.30f, 0.022f, 0.003f), 0.002f)
        // Wooden manifold behind the decks joining the primaries to the secondary chests.
        chest.roundedBox(V3(0f, (DECK_TOP_Y[0] + PRIMARY_MIN.y) / 2f - 0.02f, DECK_BACK_Z - 0.006f), V3(0.20f, PRIMARY_MIN.y - DECK_TOP_Y[0] + 0.03f, 0.012f), 0.003f)
    }

    private val trackerY = PlayerPianoDesign.BOTTOM_EDGE.y + PlayerPianoDesign.ROLL_HEIGHT * 0.175f

    /** Four depth planes of eleven steps per side keep the tubes separate behind the spool. */
    fun trackerTube(lane: Int): List<V3> {
        val half = PianoKeyboardGeometry.KEY_COUNT / 2
        val side = if (lane < half) -1f else 1f
        val j = if (side < 0f) half - 1 - lane else lane - half
        val col = j / 4
        val z = -0.067f - 0.006f * (j % 4)
        val holeX = (lane - half + 0.5f) * TRACKER_HOLE_PITCH
        val y = trackerY - 0.004f * (11 - col)
        val x = side * (0.175f + col * 0.005f)
        return listOf(
            V3(holeX, trackerY, -0.008f), V3(holeX, trackerY, z),
            V3(holeX, y + 0.003f, z), V3(holeX + side * 0.003f, y, z),
            V3(x - side * 0.004f, y, z), V3(x, y - 0.004f, z), V3(x, PRIMARY_MAX.y, z),
        )
    }

    private fun buildTubing(meshes: MeshSet) {
        val rubber = meshes.of(SaloonMaterial.RUBBER)
        val brass = meshes.of(SaloonMaterial.BRASS)
        brass.roundedBox(V3(0f, trackerY, 0.002f), V3(0.326f, 0.014f, 0.020f), 0.002f)
        for (lane in 0 until PianoKeyboardGeometry.KEY_COUNT) {
            val run = trackerTube(lane)
            run.zipWithNext { a, b -> tube(rubber, a, b, 0.0011f, 5) }
            tube(brass, run.last(), run.last() + V3(0f, 0.006f, 0f), 0.0019f, 6)
        }
    }

    /** Real 88-note tracker-bar spacing: nine holes to the inch. */
    const val TRACKER_HOLE_PITCH = 0.0254f / 9f

    private fun buildSpoolbox(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val roll = PlayerPianoDesign
        val y0 = roll.BOTTOM_SPOOL_CENTER.y - 0.045f
        val y1 = roll.TOP_SPOOL_CENTER.y + 0.045f
        trim.roundedBox(V3(0f, (y0 + y1) / 2f, -0.096f), V3(roll.ROLL_BOX_HALF_WIDTH * 2f, y1 - y0, 0.01f), 0.002f)
        val bearingX = roll.ROLL_WIDTH / 2f + 0.02f
        for (edge in listOf(roll.TOP_EDGE, roll.BOTTOM_EDGE)) {
            val p = edge + V3(-bearingX, 0f, -roll.GUIDE_RADIUS)
            steel.lathe(p, listOf(roll.GUIDE_RADIUS to 0f, roll.GUIDE_RADIUS to 2f * bearingX), 16, Rot3.aboutZ(-90f))
        }
        for (side in listOf(-1f, 1f)) {
            // Spool bearings and the outer frame of the spoolbox.
            brass.roundedBox(V3(side * bearingX, (y0 + y1) / 2f, -0.01f), V3(0.006f, y1 - y0, 0.058f), 0.002f)
            for (y in listOf(y0 + 0.024f, y1 - 0.024f)) {
                brass.roundedBox(V3(side * bearingX, y, -0.065f), V3(0.008f, 0.016f, 0.054f), 0.001f, steps = 1)
            }
            for (spool in listOf(roll.TOP_SPOOL_CENTER, roll.BOTTOM_SPOOL_CENTER)) {
                val axle = spool + V3(side * (roll.ROLL_WIDTH / 2f), 0f, 0f)
                steel.lathe(axle, listOf(0.004f to 0f, 0.004f to 0.031f), 10, Rot3.aboutZ(-side * 90f))
                brass.lathe(axle + V3(0.014f * side, 0f, 0f), listOf(0.009f to 0f, 0.009f to 0.012f, 0.006f to 0.014f), 14, Rot3.aboutZ(-side * 90f))
            }
            brass.roundedBox(V3(side * roll.ROLL_BOX_HALF_WIDTH, (y0 + y1) / 2f, -0.025f), V3(0.012f, y1 - y0 + 0.01f, 0.05f), 0.003f)
            // Chucks: the spring-loaded cone on the left, the rewind drive spindle on the right.
            brass.lathe(
                roll.TOP_SPOOL_CENTER + V3(side * (roll.ROLL_WIDTH / 2f + 0.018f), 0f, 0f),
                listOf(0.009f to 0f, 0.009f to 0.006f, 0.004f to 0.012f),
                16,
                Rot3.aboutZ(side * 90f),
            )
        }
        // Take-up spool axle out to the transmission, and the play/reroll shift lever.
        steel.lathe(V3(roll.ROLL_WIDTH / 2f, roll.BOTTOM_SPOOL_CENTER.y, roll.BOTTOM_SPOOL_CENTER.z), listOf(0.004f to 0f, 0.004f to TRANSMISSION_X - roll.ROLL_WIDTH / 2f + 0.01f), 10, Rot3.aboutZ(-90f))
        brass.roundedBox(V3(0.228f, 1.17f, -0.005f), V3(0.006f, 0.09f, 0.006f), 0.002f, rotation = Rot3.aboutZ(-8f))
        brass.lathe(V3(0.234f, 1.214f, -0.005f), listOf(0f to 0f, 0.007f to 0.004f, 0.007f to 0.009f, 0f to 0.013f), 12)
        // Brass tempo-scale lip along the bottom of the spoolbox.
        brass.roundedBox(V3(0f, y0 - 0.004f, 0.0f), V3(roll.ROLL_BOX_HALF_WIDTH * 2f, 0.008f, 0.012f), 0.002f)
    }

    /** Motor chest and bearings; the crankshaft, lids and valves are moving parts. */
    private fun buildMotorFrame(meshes: MeshSet) {
        val chest = meshes.of(SaloonMaterial.DARK_WOOD)
        val iron = meshes.of(SaloonMaterial.IRON)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val cloth = meshes.of(SaloonMaterial.LEATHER)
        val first = motorX(0)
        val last = motorX(MOTOR_PNEUMATICS - 1)
        chest.roundedBox(
            V3((first + last) / 2f + 0.01f, MOTOR_HINGE_Y - 0.02f, (DECK_FRONT_Z + DECK_BACK_Z) / 2f + 0.004f),
            V3(last - first + MOTOR_LID_WIDTH + 0.04f, 0.04f, DECK_FRONT_Z - DECK_BACK_Z + 0.008f),
            0.004f,
            grain = GrainAxis.X,
        )
        // The valve plate on the chest front, with a port for each slide.
        brass.roundedBox(V3((first + last) / 2f + 0.02f, MOTOR_HINGE_Y - 0.02f, SLIDE_VALVE_Z - 0.004f), V3(last - first + 0.05f, 0.032f, 0.003f), 0.001f)
        for (k in 0 until MOTOR_PNEUMATICS) {
            val h = motorLidHinge(k)
            // A slide works between two guide rails on a ported faceplate.
            val port = V3(h.x + 0.02f, h.y - 0.018f, SLIDE_VALVE_Z - 0.0025f)
            cloth.roundedBox(port, V3(0.011f, 0.018f, 0.0008f))
            for (side in listOf(-1f, 1f)) {
                brass.roundedBox(port + V3(side * 0.0105f, 0f, 0.0025f), V3(0.004f, 0.032f, 0.006f), 0.0008f, steps = 1)
            }
        }
        // Cast bearing standards carrying the crankshaft, and its outboard bearing at the chain.
        for (x in listOf(first - 0.04f, last + 0.04f, TRANSMISSION_X + 0.02f)) {
            iron.roundedBox(V3(x, (CRANKSHAFT_CENTER.y + MOTOR_HINGE_Y) / 2f - 0.01f, CRANKSHAFT_CENTER.z), V3(0.014f, CRANKSHAFT_CENTER.y - MOTOR_HINGE_Y + 0.03f, 0.024f), 0.004f)
            brass.lathe(V3(x - 0.01f, CRANKSHAFT_CENTER.y, CRANKSHAFT_CENTER.z), listOf(0.009f to 0f, 0.009f to 0.02f), 14, Rot3.aboutZ(-90f))
        }
    }

    /** Governor chest, the spring frame above the governor bellows, the knife-valve slot. */
    private fun buildTempoBox(meshes: MeshSet) {
        val chest = meshes.of(SaloonMaterial.DARK_WOOD)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val iron = meshes.of(SaloonMaterial.IRON)
        val g = GOVERNOR
        chest.roundedBox(V3(g.hinge.x, g.hinge.y - 0.02f, (DECK_FRONT_Z + DECK_BACK_Z) / 2f), V3(g.width + 0.06f, 0.04f, DECK_FRONT_Z - DECK_BACK_Z), 0.004f)
        brass.roundedBox(V3(KNIFE_VALVE.x, KNIFE_VALVE.y, KNIFE_VALVE.z - 0.002f), V3(KNIFE_VALVE_TRAVEL * 2f + 0.03f, 0.012f, 0.002f), 0.001f)
        // Spring bracket above the bellows front.
        iron.roundedBox(V3(g.hinge.x, g.hinge.y + 0.075f, g.hinge.z + g.depth * 0.8f), V3(0.05f, 0.006f, 0.03f), 0.002f)
        iron.roundedBox(V3(g.hinge.x - 0.03f, g.hinge.y + 0.04f, g.hinge.z + g.depth * 0.8f), V3(0.006f, 0.075f, 0.006f), 0.002f)
        PlayerPianoDesign.gauge(meshes, TEMPO_DIAL, TEMPO_DIAL_RADIUS)
        brass.lathe(TEMPO_DIAL + V3(0f, 0f, -0.02f), listOf(0.009f to 0f, 0.009f to 0.021f), 14, Rot3.aboutX(90f))
        // Tempo dial post.
        iron.roundedBox(V3(TEMPO_DIAL.x, (TEMPO_DIAL.y + g.hinge.y) / 2f, TEMPO_DIAL.z - 0.02f), V3(0.012f, TEMPO_DIAL.y - g.hinge.y, 0.01f), 0.003f)
    }

    /** Pumper shelf, exhauster valves and the wind trunks up both sides to the stack and motor. */
    private fun buildWindSupply(meshes: MeshSet) {
        val wood = meshes.of(SaloonMaterial.DARK_WOOD)
        val rubber = meshes.of(SaloonMaterial.RUBBER)
        val iron = meshes.of(SaloonMaterial.IRON)
        wood.roundedBox(V3(0f, SHELF_Y + SHELF_THICKNESS / 2f, -0.20f), V3(1.04f, SHELF_THICKNESS, 0.24f), 0.004f, grain = GrainAxis.X)
        for (x in listOf(-0.53f, 0.53f)) iron.roundedBox(V3(x, (SHELF_Y + 0.12f) / 2f, -0.20f), V3(0.02f, SHELF_Y - 0.12f, 0.03f), 0.003f)
        for (side in listOf(-1f, 1f)) {
            // Flanged wind-trunk sockets on the fixed shelf and diagonal shelf brackets.
            val brass = meshes.of(SaloonMaterial.BRASS)
            val seat = V3(side * 0.355f, SHELF_Y + SHELF_THICKNESS, -0.14f)

            tube(iron, V3(side * 0.53f, 0.236f, -0.20f), V3(side * 0.42f, SHELF_Y, -0.14f), 0.008f)
            val front = V3(side * 0.27f, SHELF_Y + 0.015f, -0.079f)
            brass.roundedBox(front, V3(0.192f, 0.020f, 0.003f), 0.001f, steps = 1)
            for (k in -2..2) {
                val p = front + V3(k * 0.041f, 0f, 0.0015f)
                iron.lathe(p, listOf(0.006f to 0f, 0.006f to 0.003f, 0.004f to 0.004f), 8, Rot3.aboutX(90f))
            }
            val path =
                listOf(
                    seat + V3(side * 0.018f, 0.052f, 0f),
                    V3(side * 0.402f, 0.482f, -0.14f),
                    V3(side * 0.431f, 0.495f, -0.149f),
                    V3(side * 0.50f, 0.524f, -0.20f),
                    V3(side * 0.50f, 0.62f, -0.318f),
                    V3(side * 0.665f, 0.70f, -0.30f),
                    V3(side * 0.665f, 0.80f, -0.17f),
                    V3(side * 0.62f, DECK_TOP_Y[0] - DECK_THICKNESS / 2f, DECK_BACK_Z + 0.01f),
                )
            path.zipWithNext { a, b -> tube(rubber, a, b, 0.014f) }
        }
        // The motor's own trunk continues up the treble side.
        listOf(
            V3(0.665f, 0.80f, -0.17f),
            V3(0.665f, 1.06f, -0.12f),
            V3(0.62f, MOTOR_HINGE_Y - 0.02f, -0.10f),
        ).zipWithNext { a, b -> tube(rubber, a, b, 0.011f) }
        // Governor hose behind the spoolbox to the motor chest.
        tube(rubber, V3(GOVERNOR.hinge.x + 0.06f, GOVERNOR.hinge.y - 0.03f, -0.13f), V3(motorX(0) - 0.03f, MOTOR_HINGE_Y - 0.03f, -0.13f), 0.008f)
    }

    /** A straight cylinder between two points. */
    fun tube(
        builder: MeshBuilder,
        a: V3,
        b: V3,
        radius: Float,
        segments: Int = 8,
    ) {
        val d = b - a
        val length = d.length()
        val tilt = Math.toDegrees(atan2(sqrt(d.x * d.x + d.z * d.z).toDouble(), d.y.toDouble())).toFloat()
        val yaw = Math.toDegrees(atan2(d.x.toDouble(), d.z.toDouble())).toFloat()
        val rotation = Rot3.aboutY(yaw) * Rot3.aboutX(tilt)
        builder.lathe(a, listOf(radius to 0f, radius to length), segments, rotation, capBottom = false, capTop = false)
    }

    // ---- Moving parts (built at their pivot, rest pose) -------------------------------------

    fun hammerWood(): MeshBuilder =
        MeshBuilder(0.3f).apply {
            tube(this, V3(0f, 0.012f, -0.004f), V3(0f, HAMMER_HEAD.y - 0.012f, HAMMER_HEAD.z + 0.004f), 0.0032f, 6)
            roundedBox(V3(0f, HAMMER_HEAD.y, HAMMER_HEAD.z + 0.002f), V3(0.0105f, 0.03f, 0.018f), 0.003f, steps = 1)
            roundedBox(V3(0f, 0f, 0.002f), V3(0.0105f, 0.024f, 0.03f), 0.003f, steps = 1)
        }

    fun hammerFelt(): MeshBuilder =
        MeshBuilder().apply {
            // The crown is the strike point. Flanks fall back from the wire on both sides.
            sectionX(HAMMER_FELT_FRONT, 0.0112f, listOf(
                0f to 0f, 0.005f to 0.0019f, 0.009f to 0.004f, 0.013f to 0.012f,
                0.013f to HAMMER_FELT_DEPTH, -0.013f to HAMMER_FELT_DEPTH,
                -0.013f to 0.012f, -0.009f to 0.004f, -0.005f to 0.001f,
            ))
        }

    fun damperWire(): MeshBuilder =
        MeshBuilder().apply { tube(this, V3(0f, 0.012f, 0f), DAMPER_HEAD + V3(0f, -0.012f, 0.008f), 0.0011f, 5) }

    fun damperWood(): MeshBuilder =
        MeshBuilder(0.3f).apply {
            roundedBox(DAMPER_HEAD + V3(0f, 0f, 0.004f), V3(0.0115f, 0.026f, 0.012f), 0.002f, steps = 1)
            roundedBox(V3.ZERO, V3(0.0105f, 0.03f, 0.02f), 0.002f, steps = 1)
        }

    fun damperFelt(): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(DAMPER_HEAD + V3(0f, 0f, DAMPER_FELT_FRONT + 0.004f), V3(0.0115f, 0.024f, 0.008f), 0.002f, steps = 1)
        }

    /** Moving board of a striking pneumatic, hinged at its back edge (the local origin). */
    fun pneumaticLid(): MeshBuilder =
        MeshBuilder(0.3f).apply {
            roundedBox(V3(0f, 0.0022f, PNEUMATIC_DEPTH / 2f), V3(PNEUMATIC_WIDTH, 0.0044f, PNEUMATIC_DEPTH), 0.0012f, steps = 1)
        }

    /** Upper half of a pneumatic's cloth, hanging under its lid; rides down as the lid closes. */
    fun pneumaticSkirt(): MeshBuilder =
        MeshBuilder().apply {
            val w = PNEUMATIC_WIDTH * 0.9f / 2f
            val d = PNEUMATIC_DEPTH * 0.96f
            val drop = 0.012f
            quad(V3(-w, -drop, d), V3(w, -drop, d), V3(w, 0f, d), V3(-w, 0f, d))
            for (side in listOf(-1f, 1f)) tri(V3(side * w, 0f, 0.004f), V3(side * w, -drop, d), V3(side * w, 0f, d))
        }

    /** A toothed sprocket in the YZ plane (turning about X), centred on its axle. */
    fun sprocket(
        radius: Float,
        teeth: Int,
        thickness: Float = 0.004f,
        center: V3 = V3.ZERO,
    ): MeshBuilder = MeshBuilder().also { addSprocket(it, radius, teeth, thickness, center) }

    private fun addSprocket(
        b: MeshBuilder,
        radius: Float,
        teeth: Int,
        thickness: Float,
        center: V3,
    ) {
        val root = radius - 0.003f
        val hub = min(0.008f, root * 0.5f)
        val axle = Rot3.aboutZ(-90f)
        val face = center + V3(-thickness / 2f, 0f, 0f)
        if (teeth < 16) {
            b.lathe(face, listOf(root to 0f, root to thickness), 24, axle)
        } else {
            val inner = root * 0.84f
            b.lathe(face, listOf(inner to 0f, root to 0f, root to thickness, inner to thickness, inner to 0f),
                40, axle, capBottom = false, capTop = false)
            for (k in 0 until 3) {
                b.roundedBox(center, V3(thickness * 0.8f, inner * 2.04f, 0.005f), rotation = Rot3.aboutX(k * 60f))
            }
        }
        b.lathe(center + V3(-thickness, 0f, 0f), listOf(hub to 0f, hub to thickness * 2f), 16, Rot3.aboutZ(-90f))
        for (k in 0 until teeth) {
            val r = Rot3.aboutX(360f * k / teeth)
            PlayerPianoGears.tooth(b, center, r, thickness, root, root + 0.005f, 2f * PI.toFloat() * radius / teeth)
        }
    }

    /** One link of the roller chain, lying along +Y. */
    fun chainLink(): MeshBuilder =
        MeshBuilder().apply {
            val h = CHAIN_PITCH * 0.5f
            val plate = listOf(
                -h to -0.0021f, h to -0.0021f, h + 0.001f to -0.0008f, h + 0.001f to 0.0008f,
                h to 0.0021f, -h to 0.0021f, -h - 0.001f to 0.0008f, -h - 0.001f to -0.0008f,
            )
            for (side in listOf(-1f, 1f)) sectionX(V3(side * 0.003f, 0f, 0f), 0.0012f, plate)
            lathe(V3(-0.0035f, CHAIN_PITCH / 2f, 0f), listOf(0.0017f to 0f, 0.0017f to 0.007f), 8, Rot3.aboutZ(-90f))
        }

    /** Crankshaft along X with five throws 72° apart and the motor sprocket at its spoolbox end. */
    fun crankshaft(): MeshBuilder =
        MeshBuilder().apply {
            val from = TRANSMISSION_X - CRANKSHAFT_CENTER.x
            val to = MOTOR_CRANK_END_X
            // Each pair of webs replaces the centre shaft across its throw. A through-shaft
            // would pass through the big end of every connecting rod on each return stroke.
            val along = Rot3.aboutZ(-90f)
            var journalStart = from
            for (k in 0 until MOTOR_PNEUMATICS) {
                val x = motorX(k)
                lathe(V3(journalStart, 0f, 0f), listOf(0.0045f to 0f, 0.0045f to x - 0.009f - journalStart), 10, along)
                journalStart = x + 0.009f
                val r = Rot3.aboutX(360f * k / MOTOR_PNEUMATICS)
                for (dx in listOf(-0.009f, 0.009f)) {
                    roundedBox(V3(x + dx, 0f, 0f) + r.apply(V3(0f, -CRANK_THROW / 2f, 0f)), V3(0.004f, CRANK_THROW + 0.012f, 0.012f), 0.0018f, rotation = r)
                }
                lathe(V3(x - 0.009f, 0f, 0f) + r.apply(V3(0f, -CRANK_THROW, 0f)), listOf(0.0032f to 0f, 0.0032f to 0.018f), 8, Rot3.aboutZ(-90f))
                lathe(V3(x - 0.005f, 0f, 0f) + r.apply(V3(0f, -CRANK_THROW, 0f)), listOf(0.0055f to 0f, 0.0055f to 0.010f), 12, along)
                // Slide-valve eccentric, a quarter turn ahead.
                val e = Rot3.aboutX(360f * k / MOTOR_PNEUMATICS + 90f)
                lathe(V3(x + 0.016f, 0f, 0f) + e.apply(V3(0f, -ECCENTRIC_THROW, 0f)), listOf(0.008f to 0f, 0.008f to 0.008f), 16, Rot3.aboutZ(-90f))
            }
            lathe(V3(journalStart, 0f, 0f), listOf(0.0045f to 0f, 0.0045f to to - journalStart), 10, along)
            addSprocket(this, MOTOR_SPROCKET_RADIUS, MOTOR_SPROCKET_TEETH, 0.004f, V3(TRANSMISSION_X, 0f, 0f))
        }

    fun motorLid(): MeshBuilder =
        MeshBuilder(0.3f).apply {
            roundedBox(V3(0f, 0.003f, MOTOR_LID_DEPTH / 2f), V3(MOTOR_LID_WIDTH, 0.006f, MOTOR_LID_DEPTH), 0.002f)
            lathe(V3(-0.01f, MOTOR_ROD_ATTACH_Y, MOTOR_LID_DEPTH * 0.9f), listOf(0.0025f to 0f, 0.0025f to 0.02f), 8, Rot3.aboutZ(-90f))
            for (side in listOf(-1f, 1f)) {
                roundedBox(V3(side * 0.0065f, 0.010f, MOTOR_LID_DEPTH * 0.9f), V3(0.004f, 0.012f, 0.012f), 0.0015f, steps = 1)
            }
        }

    /** A unit-length steel rod along +Y (scaled to length at runtime). */
    fun connectingRod(radius: Float = 0.0026f): MeshBuilder =
        MeshBuilder().apply { lathe(V3.ZERO, listOf(radius to 0f, radius to 1f), 8) }

    /** Rigid, pin-centred links. The big ends clear the crank journals and eccentric discs. */
    fun motorRod() = pinLink(MOTOR_ROD_LENGTH, 0.0026f, 0.0056f, 0.0024f)

    fun valveRod() = pinLink(VALVE_ROD_LENGTH, 0.0021f, 0.0081f, 0.0017f)

    fun pitman() = pinLink(PITMAN_LENGTH, 0.0031f, 0.0031f, 0.0038f)

    private fun pinLink(length: Float, bore: Float, bigBore: Float, stem: Float) =
        MeshBuilder(0.35f).apply {
            val wall = stem * 1.15f
            val axis = Rot3.aboutZ(-90f)
            for ((y, r) in listOf(0f to bore, length to bigBore)) {
                lathe(V3(-0.0036f, y, 0f), listOf(
                    r to 0f, r + wall to 0f, r + wall to 0.0072f, r to 0.0072f, r to 0f,
                ), 12, axis, capBottom = false, capTop = false)
            }
            val a = bore + wall * 0.5f
            val b = length - bigBore - wall * 0.5f
            val boss = stem * 1.45f
            lathe(V3.ZERO, listOf(
                boss to a, boss to a + 0.009f, stem to a + 0.013f,
                stem to b - 0.013f, boss to b - 0.009f, boss to b,
            ), 8, capBottom = false, capTop = false)
        }

    /** A slide valve: a brass block with a guide strap. */
    fun slideValve(): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(V3.ZERO, V3(0.016f, 0.012f, 0.005f), 0.0015f)
            for (side in listOf(-1f, 1f)) {
                roundedBox(V3(side * 0.0055f, 0.008f, 0f), V3(0.003f, 0.01f, 0.005f), 0.001f, steps = 1)
            }
            lathe(VALVE_EYE + V3(-0.008f, 0f, 0f), listOf(0.002f to 0f, 0.002f to 0.016f), 8, Rot3.aboutZ(-90f))
        }

    /** A bellows board hinged at its back edge (origin), lying along +Z. */
    fun bellowsBoard(spec: BellowsSpec): MeshBuilder =
        MeshBuilder(0.3f).apply {
            roundedBox(V3(0f, 0f, spec.depth / 2f), V3(spec.width, 0.014f, spec.depth), 0.003f)
            roundedBox(V3(0f, 0.009f, spec.depth * 0.6f), V3(spec.width * 0.4f, 0.004f, 0.012f), 0.0015f)
            if (spec == RESERVOIR || spec in EXHAUSTERS) {
                for (x in PlayerPianoWindwork.seatOffsets(spec)) {
                    val pad = V3(x, 0f, spec.depth + PlayerPianoWindwork.OVERHANG)
                    roundedBox(pad + V3(0f, 0f, -0.014f), V3(0.029f, 0.012f, 0.047f), 0.002f, steps = 1)
                    lathe(pad + V3(0f, -0.007f, 0f), listOf(0.015f to 0f, 0.015f to 0.014f), 14)
                }
            }
        }

    /** Symmetric clevises let the left and right exhausters share one board mesh. */
    fun exhausterBoard(): MeshBuilder =
        bellowsBoard(EXHAUSTERS.first()).apply {
            val span = TREADLE_HINGES.first().x - EXHAUSTERS.first().hinge.x
            for (side in listOf(-1f, 1f)) {
                val pin = EXHAUSTER_PITMAN + V3(span * side, 0f, 0f)
                for (dx in listOf(-0.006f, 0.006f)) {
                    roundedBox(pin + V3(dx, 0.003f, 0f), V3(0.004f, 0.015f, 0.016f), 0.0015f, steps = 1)
                }
                lathe(pin + V3(-0.01f, 0f, 0f), listOf(0.003f to 0f, 0.003f to 0.02f), 8, Rot3.aboutZ(-90f))
            }
        }

    /**
     * Cloth sides of a bellows as a pleated wedge of unit front height: hinged at the back edge
     * (height 0) and rising linearly to the front, exactly under a board turned about its hinge.
     * Scaling Y by depth·tan(angle) at runtime keeps it glued to the board.
     */
    fun bellowsLeather(spec: BellowsSpec): MeshBuilder =
        MeshBuilder(0.3f).apply {
            val w = spec.width / 2f * 0.98f
            val d = spec.depth * 0.98f
            val folds = 4
            val inset = min(0.006f, spec.depth * 0.06f)
            val front = List(folds + 1) { f -> (f.toFloat() / folds) to (if (f % 2 == 0) d else d - inset) }
            for (f in 0 until folds) {
                val (y0, z0) = front[f]
                val (y1, z1) = front[f + 1]
                quad(V3(-w, y0, z0), V3(w, y0, z0), V3(w, y1, z1), V3(-w, y1, z1))
                tri(V3(w, 0f, 0f), V3(w, y0, z0), V3(w, y1, z1))
                tri(V3(-w, 0f, 0f), V3(-w, y1, z1), V3(-w, y0, z0))
            }
        }

    fun returnSpring() = coilSpring(0.0105f, 0.00145f, 6)

    /** A coil spring of unit height along +Y (scaled to length at runtime). */
    fun coilSpring(
        radius: Float,
        wire: Float,
        turns: Int,
    ): MeshBuilder =
        MeshBuilder().apply {
            // A length-scaled wire cylinder collapses into a blade. Sweep a round
            // section with axial coordinates expressed in units of the working stroke.
            val steps = turns * 12
            fun section(k: Int): List<V3> {
                val a = 2f * PI.toFloat() * k / 12f
                return List(5) { j ->
                    val phase = 2f * PI.toFloat() * j / 5f
                    val r = radius + wire * cos(phase)
                    V3(r * cos(a), k.toFloat() / steps + wire * sin(phase) / 0.056f, r * sin(a))
                }
            }
            var last = section(0)
            for (i in 1..steps) {
                val next = section(i)
                for (k in last.indices) {
                    val j = (k + 1) % last.size
                    quad(last[k], last[j], next[j], next[k])
                }
                last = next
            }
        }

    /** A cast treadle pedal hinged at its back edge, with its arm reaching back into the case. */
    fun treadle(): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(V3(0f, 0f, 0.13f), V3(0.14f, 0.012f, 0.26f), 0.006f, steps = 3)
            lathe(V3(-0.086f, 0f, 0f), listOf(0.008f to 0f, 0.008f to 0.172f), 12, Rot3.aboutZ(-90f))
            tube(this, V3.ZERO, TREADLE_ARM, 0.007f, 8)
            lathe(TREADLE_ARM + V3(-0.009f, 0f, 0f), listOf(0.003f to 0f, 0.003f to 0.018f), 12, Rot3.aboutZ(-90f))
        }

    fun treadleTread(): MeshBuilder =
        MeshBuilder().apply {
            for (k in 0 until 6) roundedBox(V3(0f, 0.008f, 0.05f + k * 0.035f), V3(0.12f, 0.004f, 0.012f), 0.002f)
        }

    /** A dial needle along +Y from its hub. */
    fun gaugeNeedle(length: Float): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(V3(0f, length * 0.4f, 0f), V3(0.0016f, length * 1.1f, 0.0012f), 0.0005f)
        }

    fun gaugeHub(): MeshBuilder =
        MeshBuilder().apply { lathe(V3(0f, 0f, -0.001f), listOf(0.004f to 0f, 0.004f to 0.003f, 0f to 0.004f), 12, Rot3.aboutX(90f)) }

    /** The knife-valve slider and the key-slip levers: small brass handles. */
    fun brassHandle(): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(V3.ZERO, V3(0.012f, 0.014f, 0.006f), 0.002f)
            lathe(V3(0f, 0f, 0.002f), listOf(0.004f to 0f, 0.004f to 0.012f, 0.006f to 0.016f, 0f to 0.02f), 10, Rot3.aboutX(90f))
        }

    /**
     * End of the free paper span on the front of a spool. The span from the fixed guide to
     * this point is tangent to the current winding, even as the two radii change independently.
     */
    fun paperTangent(edge: V3, axis: V3, radius: Float): V3 {
        val v = edge - axis
        val d2 = v.y * v.y + v.z * v.z
        val r2 = radius * radius
        val along = r2 / d2
        val across = radius * sqrt(d2 - r2) / d2 * (if (v.y < 0f) -1f else 1f)
        return axis + V3(0f, along * v.y - across * v.z, along * v.z + across * v.y)
    }

    /** A unit length along +Y, like a connecting rod. Paper is double-sided. */
    fun paperSpan(): MeshBuilder =
        MeshBuilder().apply {
            val w = PlayerPianoDesign.ROLL_WIDTH / 2f
            quad(V3(-w, 0f, 0f), V3(w, 0f, 0f), V3(w, 1f, 0f), V3(-w, 1f, 0f))
        }

    /** Wound paper on a spool: a unit-radius cylinder along X (scaled radially at runtime). */
    fun paperWinding(): MeshBuilder =
        MeshBuilder().apply {
            lathe(V3(-PlayerPianoDesign.ROLL_WIDTH / 2f, 0f, 0f), listOf(1f to 0f, 1f to PlayerPianoDesign.ROLL_WIDTH), 48, Rot3.aboutZ(-90f))
        }
}
