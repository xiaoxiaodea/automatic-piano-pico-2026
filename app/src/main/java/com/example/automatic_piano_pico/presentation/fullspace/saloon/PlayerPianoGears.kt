package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** A toothed wheel on a shaft: which layer along the axle it turns in, and its tooth count. */
data class GearWheel(
    val layer: Int,
    val teeth: Int,
    /** Circular pitch; wheels that mesh share it. */
    val pitch: Float = PlayerPianoGears.PITCH,
) {
    val radius: Float
        get() = teeth * pitch / (2f * PI.toFloat())
}

/**
 * One shaft of a gear train, in piano space: its centre in the YZ plane, its wheels, and how it
 * turns with the train's input: angle = [ratio] · input + [phase] (radians, about +X).
 */
class GearShaft(
    val name: String,
    val y: Float,
    val z: Float,
    val wheels: List<GearWheel>,
    val ratio: Float,
    val phase: Float,
    /** A fly (two air-brake vanes) rides on the outer layers of a fast shaft. */
    val fly: Boolean = false,
) {
    fun angle(input: Float): Float = ratio * input + phase
}

/**
 * A compound gear train whose axles run along X: [side] (±1) mirrors it, layer k turns at
 * x = side · ([firstLayerX] + k · [layerSpacing]). Used for the piano's gear bays and for the
 * band machines' drives.
 */
class GearTrain(
    val side: Float,
    val shafts: List<GearShaft>,
    /** Shaft index pairs whose wheels mesh, with the layer they mesh on. */
    val meshes: List<Triple<Int, Int, Int>>,
    val firstLayerX: Float = PlayerPianoGears.FIRST_LAYER_X,
    val layerSpacing: Float = PlayerPianoGears.LAYER_SPACING,
    /** Thickness of a spoked wheel; pinions are 40% thicker. */
    val thickness: Float = PlayerPianoGears.THICKNESS,
) {
    fun layerX(layer: Int): Float = side * (firstLayerX + layer * layerSpacing)
}

/**
 * Lays out a [GearTrain]: an input shaft, then shafts driven one from another, each placed exactly
 * a pitch-radius sum from its driver and phased so that a tooth always meets a gap.
 */
class GearTrainBuilder(
    val side: Float,
    val pitch: Float = PlayerPianoGears.PITCH,
    val firstLayerX: Float = PlayerPianoGears.FIRST_LAYER_X,
    val layerSpacing: Float = PlayerPianoGears.LAYER_SPACING,
    val thickness: Float = PlayerPianoGears.THICKNESS,
) {
    val shafts = ArrayList<GearShaft>()
    val meshes = ArrayList<Triple<Int, Int, Int>>()

    fun wheel(
        layer: Int,
        teeth: Int,
    ) = GearWheel(layer, teeth, pitch)

    fun input(
        name: String,
        y: Float,
        z: Float,
        wheels: List<GearWheel>,
    ): Int {
        shafts += GearShaft(name, y, z, wheels, 1f, 0f)
        return shafts.size - 1
    }

    /**
     * A shaft driven from [from]'s wheel on [layer] by a wheel of [teeth], placed in the
     * direction [degrees] (from +Y toward +Z, the sense a turn about +X takes) from the driver.
     */
    fun driven(
        name: String,
        from: Int,
        layer: Int,
        teeth: Int,
        degrees: Float,
        others: List<GearWheel>,
        fly: Boolean = false,
    ): Int {
        val driver = shafts[from]
        val drive = driver.wheels.first { it.layer == layer }
        val wheel = GearWheel(layer, teeth, drive.pitch)
        val a = Math.toRadians(degrees.toDouble()).toFloat()
        val distance = drive.radius + wheel.radius
        val n = drive.teeth.toFloat() / teeth
        // When a driving tooth points along a (driver angle = a), a gap of the driven wheel
        // must point back along a + π; the driven angle is −n·(driver angle) + φ.
        val phi = a + PI.toFloat() - PI.toFloat() / teeth + n * a
        shafts +=
            GearShaft(
                name,
                driver.y + distance * cos(a),
                driver.z + distance * sin(a),
                listOf(wheel) + others,
                ratio = -n * driver.ratio,
                phase = -n * driver.phase + phi,
                fly = fly,
            )
        meshes += Triple(from, shafts.size - 1, layer)
        return shafts.size - 1
    }

    fun build() = GearTrain(side, shafts.toList(), meshes.toList(), firstLayerX, layerSpacing, thickness)
}

/**
 * The gear bays of the player piano: inside the case, between the action's side boards and the
 * case's glazed outer sides, each side holds a clock-like compound gear train whose axles run
 * left–right, five layers of wheels stacked one behind another, so from the side or a
 * three-quarter view the teeth overlap in depth and turn together (seen through the side glass
 * and a narrow front window beside each pilaster).
 *
 * - Treble side: the air motor's crankshaft runs out through the cheek and drives a reduction
 *   train (20:80, 20:68, 23:91, 23:80, 23:68, 23:85): the fast pinion, wheels at walking pace
 *   and last wheels that creep round in minutes. A fly on a step-up shaft whirls above.
 * - Bass side: the music roll's spool axle runs out through the tempo box and drives a step-up
 *   train to a fly that spins while the paper unwinds, and a reduction train below.
 *
 * Every pair of meshing wheels sits at exactly the sum of its pitch radii, and each driven shaft's
 * phase puts a tooth gap where the driving tooth enters, so the teeth interlock at every angle.
 */
object PlayerPianoGears {
    /** Circular pitch of every wheel: tooth plus gap along the pitch circle. */
    const val PITCH = 0.0055f
    const val FIRST_LAYER_X = 0.712f
    const val LAYER_SPACING = 0.0155f
    const val LAYERS = 5
    const val THICKNESS = 0.005f
    const val PINION_THICKNESS = 0.007f
    const val TOOTH_HEIGHT = 0.0045f
    const val FLY_RADIUS = 0.04f

    /** Each bay inside the case: from the action's side board out to the glazed side (piano space). */
    const val TOWER_INNER_X = PlayerPianoDesign.SIDE_INNER_X + 0.01f
    const val TOWER_OUTER_X = PlayerPianoDesign.CASE_WIDTH / 2f
    const val TOWER_BOTTOM = PlayerPianoDesign.GEAR_BAY_BOTTOM
    const val TOWER_TOP = PlayerPianoDesign.FRIEZE_TOP - 0.012f
    const val TOWER_BACK_Z = PlayerPianoDesign.CASE_BACK_Z + 0.018f
    const val TOWER_FRONT_Z = PlayerPianoDesign.GEAR_BAY_GLASS_Z - 0.002f
    const val BRIDGE_X = 0.787f

    val TREBLE: GearTrain =
        GearTrainBuilder(1f).run {
            val crank = PlayerPianoMechanism.CRANKSHAFT_CENTER
            val s0 = input("crank_takeoff", crank.y, crank.z, listOf(GearWheel(0, 20), GearWheel(2, 40)))
            val s1 = driven("treble_1", s0, 0, 80, 225f, listOf(GearWheel(1, 20)))
            val s2 = driven("treble_2", s1, 1, 68, 200f, listOf(GearWheel(2, 23)))
            val s3 = driven("treble_3", s2, 2, 91, 250f, listOf(GearWheel(3, 23)))
            val s4 = driven("treble_4", s3, 3, 80, 150f, listOf(GearWheel(4, 23)))
            val s5 = driven("treble_5", s4, 4, 68, 80f, listOf(GearWheel(0, 23)))
            driven("treble_6", s5, 0, 85, 200f, emptyList())
            driven("treble_fly", s0, 2, 14, 340f, emptyList(), fly = true)
            build()
        }

    val BASS: GearTrain =
        GearTrainBuilder(-1f).run {
            val spool = PlayerPianoDesign.TOP_SPOOL_CENTER
            val t0 = input("spool_takeoff", spool.y, spool.z, listOf(GearWheel(0, 46), GearWheel(2, 29)))
            val t1 = driven("bass_1", t0, 0, 19, 270f, listOf(GearWheel(1, 55)))
            driven("bass_fly", t1, 1, 19, 300f, emptyList(), fly = true)
            val t3 = driven("bass_3", t0, 2, 57, 190f, listOf(GearWheel(3, 20)))
            val t4 = driven("bass_4", t3, 3, 86, 225f, listOf(GearWheel(4, 23)))
            val t5 = driven("bass_5", t4, 4, 91, 170f, listOf(GearWheel(2, 20)))
            driven("bass_6", t5, 2, 80, 240f, emptyList())
            build()
        }

    val TRAINS = listOf(BASS, TREBLE)

    /** Wheels, hubs and fly of [shaft], built about its own axis (local origin, turning about X). */
    fun shaftWheels(
        train: GearTrain,
        shaft: GearShaft,
    ): MeshBuilder =
        MeshBuilder(0.35f).apply {
            for (wheel in shaft.wheels) addWheel(this, train, train.layerX(wheel.layer), wheel)
            if (shaft.fly) {
                val x0 = train.layerX(3)
                val x1 = train.layerX(4)
                val mid = (x0 + x1) / 2f
                val span = kotlin.math.abs(x1 - x0) + 0.012f
                lathe(V3(mid - span / 2f, 0f, 0f), listOf(0.007f to 0f, 0.007f to span), 12, ALONG_X)
                for (k in 0..1) {
                    val r = Rot3.aboutX(180f * k + 30f)
                    roundedBox(V3(mid, 0f, 0f) + r.apply(V3(0f, (FLY_RADIUS + 0.007f) / 2f, 0f)), V3(span, FLY_RADIUS - 0.007f, 0.0016f), 0f, rotation = r)
                }
            }
        }

    /**
     * A wheel at [x] along the axle: teeth on a rim with spokes and a hub, or a solid pinion.
     * Tapered flanks leave running clearance at the tips. The embedded root needs no face.
     */
    private fun addWheel(
        b: MeshBuilder,
        train: GearTrain,
        x: Float,
        wheel: GearWheel,
    ) {
        val r = wheel.radius
        val tooth = TOOTH_HEIGHT * wheel.pitch / PITCH
        val pinion = wheel.teeth < 24
        val t = if (pinion) train.thickness * 1.4f else train.thickness
        val rim = r - tooth / 2f
        if (pinion) {
            b.lathe(V3(x - t / 2f, 0f, 0f), listOf(rim to 0f, rim to t), 24, ALONG_X)
        } else {
            val inner = rim - max(0.006f, r * 0.12f)
            b.lathe(V3(x - t / 2f, 0f, 0f), listOf(inner to 0f, rim to 0f, rim to t, inner to t, inner to 0f), 48, ALONG_X, capBottom = false, capTop = false)
            val hub = max(0.009f, r * 0.13f)
            b.lathe(V3(x - t, 0f, 0f), listOf(hub to 0f, hub to 2f * t), 16, ALONG_X)
            val spokes = if (r > 0.06f) 6 else 5
            for (k in 0 until spokes) {
                val rot = Rot3.aboutX(360f * k / spokes + 18f)
                b.roundedBox(V3(x, 0f, 0f) + rot.apply(V3(0f, (hub + inner) / 2f, 0f)), V3(t * 0.8f, inner - hub + 0.002f, 0.0075f), 0f, rotation = rot)
            }
        }
        for (k in 0 until wheel.teeth) {
            val rot = Rot3.aboutX(360f * k / wheel.teeth)
            tooth(b, V3(x, 0f, 0f), rot, t, rim, rim + tooth, wheel.pitch)
        }
    }

    /** Five faces per tooth. A small undercut at the root meets the faceted rim. */
    internal fun tooth(b: MeshBuilder, center: V3, rotation: Rot3, thickness: Float, root: Float, tip: Float, pitch: Float) {
        val half = thickness * 0.5f
        val base = pitch * 0.285f
        val top = pitch * 0.145f
        fun vertex(x: Float, y: Float, z: Float) = center + rotation.apply(V3(x, y, z))
        val foot = root - pitch * 0.066f
        val a = vertex(-half, foot, -base)
        val c = vertex(-half, tip, -top)
        val d = vertex(-half, tip, top)
        val e = vertex(-half, foot, base)
        val span = V3(thickness, 0f, 0f)
        b.quad(e, d, c, a)
        b.quad(a + span, c + span, d + span, e + span)
        b.quad(a, c, c + span, a + span)
        b.quad(c, d, d + span, c + span)
        b.quad(d, e, e + span, d + span)
    }

    /**
     * The bays' movements (the bays themselves are part of the case, [PlayerPianoDesign]): on the
     * outer side brass bridges carry the axle ends from shaft to shaft like a clock movement.
     */
    fun buildStatic(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        for (train in TRAINS) {
            val s = train.side
            // Brass bridges from shaft to shaft on the outer side, with a bearing boss at each axle,
            // and a pillar from the lowest bridge down to the floor.
            val bx = s * BRIDGE_X
            val order = train.shafts.indices.sortedBy { train.shafts[it].y }
            for (i in train.shafts.indices) {
                val p = train.shafts[i]
                brass.lathe(V3(bx - 0.003f, p.y, p.z), listOf(0.008f to 0f, 0.008f to 0.006f), 14, ALONG_X)
            }
            for ((a, c, _) in train.meshes) {
                val p = train.shafts[a]
                val q = train.shafts[c]
                PlayerPianoMechanism.tube(brass, V3(bx, p.y, p.z), V3(bx, q.y, q.z), 0.0035f, 6)
            }
            // Steel axles from the cheek to the bridges (smooth, so they need not turn), and the
            // input shaft's run in from the crankshaft end or the spool chuck.
            val steel = meshes.of(SaloonMaterial.STEEL)
            for (p in train.shafts) axle(steel, s * TOWER_INNER_X, s * (BRIDGE_X + 0.004f), p.y, p.z, 0.0032f)
            val input = train.shafts.first()
            axle(steel, if (s > 0f) PlayerPianoMechanism.MOTOR_CRANK_END_X - 0.005f else -(PlayerPianoDesign.ROLL_WIDTH / 2f + 0.03f), s * TOWER_INNER_X, input.y, input.z, 0.0036f)
            val low = train.shafts[order.first()]
            brass.roundedBox(V3(bx, (TOWER_BOTTOM + low.y) / 2f, low.z), V3(0.006f, low.y - TOWER_BOTTOM, 0.01f), 0.002f)
            val high = train.shafts[order.last()]
            brass.roundedBox(V3(bx, (TOWER_TOP - 0.02f + high.y) / 2f, high.z), V3(0.006f, TOWER_TOP - 0.02f - high.y, 0.01f), 0.002f)
        }
    }

    private fun axle(
        b: MeshBuilder,
        x0: Float,
        x1: Float,
        y: Float,
        z: Float,
        radius: Float,
    ) = b.lathe(V3(minOf(x0, x1), y, z), listOf(radius to 0f, radius to kotlin.math.abs(x1 - x0)), 10, ALONG_X)

    private val ALONG_X = Rot3.aboutZ(-90f)
}
