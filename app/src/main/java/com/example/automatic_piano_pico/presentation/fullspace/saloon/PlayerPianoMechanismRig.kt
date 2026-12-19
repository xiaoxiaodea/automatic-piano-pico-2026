package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonProbe
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.concurrent.atomic.AtomicLongArray
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** CPU-side meshes of the moving mechanism; built on a background thread. */
class PreparedMechanism(
    val hammerWood: PreparedMesh,
    val hammerFelt: PreparedMesh,
    val damperWire: PreparedMesh,
    val damperWood: PreparedMesh,
    val damperFelt: PreparedMesh,
    val pneumaticLid: PreparedMesh,
    val pneumaticSkirt: PreparedMesh,
    val expressionBoard: PreparedMesh,
    val expressionLeather: PreparedMesh,
    val spoolFlanges: PreparedMesh,
    val supplyFlanges: PreparedMesh,
    val register: List<PreparedMesh>,
    val paperWinding: PreparedMesh,
    val paperSpan: PreparedMesh,
    val takeUpSprocket: PreparedMesh,
    val chainLink: PreparedMesh,
    val crankshaft: PreparedMesh,
    val motorLid: PreparedMesh,
    val motorLeather: PreparedMesh,
    val rod: PreparedMesh,
    val motorRod: PreparedMesh,
    val valveRod: PreparedMesh,
    val pitman: PreparedMesh,
    val vacuumNeedle: PreparedMesh,
    val slideValve: PreparedMesh,
    val governorBoard: PreparedMesh,
    val governorLeather: PreparedMesh,
    val spring: PreparedMesh,
    val handle: PreparedMesh,
    val exhausterBoard: PreparedMesh,
    val exhausterLeather: PreparedMesh,
    val reservoirBoard: PreparedMesh,
    val reservoirLeather: PreparedMesh,
    val treadle: PreparedMesh,
    val treadleTread: PreparedMesh,
    val gaugeNeedle: PreparedMesh,
    val gaugeHub: PreparedMesh,
    /** Wheels of every side gear-tower shaft, per train ([PlayerPianoGears.TRAINS]) and shaft. */
    val gearWheels: List<List<PreparedMesh>>,
) {
    internal val contacts = PianoContactMeshes()

    companion object {
        val MOTOR_BELLOWS =
            BellowsSpec(
                PlayerPianoMechanism.motorLidHinge(0),
                PlayerPianoMechanism.MOTOR_LID_WIDTH,
                PlayerPianoMechanism.MOTOR_LID_DEPTH,
                0f,
                30f,
            )

        fun build(): PreparedMechanism {
            val m = PlayerPianoMechanism
            fun p(
                name: String,
                builder: MeshBuilder,
            ) = PreparedMesh.from(name, builder)
            return PreparedMechanism(
                hammerWood = p("hammer_wood", m.hammerWood()),
                hammerFelt = p("hammer_felt", m.hammerFelt()),
                damperWire = p("damper_wire", m.damperWire()),
                damperWood = p("damper_wood", m.damperWood()),
                damperFelt = p("damper_felt", m.damperFelt()),
                pneumaticLid = p("pneumatic_lid", m.pneumaticLid()),
                pneumaticSkirt = p("pneumatic_skirt", m.pneumaticSkirt()),
                expressionBoard = p("expression_board", m.bellowsBoard(m.SUSTAIN)),
                expressionLeather = p("expression_leather", m.bellowsLeather(m.SUSTAIN)),
                spoolFlanges = p("spool_flanges", spoolFlanges()),
                supplyFlanges = p("supply_flanges", spoolFlanges().also(PlayerPianoCounter::addWorm)),
                register = PlayerPianoCounter.train.shafts.map { p(it.name, PlayerPianoCounter.wheel(it)) },
                paperWinding = p("paper_winding", m.paperWinding()),
                paperSpan = p("paper_span", m.paperSpan()),
                takeUpSprocket = p("take_up_sprocket", m.sprocket(m.TAKE_UP_SPROCKET_RADIUS, m.TAKE_UP_SPROCKET_TEETH)),
                chainLink = p("chain_link", m.chainLink()),
                crankshaft = p("crankshaft", m.crankshaft()),
                motorLid = p("motor_lid", m.motorLid()),
                motorLeather = p("motor_leather", m.bellowsLeather(MOTOR_BELLOWS)),
                rod = p("connecting_rod", m.connectingRod()),
                motorRod = p("motor_rod", m.motorRod()),
                valveRod = p("valve_rod", m.valveRod()),
                pitman = p("pitman", m.pitman()),
                vacuumNeedle = p("vacuum_needle", m.gaugeNeedle(PlayerPianoWindwork.DIAL_RADIUS * 0.78f)),
                slideValve = p("slide_valve", m.slideValve()),
                governorBoard = p("governor_board", m.bellowsBoard(m.GOVERNOR)),
                governorLeather = p("governor_leather", m.bellowsLeather(m.GOVERNOR)),
                spring = p("coil_spring", m.returnSpring()),
                handle = p("brass_handle", m.brassHandle()),
                exhausterBoard = p("exhauster_board", m.exhausterBoard()),
                exhausterLeather = p("exhauster_leather", m.bellowsLeather(m.EXHAUSTERS.first())),
                reservoirBoard = p("reservoir_board", m.bellowsBoard(m.RESERVOIR)),
                reservoirLeather = p("reservoir_leather", m.bellowsLeather(m.RESERVOIR)),
                treadle = p("treadle", m.treadle()),
                treadleTread = p("treadle_tread", m.treadleTread()),
                gaugeNeedle = p("gauge_needle", m.gaugeNeedle(m.TEMPO_DIAL_RADIUS * 0.78f)),
                gaugeHub = p("gauge_hub", m.gaugeHub()),
                gearWheels =
                    PlayerPianoGears.TRAINS.map { train ->
                        train.shafts.map { shaft -> p("gears_${shaft.name}", PlayerPianoGears.shaftWheels(train, shaft)) }
                    },
            )
        }

        /** Brass end flanges of a music roll or take-up spool, with spokes, turning about X. */
        fun spoolFlanges(): MeshBuilder =
            MeshBuilder().apply {
                for (side in listOf(-1f, 1f)) {
                    val x = side * (PlayerPianoDesign.ROLL_WIDTH / 2f + 0.004f)
                    val axis = Rot3.aboutZ(-side * 90f)
                    lathe(V3(x - side * 0.002f, 0f, 0f),
                        listOf(0.030f to 0f, 0.033f to 0f, 0.034f to 0.001f, 0.034f to 0.003f, 0.033f to 0.004f, 0.030f to 0.004f, 0.030f to 0f),
                        32, axis, capBottom = false, capTop = false)
                    for (k in 0 until 4) {
                        roundedBox(V3(x, 0f, 0f), V3(0.003f, 0.062f, 0.004f), 0.0007f, steps = 1, rotation = Rot3.aboutX(k * 45f))
                    }
                    lathe(V3(x - side * 0.004f, 0f, 0f), listOf(0.009f to 0f, 0.009f to 0.008f, 0.006f to 0.012f), 12, axis)
                }
            }
    }
}

/** A pose can be reused only while its exact input is unchanged. The first sample always wins. */
internal class ShownPosition {
    private var shown = Float.NaN

    fun changed(value: Float): Boolean {
        if (value == shown) return false
        shown = value
        return true
    }
}

/**
 * The tracker and paper stop on the score. The slipping drive keeps its angular momentum.
 * During winding, radius squared varies linearly with paper travel. The integrated angle
 * over an interval is therefore 2 × distance / (old radius + new radius). Accumulate only
 * the mechanical distance since the last frame, never a song-relative absolute angle.
 */
internal class SpoolDrive {
    private var roll: PaperWinding? = null
    private var travel = Float.NaN
    private var elapsed = Double.NaN
    var topRadius = 0f
        private set
    var bottomRadius = 0f
        private set
    var topRadians = 0.0
        private set
    var bottomRadians = 0.0
        private set
    var paperChanged = false
        private set
    var turned = false
        private set

    fun update(winding: PaperWinding, paperTravel: Float, motionSeconds: Double) {
        paperChanged = roll !== winding || paperTravel != travel
        turned = motionSeconds != elapsed
        if (!paperChanged && !turned) return
        val newTop = if (paperChanged) winding.topRadius(paperTravel) else topRadius
        val newBottom = if (paperChanged) winding.bottomRadius(paperTravel) else bottomRadius
        if (turned && !elapsed.isNaN()) {
            val distance = (motionSeconds - elapsed).coerceAtLeast(0.0) * PlayerPianoMotion.NOMINAL_PAPER_SPEED
            topRadians += 2.0 * distance / (topRadius.toDouble() + newTop)
            bottomRadians += 2.0 * distance / (bottomRadius.toDouble() + newBottom)
        }
        topRadius = newTop
        bottomRadius = newBottom
        travel = paperTravel
        elapsed = motionSeconds
        roll = winding
    }
}

/**
 * Drives the moving mechanism. Per-key hammers, dampers and pneumatics are GPU instances (they
 * only turn, which instances support); everything else is an entity. Key timing may arrive from
 * any thread; every Entity operation runs on the main thread in [frame] / [onKeyAngle].
 */
class PlayerPianoMechanismRig(
    private val lib: SaloonMaterialLibrary,
    private val keep: (AutoCloseable) -> Unit,
) {
    private val m = PlayerPianoMechanism
    private val first = PianoKeyboardGeometry.FIRST_MIDI
    private val last = PianoKeyboardGeometry.LAST_MIDI
    private val downNanos = AtomicLongArray(last + 1)
    private val upNanos = AtomicLongArray(last + 1)
    private val velocities = AtomicIntegerArray(last + 1)
    private val shownHammer = FloatArray(last + 1)
    private val strikeDegrees = FloatArray(last + 1)
    private val keyFraction = FloatArray(last + 1)
    private val shownDamper = FloatArray(last + 1) { -1f }
    private val uploaded = HashMap<PreparedMesh, MeshResource>()

    private lateinit var hammers: MeshInstancesResource
    private var feltContacts: MeshInstancesResource? = null
    private lateinit var dampers: MeshInstancesResource
    private lateinit var pneumatics: MeshInstancesResource
    private class LinkRun(val start: Float, val transform: TransformComponent)
    private var chain = emptyList<LinkRun>()
    private val pitch = m.CHAIN.length / m.CHAIN_LINKS
    private val keyIds = Array(last + 1) { "m$it" }
    private fun id(midi: Int) = keyIds[midi]
    private val hammerPivots = Array(last - first + 1) { m.hammerPivot(first + it).vec() }
    private val damperPivots = Array(last - first + 1) { m.damperPivot(first + it).vec() }
    private val pneumaticHinges = Array(last - first + 1) { m.pneumaticHinge(first + it).vec() }
    private val pedalDepths = Array(2) { ShownPosition() }
    private val reservoirAngle = ShownPosition()
    private val governorAngle = ShownPosition()
    private val valveOffset = ShownPosition()
    private val needleAngle = ShownPosition()
    private var register: List<Entity> = emptyList()
    private var vacuumNeedle: Entity? = null
    private var topSpool: Entity? = null
    private var bottomSpool: Entity? = null
    private var topPaper: Entity? = null
    private var bottomPaper: Entity? = null
    private var topSpan: Entity? = null
    private var bottomSpan: Entity? = null
    private var sprocket: Entity? = null
    private var crankshaft: Entity? = null
    private var motorLids: List<Entity> = emptyList()
    private var motorLeathers: List<Entity> = emptyList()
    private var motorRods: List<Entity> = emptyList()
    private var slides: List<Entity> = emptyList()
    private var valveRods: List<Entity> = emptyList()
    private var governor: Pair<Entity, Entity>? = null
    private var governorSpring: Entity? = null
    private var knifeValve: Entity? = null
    private var tempoNeedle: Entity? = null
    private var sustainPneumatic: Pair<Entity, Entity>? = null
    private var damperLiftRod: Entity? = null
    private var tempoLever: Entity? = null
    private var sustainLever: Entity? = null
    private var exhausters: List<Triple<Entity, Entity, Entity>> = emptyList()
    private var pitmans: List<Entity> = emptyList()
    private var reservoir: Pair<Entity, Entity>? = null
    private var reservoirSprings: List<Entity> = emptyList()
    private var treadles: List<Entity> = emptyList()
    /** Side gear-tower shafts, per train. */
    private var gearShafts: List<List<Entity>> = emptyList()

    private var winding = PaperWinding(1f)
    private var windingDuration = -1.0
    private val drive = SpoolDrive()
    private var windAtRest = true
    private var sustainFraction = 0f
    private var load = 0f
    private var targetLoad = 0f
    private var movingHammers = 0
    private var keysDown = 0
    private var crank = 0f

    suspend fun attach(pianoRoot: Entity, prepared: PreparedMechanism, yieldForInput: suspend () -> Unit) {
        for (midi in first..last) strikeDegrees[midi] = m.strikeDegrees(midi)
        attachAction(pianoRoot, prepared)
        yieldForInput()
        attachSpoolbox(pianoRoot, prepared)
        yieldForInput()
        attachMotor(pianoRoot, prepared)
        yieldForInput()
        attachTempoBox(pianoRoot, prepared)
        attachExpression(pianoRoot, prepared)
        yieldForInput()
        attachWind(pianoRoot, prepared)
        yieldForInput()
        attachGears(pianoRoot, prepared)
        yieldForInput()
        attachContacts(pianoRoot, prepared)
        val idle = PulseFrame()
        updateDriveTrain(0f, 0.0)
        updateWind(idle)
        updateTempo(idle)
        // Keys in this construction-only cache also retain their CPU vertex arrays.
        uploaded.clear()
    }

    /** Records a blow; safe from any thread. */
    fun keyDown(
        midi: Int,
        velocity: Int,
        nowNanos: Long,
    ) {
        if (midi !in first..last) return
        velocities.set(midi, velocity)
        downNanos.set(midi, nowNanos)
    }

    fun keyUp(
        midi: Int,
        nowNanos: Long,
    ) {
        if (midi !in first..last) return
        upNanos.set(midi, nowNanos)
    }

    /** Pneumatics collapse with the key; dampers lift with it (or with the sustain pedal). */
    fun onKeyAngle(
        midi: Int,
        fraction: Float,
    ) {
        if (midi !in first..last) return
        val f = fraction.coerceIn(0f, 1f)
        if (f == keyFraction[midi]) return
        keyFraction[midi] = f
        val p = Transform(pneumaticHinges[midi - first], qx(-m.pneumaticDegrees(f)), ONE)
        pneumatics.update(id(midi), p)
        updateDamper(midi)
    }

    fun motionSummary(): String =
        "hammers_in_motion=$movingHammers keys_down=$keysDown crank_deg=${"%.0f".format(Math.toDegrees(crank.toDouble()) % 360.0)} " +
            "load=${"%.2f".format(load)} sustain=${"%.2f".format(sustainFraction)}"

    /** Per-frame work: hammer blows, the paper-driven train, the pulse-driven wind and tempo. */
    fun frame(
        nowNanos: Long,
        pulse: PulseFrame,
    ) {
        var held = 0
        var moving = 0
        for (midi in first..last) {
            val down = downNanos.get(midi)
            if (down == 0L) continue
            val up = upNanos.get(midi)
            val sinceDown = (nowNanos - down) / 1e9f
            val sinceUp = if (up > down) (nowNanos - up) / 1e9f else null
            if (sinceUp == null) held += 1
            val strike = PlayerPianoMotion.strikeSeconds(velocities.get(midi))
            val atRest = PlayerPianoMotion.hammerAtRest(sinceDown, sinceUp, strike)
            val fraction = if (atRest) 0f else PlayerPianoMotion.hammerFraction(sinceDown, sinceUp, strike)
            if (fraction > 0f) moving += 1
            if (abs(fraction - shownHammer[midi]) > 0.002f || (fraction == 0f && shownHammer[midi] != 0f)) {
                shownHammer[midi] = fraction
                val degrees = strikeDegrees[midi] * fraction
                val t = Transform(hammerPivots[midi - first], qx(degrees), ONE)
                val key = id(midi)
                hammers.update(key, t)
                if (PianoContact.outsideSpoolbox(midi)) {
                    feltContacts?.update(key, Transform(PianoContact.hammer(midi, degrees).vec(), IDENTITY, ONE))
                }
            }
            // Retire only after the last reset. An input-thread retrigger supersedes this blow.
            if (atRest) downNanos.compareAndSet(midi, down, 0L)
        }
        movingHammers = moving
        if (held != keysDown) {
            keysDown = held
            targetLoad = PlayerPianoMotion.load(held)
        }
        if (pulse.dt > 0f && load != targetLoad) load += (targetLoad - load) * (1f - exp(-pulse.dt / LOAD_SECONDS))

        if (pulse.duration > 0.0 && pulse.duration != windingDuration) {
            windingDuration = pulse.duration
            winding = PaperWinding((pulse.duration * PlayerPianoMotion.NOMINAL_PAPER_SPEED).toFloat())
        }
        updateDriveTrain(pulse.travel, pulse.motionSeconds)
        val atRest = pulse.motionRate == 0f && pulse.motionActivity == 0f
        if (!atRest || !windAtRest) {
            updateWind(pulse)
            updateTempo(pulse)
        }
        windAtRest = atRest
        updateSustain(pulse)
    }

    private fun updateDriveTrain(travel: Float, motionSeconds: Double) {
        drive.update(winding, travel, motionSeconds)
        if (drive.paperChanged) {
            val d = PlayerPianoDesign
            val rTop = drive.topRadius
            val rBottom = drive.bottomRadius
            topPaper?.transform()?.setScaleVector(Vector3(1f, rTop, rTop))
            bottomPaper?.transform()?.setScaleVector(Vector3(1f, rBottom, rBottom))
            topSpan?.let { placeRod(it, d.TOP_EDGE, m.paperTangent(d.TOP_EDGE, d.TOP_SPOOL_CENTER, rTop), fixedOrigin = true) }
            bottomSpan?.let { placeRod(it, d.BOTTOM_EDGE, m.paperTangent(d.BOTTOM_EDGE, d.BOTTOM_SPOOL_CENTER, rBottom), fixedOrigin = true) }
        }
        if (!drive.turned) return
        val top = drive.topRadians.toFloat()
        val bottom = drive.bottomRadians.toFloat()
        topSpool?.transform()?.setQuaternion(qxRad(top))
        register.forEachIndexed { i, entity ->
            val shaft = PlayerPianoCounter.train.shafts[i]
            entity.transform().setQuaternion(qzRad(PlayerPianoCounter.radians(shaft, top)))
        }
        val takeUp = qxRad(bottom)
        bottomSpool?.transform()?.setQuaternion(takeUp)
        sprocket?.transform()?.setQuaternion(takeUp)
        crank = PlayerPianoMotion.crankRadians(bottom)
        crankshaft?.transform()?.setQuaternion(qxRad(crank))
        // The side towers: the bass train runs off the roll's spool, the treble off the crankshaft.
        PlayerPianoGears.TRAINS.forEachIndexed { t, train ->
            val input = if (train.side < 0f) top else crank
            gearShafts.getOrNull(t)?.forEachIndexed { i, e -> e.transform().setQuaternion(qxRad(train.shafts[i].angle(input))) }
        }
        for (k in 0 until m.MOTOR_PNEUMATICS) {
            val degrees = m.motorLidDegrees(k, crank)
            motorLids[k].transform().setQuaternion(qx(-degrees))
            motorLeathers[k].transform().setScaleVector(Vector3(1f, PlayerPianoMotion.bellowsHeight(PreparedMechanism.MOTOR_BELLOWS, degrees), 1f))
            placeRod(motorRods[k], m.motorLidAttach(k, degrees), m.crankPin(k, crank), stretch = false)
            val slide = m.slideValve(k, crank)
            slides[k].transform().setPosition(slide.vec())
            placeRod(valveRods[k], slide + m.VALVE_EYE, m.eccentric(k, crank), stretch = false)
        }
        poseChain(PlayerPianoMotion.chainTravel(bottom))
    }

    private fun poseChain(travel: Float) {
        val phase = travel % pitch
        val advance = if (phase < 0f) phase + pitch else phase
        for (run in chain) {
            m.CHAIN.sample(run.start + advance) { u, v, du, dv ->
                run.transform.setPosition(Vector3(m.TRANSMISSION_X, u, v))
                run.transform.setQuaternion(qxRad(atan2(dv, du)))
            }
        }
    }

    private fun updateWind(pulse: PulseFrame) {
        val effort = pulse.motionActivity * (0.55f + 0.45f * pulse.energy)
        for (foot in 0..1) {
            val depth = PlayerPianoMotion.pedalDepth(foot, pulse.motionPulse, effort)
            if (!pedalDepths[foot].changed(depth)) continue
            val treadleDegrees = PlayerPianoMotion.treadleDegrees(depth)
            treadles.getOrNull(foot)?.transform()?.setQuaternion(qx(-treadleDegrees))
            val spec = m.EXHAUSTERS[foot]
            val exhaust = PlayerPianoMotion.exhausterDegrees(foot, depth)
            exhausters.getOrNull(foot)?.let { (board, leather, spring) ->
                board.transform().setQuaternion(qx(exhaust))
                val h = PlayerPianoMotion.bellowsHeight(spec, exhaust)
                leather.transform().setScaleVector(Vector3(1f, -h, 1f))
                val seat = PlayerPianoWindwork.springSeat(spec, 0f, exhaust)
                placeRod(spring, seat, PlayerPianoWindwork.socket(spec, 0f))
            }
            val arm = m.TREADLE_HINGES[foot] + m.rotateX(m.TREADLE_ARM, -treadleDegrees)
            val grip = m.pitmanGrip(foot, exhaust)
            pitmans.getOrNull(foot)?.let { placeRod(it, arm, grip, stretch = false) }
        }
        reservoir?.let { (board, leather) ->
            val spec = m.RESERVOIR
            val degrees = PlayerPianoMotion.reservoirDegrees(pulse.motionPulse, load, pulse.motionActivity)
            if (!reservoirAngle.changed(degrees)) return@let
            board.transform().setQuaternion(qx(-degrees))
            leather.transform().setScaleVector(Vector3(1f, PlayerPianoMotion.bellowsHeight(spec, degrees), 1f))
            val dial = PlayerPianoMotion.gaugeDegrees(PlayerPianoWindwork.reading(degrees))
            vacuumNeedle?.transform()?.setQuaternion(qz(dial - 90f))
            reservoirSprings.forEachIndexed { i, spring ->
                val x = PlayerPianoWindwork.reservoirOffsets[i]
                val seat = PlayerPianoWindwork.springSeat(spec, x, -degrees)
                placeRod(spring, PlayerPianoWindwork.socket(spec, x), seat, fixedOrigin = true)
            }
        }
    }

    private fun updateTempo(pulse: PulseFrame) {
        val g = m.GOVERNOR
        val degrees = PlayerPianoMotion.governorDegrees(pulse.motionRate, crank, pulse.motionActivity)
        if (governorAngle.changed(degrees)) {
            governor?.let { (board, leather) ->
                board.transform().setQuaternion(qx(-degrees))
                leather.transform().setScaleVector(Vector3(1f, PlayerPianoMotion.bellowsHeight(g, degrees), 1f))
            }
            governorSpring?.let { spring ->
                val front = g.hinge + m.rotateX(V3(0f, 0.014f, g.depth * 0.8f), -degrees)
                spring.transform().setPosition(front.vec())
                spring.transform().setScaleVector(Vector3(1f, g.hinge.y + 0.072f - front.y, 1f))
            }
        }
        val offset = PlayerPianoMotion.knifeValveOffset(pulse.motionRate)
        if (valveOffset.changed(offset)) {
            knifeValve?.transform()?.setPosition((m.KNIFE_VALVE + V3(offset, 0f, 0f)).vec())
            tempoLever?.transform()?.setPosition((TEMPO_LEVER + V3(offset * 1.4f, 0f, 0f)).vec())
        }
        val needle = PlayerPianoMotion.gaugeDegrees(PlayerPianoMotion.tempoGauge(pulse.motionRate)) - 90f
        if (needleAngle.changed(needle)) tempoNeedle?.transform()?.setQuaternion(qz(needle))
    }

    private fun updateSustain(pulse: PulseFrame) {
        val target = if (pulse.sustain) 1f else 0f
        if (sustainFraction == target) return
        val next =
            if (pulse.dt <= 0f) sustainFraction
            else (sustainFraction + (target - sustainFraction) * (1f - exp(-pulse.dt / 0.05f))).let { if (abs(it - target) < 0.01f) target else it }
        if (next == sustainFraction) return
        sustainFraction = next
        val spec = m.SUSTAIN
        val degrees = spec.maxDegrees + (spec.minDegrees - spec.maxDegrees) * next
        sustainPneumatic?.let { (board, leather) ->
            board.transform().setQuaternion(qx(-degrees))
            leather.transform().setScaleVector(Vector3(1f, PlayerPianoMotion.bellowsHeight(spec, degrees), 1f))
        }
        damperLiftRod?.let { placeRod(it, spec.hinge + m.rotateX(V3(0f, 0.01f, spec.depth * 0.9f), -degrees), m.DAMPER_LIFT_TOP) }
        sustainLever?.transform()?.setPosition((SUSTAIN_LEVER + V3(-0.025f * next, 0f, 0f)).vec())
        val pedalRotation = qx(m.DAMPER_LIFT_DEGREES * next)
        for (midi in first..last) updateDamper(midi, pedalRotation)
    }

    private fun updateDamper(midi: Int, pedalRotation: Quat? = null) {
        if (!m.hasDamper(midi)) return
        val lift = maxOf(keyFraction[midi], sustainFraction)
        if (abs(lift - shownDamper[midi]) < 0.003f) return
        shownDamper[midi] = lift
        val rotation = if (pedalRotation != null && lift == sustainFraction) pedalRotation else qx(m.DAMPER_LIFT_DEGREES * lift)
        val t = Transform(damperPivots[midi - first], rotation, ONE)
        dampers.update(id(midi), t)
    }

    // ---- Construction ------------------------------------------------------------------------

    private fun attachAction(pianoRoot: Entity, prepared: PreparedMechanism) {
        val hammerTransforms = mutableListOf<MeshInstancesResource.Instance>()
        val damperTransforms = mutableListOf<MeshInstancesResource.Instance>()
        val pneumaticTransforms = mutableListOf<MeshInstancesResource.Instance>()
        for (midi in first..last) {
            hammerTransforms += MeshInstancesResource.Instance(id(midi), Transform(hammerPivots[midi - first], IDENTITY, ONE))
            if (m.hasDamper(midi)) {
                damperTransforms += MeshInstancesResource.Instance(id(midi), Transform(damperPivots[midi - first], IDENTITY, ONE))
            }
            pneumaticTransforms += MeshInstancesResource.Instance(id(midi), Transform(pneumaticHinges[midi - first], qx(-m.pneumaticDegrees(0f)), ONE))
        }
        // All layers of a hammer, damper or pneumatic have identical pivots
        // and ids. Bind them to one instance stream per mechanism.
        hammers = MeshInstancesResource.create("hammer_action", hammerTransforms).also(keep)
        dampers = MeshInstancesResource.create("damper_action", damperTransforms).also(keep)
        pneumatics = MeshInstancesResource.create("pneumatic_action", pneumaticTransforms).also(keep)
        instanced(pianoRoot, "hammer_wood", prepared.hammerWood, lib.get(SaloonMaterial.MAPLE), hammers)
        instanced(pianoRoot, "hammer_felt", prepared.hammerFelt, lib.solid(SaloonMaterial.FELT_WHITE), hammers)
        instanced(pianoRoot, "damper_wire", prepared.damperWire, lib.get(SaloonMaterial.STEEL), dampers)
        instanced(pianoRoot, "damper_wood", prepared.damperWood, lib.solid(SaloonMaterial.MAPLE), dampers)
        instanced(pianoRoot, "damper_felt", prepared.damperFelt, lib.solid(SaloonMaterial.FELT_WHITE), dampers)
        instanced(pianoRoot, "pneumatic_lid", prepared.pneumaticLid, lib.solid(SaloonMaterial.MAPLE), pneumatics)
        instanced(pianoRoot, "pneumatic_skirt", prepared.pneumaticSkirt, lib.get(SaloonMaterial.LEATHER), pneumatics)
    }

    private fun attachSpoolbox(pianoRoot: Entity, prepared: PreparedMechanism) {
        val d = PlayerPianoDesign
        register = PlayerPianoCounter.train.shafts.mapIndexed { i, shaft ->
            model(pianoRoot, shaft.name, prepared.register[i], SaloonMaterial.BRASS, PlayerPianoCounter.axis(shaft))
        }
        topSpool = model(pianoRoot, "roll_top_spool", prepared.supplyFlanges, SaloonMaterial.BRASS, d.TOP_SPOOL_CENTER)
        bottomSpool = model(pianoRoot, "roll_takeup_spool", prepared.spoolFlanges, SaloonMaterial.BRASS, d.BOTTOM_SPOOL_CENTER)
        topPaper = model(pianoRoot, "roll_wound_paper", prepared.paperWinding, SaloonMaterial.PAPER, d.TOP_SPOOL_CENTER)
        bottomPaper = model(pianoRoot, "roll_takeup_paper", prepared.paperWinding, SaloonMaterial.PAPER, d.BOTTOM_SPOOL_CENTER)
        sprocket = model(pianoRoot, "take_up_sprocket", prepared.takeUpSprocket, SaloonMaterial.BRASS, V3(m.TRANSMISSION_X, d.BOTTOM_SPOOL_CENTER.y, d.BOTTOM_SPOOL_CENTER.z))
        topSpan = model(pianoRoot, "supply_leader", prepared.paperSpan, SaloonMaterial.PAPER, d.TOP_EDGE)
        bottomSpan = model(pianoRoot, "takeup_leader", prepared.paperSpan, SaloonMaterial.PAPER, d.BOTTOM_EDGE)
        // The geometry is relative to the first link's tangent. Seven rigid
        // runs cover the whole loop with no instance-buffer writes in flight.
        val steel = lib.solid(SaloonMaterial.STEEL)
        chain = m.CHAIN.linkRuns(m.CHAIN_LINKS).map { range ->
            val start = range.first * pitch
            val (origin, dir) = m.CHAIN.at(start)
            val links = range.map { index ->
                m.CHAIN.sample(index * pitch) { u, v, du, dv ->
                    val y = u - origin.u
                    val z = v - origin.v
                    val p = Vector3(0f, dir.u * y + dir.v * z, dir.u * z - dir.v * y)
                    val q = qxRad(atan2(dir.u * dv - dir.v * du, dir.u * du + dir.v * dv))
                    MeshInstancesResource.Instance("c$index", Transform(p, q, ONE))
                }
            }
            val name = "drive_chain_${range.first}"
            val entity = model(pianoRoot, name, prepared.chainLink, steel, V3.ZERO)
            val instances = MeshInstancesResource.create(name, links).also(keep)
            requireNotNull(entity.components[ModelComponent::class.java]).meshInstances = instances
            LinkRun(start, entity.transform())
        }
        poseChain(0f)
    }

    private fun attachMotor(pianoRoot: Entity, prepared: PreparedMechanism) {
        crankshaft = model(pianoRoot, "motor_crankshaft", prepared.crankshaft, SaloonMaterial.STEEL, m.CRANKSHAFT_CENTER)
        motorLids = (0 until m.MOTOR_PNEUMATICS).map { k -> model(pianoRoot, "motor_lid_$k", prepared.motorLid, SaloonMaterial.MAPLE, m.motorLidHinge(k)) }
        motorLeathers = (0 until m.MOTOR_PNEUMATICS).map { k -> model(pianoRoot, "motor_cloth_$k", prepared.motorLeather, SaloonMaterial.LEATHER, m.motorLidHinge(k)) }
        motorRods = (0 until m.MOTOR_PNEUMATICS).map { k -> model(pianoRoot, "motor_rod_$k", prepared.motorRod, SaloonMaterial.STEEL, m.motorLidHinge(k)) }
        slides = (0 until m.MOTOR_PNEUMATICS).map { k -> model(pianoRoot, "slide_valve_$k", prepared.slideValve, SaloonMaterial.BRASS, m.slideValve(k, 0f)) }
        valveRods = (0 until m.MOTOR_PNEUMATICS).map { k -> model(pianoRoot, "valve_rod_$k", prepared.valveRod, SaloonMaterial.STEEL, m.slideValve(k, 0f)) }
    }

    private fun attachTempoBox(pianoRoot: Entity, prepared: PreparedMechanism) {
        val g = m.GOVERNOR
        governor =
            model(pianoRoot, "governor_board", prepared.governorBoard, SaloonMaterial.MAPLE, g.hinge + V3(0f, 0.007f, 0f)) to
            model(pianoRoot, "governor_cloth", prepared.governorLeather, SaloonMaterial.LEATHER, g.hinge)
        governorSpring = model(pianoRoot, "governor_spring", prepared.spring, SaloonMaterial.STEEL, g.hinge)
        knifeValve = model(pianoRoot, "knife_valve", prepared.handle, SaloonMaterial.BRASS, m.KNIFE_VALVE)
        tempoNeedle =
            model(pianoRoot, "tempo_needle", prepared.gaugeNeedle, SaloonMaterial.EBONY_TRIM, m.TEMPO_DIAL + V3(0f, 0f, 0.0085f)).also { needle ->
                model(needle, "tempo_needle_hub", prepared.gaugeHub, SaloonMaterial.BRASS, V3.ZERO)
            }
        tempoLever = model(pianoRoot, "tempo_lever", prepared.handle, SaloonMaterial.BRASS, TEMPO_LEVER)
        sustainLever = model(pianoRoot, "sustain_lever", prepared.handle, SaloonMaterial.BRASS, SUSTAIN_LEVER)
    }

    private fun attachExpression(pianoRoot: Entity, prepared: PreparedMechanism) {
        val s = m.SUSTAIN
        sustainPneumatic =
            model(pianoRoot, "sustain_board", prepared.expressionBoard, SaloonMaterial.MAPLE, s.hinge + V3(0f, 0.007f, 0f)) to
            model(pianoRoot, "sustain_cloth", prepared.expressionLeather, SaloonMaterial.LEATHER, s.hinge)
        damperLiftRod = model(pianoRoot, "damper_lift_rod", prepared.rod, SaloonMaterial.STEEL, s.hinge)
        // The soft (hammer-rail) pneumatic stands open: the performances carry no soft pedal.
        val soft = m.SOFT
        model(pianoRoot, "soft_board", prepared.expressionBoard, SaloonMaterial.MAPLE, soft.hinge + V3(0f, 0.007f, 0f)).transform().setQuaternion(qx(-soft.maxDegrees))
        model(pianoRoot, "soft_cloth", prepared.expressionLeather, SaloonMaterial.LEATHER, soft.hinge)
            .transform()
            .setScaleVector(Vector3(1f, PlayerPianoMotion.bellowsHeight(soft, soft.maxDegrees), 1f))
        sustainFraction = -1f
        updateSustain(PulseFrame().apply { dt = 1f })
    }

    private fun attachWind(pianoRoot: Entity, prepared: PreparedMechanism) {
        val dial = PlayerPianoWindwork.dial
        vacuumNeedle = model(pianoRoot, "vacuum_needle", prepared.vacuumNeedle, SaloonMaterial.EBONY_TRIM, dial + V3(0f, 0f, 0.0085f))
        model(pianoRoot, "vacuum_hub", prepared.gaugeHub, SaloonMaterial.BRASS, dial + V3(0f, 0f, 0.0085f))
        exhausters =
            m.EXHAUSTERS.mapIndexed { i, spec ->
                Triple(
                    model(pianoRoot, "exhauster_board_$i", prepared.exhausterBoard, SaloonMaterial.MAPLE, m.exhausterPivot(i)),
                    model(pianoRoot, "exhauster_cloth_$i", prepared.exhausterLeather, SaloonMaterial.LEATHER, spec.hinge),
                    model(pianoRoot, "exhauster_spring_$i", prepared.spring, SaloonMaterial.STEEL, spec.hinge),
                )
            }
        pitmans = m.EXHAUSTERS.indices.map { i -> model(pianoRoot, "pitman_$i", prepared.pitman, SaloonMaterial.STEEL, m.TREADLE_HINGES[i]) }
        val r = m.RESERVOIR
        reservoir =
            model(pianoRoot, "reservoir_board", prepared.reservoirBoard, SaloonMaterial.MAPLE, r.hinge + V3(0f, 0.007f, 0f)) to
            model(pianoRoot, "reservoir_cloth", prepared.reservoirLeather, SaloonMaterial.LEATHER, r.hinge)
        reservoirSprings = PlayerPianoWindwork.reservoirOffsets.mapIndexed { i, x ->
            model(pianoRoot, "reservoir_spring_$i", prepared.spring, SaloonMaterial.STEEL, PlayerPianoWindwork.socket(r, x))
        }
        treadles =
            m.TREADLE_HINGES.mapIndexed { i, hinge ->
                model(pianoRoot, "treadle_$i", prepared.treadle, SaloonMaterial.IRON, hinge).also { treadle ->
                    model(treadle, "treadle_tread_$i", prepared.treadleTread, SaloonMaterial.RUBBER, V3.ZERO)
                }
            }
    }

    private fun attachContacts(pianoRoot: Entity, prepared: PreparedMechanism) {
        val parts = prepared.contacts
        val shadow = lib.contact(parts.mask)
        // The leather already stretches with bellows travel. Its children need no frame updates.
        exhausters.forEachIndexed { i, pump ->
            model(pump.second, "exhaust_folds_$i", parts.exhaust, shadow, V3.ZERO)
        }
        reservoir?.let { model(it.second, parts.reservoir.name, parts.reservoir, shadow, V3.ZERO) }
        // These marks are rigidly attached to the moving lid and slide.
        // Local offsets at rest give the same projection throughout the stroke.
        for (k in 0 until m.MOTOR_PNEUMATICS) {
            val seat = PianoContact.clevis(k, 0f) - m.motorLidHinge(k)
            model(motorLids[k], "clevis_contact_$k", parts.joint, shadow, seat)
                .transform().setQuaternion(qx(PianoContact.clevisAngle(0f)))
            model(slides[k], "slide_contact_$k", parts.joint, shadow, PianoContact.slide(V3.ZERO))
        }
        val felt = (first..last).filter(PianoContact::outsideSpoolbox).map { midi ->
            MeshInstancesResource.Instance(id(midi), Transform(PianoContact.hammer(midi, 0f).vec(), IDENTITY, ONE))
        }
        feltContacts = MeshInstancesResource.create(parts.felt.name, felt).also(keep)
        instanced(pianoRoot, parts.felt.name, parts.felt, shadow, requireNotNull(feltContacts))
    }

    private fun attachGears(pianoRoot: Entity, prepared: PreparedMechanism) {
        gearShafts =
            PlayerPianoGears.TRAINS.mapIndexed { t, train ->
                train.shafts.mapIndexed { i, shaft ->
                    model(pianoRoot, "gears_${shaft.name}", prepared.gearWheels[t][i], lib.wheel(SaloonMaterial.BRASS), V3(0f, shaft.y, shaft.z))
                }
            }
    }

    /** Pin links have a machined length. Only paper, springs and the telescopic lift rod stretch. */
    private fun placeRod(
        rod: Entity,
        from: V3,
        to: V3,
        stretch: Boolean = true,
        fixedOrigin: Boolean = false,
    ) {
        val d = to - from
        rod.transform().apply {
            if (!fixedOrigin) setPosition(from.vec())
            setQuaternion(qxRad(atan2(d.z, d.y)))
            if (stretch) setScaleVector(Vector3(1f, d.length(), 1f))
        }
    }

    private fun instanced(
        parent: Entity,
        name: String,
        mesh: PreparedMesh,
        material: Material,
        resource: MeshInstancesResource,
    ) {
        val meshResource = uploaded.getOrPut(mesh) { mesh.upload().also(keep) }
        ModelEntity(meshResource, material).apply {
            setName(name)
            if (material is PhysicallyBasedMaterial) lib.illuminate(this, SaloonProbe.PIANO)
            requireNotNull(components[ModelComponent::class.java]).meshInstances = resource
            parent.addChild(this)
        }
    }

    private fun model(
        parent: Entity,
        name: String,
        mesh: PreparedMesh,
        material: SaloonMaterial,
        position: V3,
    ): Entity = model(parent, name, mesh, lib.get(material), position)

    private fun model(
        parent: Entity,
        name: String,
        mesh: PreparedMesh,
        material: Material,
        position: V3,
    ): Entity {
        val resource = uploaded.getOrPut(mesh) { mesh.upload().also(keep) }
        return ModelEntity(resource, material).apply {
            setName(name)
            if (material is PhysicallyBasedMaterial) lib.illuminate(this, SaloonProbe.PIANO)
            transform().setPosition(position.vec())
            parent.addChild(this)
        }
    }

    // A rig owns its fixed hierarchy from attachment through disposal. Resolve a
    // component once when its node is positioned, then reuse it for animation.
    private val transforms = java.util.IdentityHashMap<Entity, TransformComponent>()

    private fun Entity.transform(): TransformComponent = transforms.getOrPut(this) {
        requireNotNull(components[TransformComponent::class.java]) { "PICO entity has no TransformComponent" }
    }

    private companion object {
        const val LOAD_SECONDS = 0.25f
        val IDENTITY = Quat(0f, 0f, 0f, 1f)
        val ONE = Vector3(1f, 1f, 1f)

        /** Tempo and sustain levers in the key slip, right and left of the keyboard. */
        val TEMPO_LEVER = PlayerPianoCasework.tempoLever
        val SUSTAIN_LEVER = PlayerPianoCasework.sustainLever

        fun qx(degrees: Float): Quat = qxRad(Math.toRadians(degrees.toDouble()).toFloat())

        fun qxRad(radians: Float): Quat = Quat(sin(radians / 2f), 0f, 0f, cos(radians / 2f))

        fun qz(degrees: Float): Quat = qzRad(Math.toRadians(degrees.toDouble()).toFloat())

        fun qzRad(r: Float): Quat = Quat(0f, 0f, sin(r / 2f), cos(r / 2f))
    }
}
