package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.domain.Instrument
import com.example.automatic_piano_pico.domain.PerformanceNote
import com.example.automatic_piano_pico.domain.TrapsNote
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonProbe
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Striker travel: thrown in 25 ms, back at rest 120 ms later (0 at rest, 1 on the instrument). */
internal fun strikeTravel(
    atNanos: Long,
    nowNanos: Long,
): Float {
    if (atNanos == 0L) return 0f
    val t = (nowNanos - atNanos) / 1e9f
    return when {
        t < 0f -> 0f
        t < 0.025f -> t / 0.025f
        t < 0.145f -> 1f - (t - 0.025f) / 0.12f
        else -> 0f
    }
}

/** Keep only blows in flight. Bit order matches the original ascending pitch traversal. */
internal class MalletMotion(count: Int) {
    init {
        require(count in 1..Long.SIZE_BITS)
    }

    private val hit = LongArray(count)
    private val shown = FloatArray(count)
    private var active = 0L

    fun strike(index: Int, nowNanos: Long) {
        hit[index] = nowNanos
        active = active or (1L shl index)
    }

    inline fun frame(nowNanos: Long, pose: (Int, Float) -> Unit) {
        var pending = active
        while (pending != 0L) {
            val i = pending.countTrailingZeroBits()
            pending = pending and (pending - 1L)
            val f = strikeTravel(hit[i], nowNanos)
            // Both the instant of impact scheduling and a completed return have zero travel.
            if (f == 0f && nowNanos > hit[i]) active = active and (1L shl i).inv()
            if (abs(f - shown[i]) < 0.01f && !(f == 0f && shown[i] != 0f)) continue
            shown[i] = f
            pose(i, f)
        }
    }
}

/** Both facades and the cylinder share the same beat stroke. The stand shafts turn by bar. */
internal class BandDrivePose {
    var seconds = Double.NaN
        private set
    var bar = Double.NaN
        private set
    var degrees = -1f
        private set
    var turnWheels = false
        private set
    var turnShafts = false
        private set
    var moveGovernor = false
        private set

    fun update(pulse: PulseFrame) {
        turnWheels = seconds != pulse.wheelSeconds
        turnShafts = bar != pulse.motionBar
        seconds = pulse.wheelSeconds
        bar = pulse.motionBar
        // The clock already eases the shaft speed. Let the balls reach their exact resting pose.
        val angle = BandCouplingDesign.governorDegrees(pulse.motionBarsPerSecond)
        moveGovernor = abs(angle - degrees) > 0.05f || (angle == BandCouplingDesign.MIN_DEGREES && degrees != angle)
        if (moveGovernor) degrees = angle
    }
}

/**
 * Plays the band machines from the band notes the conductor hands over each frame. On the drum
 * kit each blow collapses the striker's bellows, which pulls its push rod and crank and throws
 * the arm; the cymbal then wobbles on its stand and the triangle sways on its hook. The
 * xylophone's 44 mallets are GPU instances that only turn. The two drive standards beside the
 * piano turn with the music: three shafts each (crank with coupling, flywheel and miter;
 * intermediate; pinned drum) and a flyball governor (spindle, two arms, two links, a sleeve).
 * Main thread only.
 */
class BandAutomataRig(
    private val lib: SaloonMaterialLibrary,
    private val keep: (AutoCloseable) -> Unit,
) {
    private val drums = DrumMachineDesign
    private val xylophone = XylophoneAutomatonDesign
    private val uploaded = HashMap<String, MeshResource>()

    private class StrikerParts(
        val spec: Striker,
        val arm: Entity,
        val board: Entity,
        val leather: Entity,
        val rod: Entity,
    ) {
        var hitNanos = 0L
        var shown = -1f
    }

    private var strikers: List<StrikerParts> = emptyList()
    private lateinit var beaterShadow: TransformComponent
    private lateinit var cymbal: TransformComponent
    private lateinit var triangle: TransformComponent
    private val cymbalAngle = ShownPosition()
    private val triangleAngle = ShownPosition()
    private var cymbalHit = 0L
    private var triangleHit = 0L
    private var nextStick = 0
    /** One row of the xylophone: its mallets and their pneumatics (boards, cloths, push rods). */
    private class MalletRow(
        val spec: Striker,
        val mallets: MeshInstancesResource,
        val boards: MeshInstancesResource,
        val rods: MeshInstancesResource,
    )

    /** A drive standard's moving parts: its shafts, and its governor's spindle, arms, links and sleeve. */
    private class DriveParts(
        val drive: MachineDrive,
        val shafts: List<TransformComponent>,
        val spindle: TransformComponent,
        val arms: List<TransformComponent>,
        val links: List<TransformComponent>,
        val sleeve: TransformComponent,
    )

    private val drives = mutableListOf<DriveParts>()

    private val drivePose = BandDrivePose()

    private var naturalRow: MalletRow? = null
    private var accidentalRow: MalletRow? = null
    private val mallets = MalletMotion(xylophone.BARS)
    private val malletIds = Array(xylophone.BARS) { "x${xylophone.FIRST_MIDI + it}" }
    private val malletPivots = Array(xylophone.BARS) { xylophone.malletPivot(xylophone.FIRST_MIDI + it).vec() }
    private val malletOffsets = Array(xylophone.BARS) { V3(xylophone.barX(xylophone.FIRST_MIDI + it), 0f, 0f) }

    private class Turning(
        val rotor: BandClockwork.Rotor,
        val transform: TransformComponent,
        val shadow: TransformComponent,
    )

    private val turning = ArrayList<Turning>()
    private lateinit var barrel: TransformComponent

    private fun mount(
        parent: Entity,
        bank: BandClockwork,
        meshes: Map<BandClockwork.Rotor, PreparedMesh>,
        shadows: Map<BandClockwork.Rotor, ClockworkShadow>,
    ) {
        for (rotor in bank.rotors) {
            val resource = meshes.getValue(rotor).upload().also(keep)
            val model = ModelEntity(resource, lib.wheel(rotor.material))
            lib.illuminate(model, if (bank === BandClockwork.DRUMS) SaloonProbe.DRUMS else SaloonProbe.XYLO)
            model.setName("clockwork_${bank.name}_${rotor.shaft.name}")
            val transform = model.transform()
            transform.setPosition(rotor.pivot.vec())
            parent.addChild(model)
            // A sibling keeps the light offset fixed in cabinet space as the cut-out turns.
            val shadow = shadows.getValue(rotor)
            val receiver = ModelEntity(shadow.patch.upload().also(keep), lib.contact(shadow.mask))
            receiver.setName("shadow_${bank.name}_${rotor.shaft.name}")
            val projected = receiver.transform()
            projected.setPosition(shadow.origin.vec())
            parent.addChild(receiver)
            turning.add(Turning(rotor, transform, projected))
        }
    }

    fun clockworkSummary() = BandClockwork.ALL.joinToString(" ") {
        "${it.name}_gear_deg=${Math.toDegrees(it.centre.radians(drivePose.seconds).toDouble()).toInt()}"
    } + " cylinder_deg=${Math.toDegrees(MusicBarrel.radians(drivePose.seconds).toDouble()).toInt()}"

    suspend fun attach(
        root: Entity,
        meshes: Map<BandClockwork.Rotor, PreparedMesh>,
        cylinder: Map<SaloonMaterial, PreparedMesh>,
        shadows: Map<BandClockwork.Rotor, ClockworkShadow>,
        driveMeshes: PreparedDrives,
        driveMap: TextureResource?,
        contact: Material,
        yieldForInput: suspend () -> Unit,
    ) {
        val kit = machine(root, "drum_machine", drums.PLACEMENT)
        fun patch(name: String, geometry: () -> MeshBuilder) = ModelEntity(mesh(name, geometry), contact).apply {
            setName(name)
            kit.addChild(this)
        }
        patch("drum_deck_contact", DrumContact::deck)
        beaterShadow = patch("drum_beater_contact", DrumContact::felt).transform()
        strikers = drums.STRIKERS.map { s ->
            yieldForInput()
            striker(kit, s)
        }
        cymbal =
            ModelEntity(mesh("cymbal", drums::cymbal), lib.cymbal()).apply {
                setName("cymbal")
                lib.illuminate(this, SaloonProbe.PERCUSSION)
                transform().setPosition(drums.CYMBAL.vec())
                kit.addChild(this)
            }.transform().also {
                it.setQuaternion(qx(drums.CYMBAL_TILT))
            }
        triangle = model(kit, "triangle", "triangle", { drums.triangle() }, SaloonMaterial.STEEL, drums.TRIANGLE_HOOK).transform()

        val xylo = machine(root, "xylophone_automaton", xylophone.PLACEMENT)
        yieldForInput()
        mount(kit, BandClockwork.DRUMS, meshes, shadows)
        yieldForInput()
        val axis = Entity().apply { setName("music_box_cylinder") }
        barrel = axis.transform().also { it.setPosition(MusicBarrel.PIVOT.vec()) }
        for ((material, part) in cylinder) {
            val model = ModelEntity(part.upload().also(keep), lib.wheel(material))
            lib.illuminate(model, SaloonProbe.DRUMS)
            model.setName("cylinder_${material.name.lowercase()}")
            axis.addChild(model)
        }
        kit.addChild(axis)
        mount(xylo, BandClockwork.XYLOPHONE, meshes, shadows)
        val finishes = driveMeshes.parts.values.map { it.first }.distinct().associateWith { lib.driveMetal(it, driveMap) }
        for (d in MachineDrives.ALL) {
            yieldForInput()
            drives += drive(root, d, driveMeshes, finishes)
        }
        yieldForInput()
        val notes = xylophone.FIRST_MIDI..xylophone.LAST_MIDI
        naturalRow = row(xylo, "natural", xylophone.NATURAL_MALLET, notes.filter { !xylophone.isAccidental(it) })
        accidentalRow = row(xylo, "accidental", xylophone.ACCIDENTAL_MALLET, notes.filter { xylophone.isAccidental(it) })
        frame(0L, PulseFrame())
    }

    /**
     * A drive standard's moving parts in stage space: each shaft turns about its own axis (its
     * mesh carries stage x), and the governor's spindle turns about its own vertical with the arms,
     * links and sleeve riding on it.
     */
    private fun drive(
        root: Entity,
        d: MachineDrive,
        meshes: PreparedDrives,
        finishes: Map<SaloonMaterial, Material>,
    ): DriveParts {
        val probe = SaloonProbe.entries.single { it.drive === d }
        fun mount(parent: Entity, name: String, at: V3): Entity {
            val (material, mesh) = meshes.parts.getValue(name)
            return ModelEntity(mesh.upload().also(keep), finishes.getValue(material)).apply {
                setName(name)
                lib.illuminate(this, probe)
                transform().setPosition(at.vec())
                parent.addChild(this)
            }
        }
        val shafts = d.train.shafts.map { mount(root, "${it.name}_shaft", V3(0f, it.y, it.z)) }
        val name = "${d.name}_governor"
        val spindle = mount(root, name, d.spindleBase)
        val arms = listOf(1f, -1f).mapIndexed { k, sign ->
            mount(spindle, "${name}_arm_$k", BandCouplingDesign.hinge(sign))
        }
        val links = List(2) { k -> mount(spindle, "${name}_link_$k", V3.ZERO) }
        val sleeve = mount(spindle, "${name}_sleeve", V3.ZERO)
        return DriveParts(
            d,
            shafts.map { it.transform() },
            spindle.transform(),
            arms.map { it.transform() },
            links.map { it.transform() },
            sleeve.transform(),
        )
    }

    /** Starts the blows for this frame's band notes. */
    fun hit(
        notes: List<PerformanceNote>,
        nowNanos: Long,
    ) {
        for (n in notes) {
            when (n.instrument) {
                Instrument.XYLOPHONE -> {
                    val i = n.midi - xylophone.FIRST_MIDI
                    if (i in 0 until xylophone.BARS) mallets.strike(i, nowNanos)
                }
                Instrument.TRAPS ->
                    when (n.midi) {
                        TrapsNote.BASS_DRUM -> strike(drums.BASS, nowNanos)
                        TrapsNote.SNARE -> {
                            strike(drums.STICKS[nextStick], nowNanos)
                            nextStick = 1 - nextStick
                        }
                        TrapsNote.CRASH -> {
                            strike(drums.CYMBAL_BEATER, nowNanos)
                            cymbalHit = nowNanos
                        }
                        TrapsNote.TRIANGLE -> {
                            strike(drums.TRIANGLE_BEATER, nowNanos)
                            triangleHit = nowNanos
                        }
                        TrapsNote.WOODBLOCK -> strike(drums.WOODBLOCK_MALLET, nowNanos)
                    }
                Instrument.PIANO -> Unit
            }
        }
    }

    /** Keep each gear and its cut-out shadow on the very same angle through coast and resume. */
    private fun updateDrives(pulse: PulseFrame) {
        drivePose.update(pulse)
        if (drivePose.turnWheels) {
            val seconds = drivePose.seconds
            barrel.setQuaternion(qxRad(MusicBarrel.radians(seconds)))
            for (i in turning.indices) {
                val part = turning[i]
                val half = part.rotor.radians(seconds) * 0.5f
                val rotation = Quat(0f, 0f, sin(half), cos(half))
                part.transform.setQuaternion(rotation)
                part.shadow.setQuaternion(rotation)
            }
        }
        if (drivePose.turnShafts) {
            for (p in drives) {
                val d = p.drive
                val input = d.inputRadians(drivePose.bar)
                for (i in p.shafts.indices) {
                    p.shafts[i].setQuaternion(qxRad(d.train.shafts[i].angle(input)))
                }
                p.spindle.setQuaternion(qyRad(d.spindleRadians(d.crank.angle(input))))
            }
        }
        if (drivePose.moveGovernor) {
            val g = BandCouplingDesign
            val degrees = drivePose.degrees
            val sleeve = Vector3(0f, g.sleeveY(degrees), 0f)
            for (p in drives) p.sleeve.setPosition(sleeve)
            for (k in 0..1) {
                val sign = if (k == 0) 1f else -1f
                val arm = qz(sign * degrees)
                val foot = g.linkFoot(degrees, sign).vec()
                val link = qz(g.linkDegrees(degrees, sign))
                for (p in drives) {
                    p.arms[k].setQuaternion(arm)
                    p.links[k].setPosition(foot)
                    p.links[k].setQuaternion(link)
                }
            }
        }
    }

    /** In-flight blows finish in real time even when the score and the drives have stopped. */
    fun frame(nowNanos: Long, pulse: PulseFrame) {
        updateDrives(pulse)
        for (p in strikers) {
            if (p.hitNanos == 0L && p.shown == 0f) continue
            val f = strikeTravel(p.hitNanos, nowNanos)
            if (f == 0f && nowNanos > p.hitNanos) p.hitNanos = 0L
            if (abs(f - p.shown) < 0.01f && !(f == 0f && p.shown != 0f)) continue
            p.shown = f
            val s = p.spec
            p.arm.transform().setQuaternion(qx(s.strikeDegrees * f))
            if (s === drums.BASS) {
                val pose = DrumContact.pose(f)
                beaterShadow.setPosition(pose.centre.vec())
                beaterShadow.setScaleVector(Vector3(pose.radius, pose.radius, 1f))
            }
            val degrees = s.bellowsDegrees(f)
            p.board.transform().setQuaternion(qx(-degrees))
            p.leather.transform().setScaleVector(Vector3(1f, PlayerPianoMotion.bellowsHeight(s.bellows, degrees), 1f))
            placeRod(p.rod, s.lidTip(degrees), s.crankAt(f))
        }
        val tilt = drums.CYMBAL_TILT + 5f * ring(cymbalHit, nowNanos, 0.9f, 3.1f)
        val sway = 6f * ring(triangleHit, nowNanos, 1.2f, 1.6f)
        if (cymbalAngle.changed(tilt)) cymbal.setQuaternion(qx(tilt))
        if (triangleAngle.changed(sway)) triangle.setQuaternion(qz(sway))
        mallets.frame(nowNanos) { i, f ->
            val midi = xylophone.FIRST_MIDI + i
            val row = if (xylophone.isAccidental(midi)) accidentalRow else naturalRow
            if (row != null) pose(row, midi, f)
        }
    }

    /** Mallet [midi] at strike fraction [f]: the mallet turns, its pneumatic closes, its rod follows. */
    private fun pose(
        row: MalletRow,
        midi: Int,
        f: Float,
    ) {
        val s = row.spec
        val index = midi - xylophone.FIRST_MIDI
        val x = malletOffsets[index]
        val id = malletIds[index]
        row.mallets.update(id, Transform(malletPivots[index], qx(s.strikeDegrees * f), ONE))
        val degrees = s.bellowsDegrees(f)
        row.boards.update(id, Transform((s.boardOrigin + x).vec(), qx(-degrees), ONE))
        val tip = s.lidTip(degrees) + x
        val d = s.crankAt(f) + x - tip
        row.rods.update(id, Transform(tip.vec(), qxRad(atan2(d.z, d.y)), ONE))
    }

    private fun strike(
        spec: Striker,
        nowNanos: Long,
    ) {
        strikers.firstOrNull { it.spec === spec }?.hitNanos = nowNanos
    }

    private fun machine(
        root: Entity,
        name: String,
        placement: MachinePlacement,
    ): Entity =
        Entity().apply {
            setName(name)
            transform().setPosition(placement.position.vec())
            transform().setQuaternion(qy(placement.yawDegrees))
            root.addChild(this)
        }

    private fun striker(
        parent: Entity,
        s: Striker,
    ): StrikerParts {
        val arm = model(parent, s.name, "arm_${s.name}", { drums.arm(s) }, s.arm, s.pivot)
        model(arm, "${s.name}_head", "ball_${s.ballRadius}", { drums.ballHead(s.ballRadius) }, s.ball, s.headRest)
        val key = "bellows_${s.bellows.width}"
        val board = model(parent, "${s.name}_bellows", "board_$key", { PlayerPianoMechanism.bellowsBoard(s.bellows) }, s.boardWood, s.boardOrigin)
        val leather = model(parent, "${s.name}_cloth", "leather_$key", { PlayerPianoMechanism.bellowsLeather(s.bellows) }, SaloonMaterial.LEATHER, s.bellows.hinge)
        val rod = model(parent, "${s.name}_rod", "rod", { PlayerPianoMechanism.connectingRod(0.0035f) }, SaloonMaterial.STEEL, s.crank)
        return StrikerParts(s, arm, board, leather, rod)
    }

    private fun row(
        parent: Entity,
        name: String,
        s: Striker,
        notes: List<Int>,
    ): MalletRow {
        fun stream(part: String): MeshInstancesResource {
            val instances = notes.map { midi ->
                val index = midi - xylophone.FIRST_MIDI
                MeshInstancesResource.Instance(malletIds[index], Transform(malletPivots[index], IDENTITY, ONE))
            }
            return MeshInstancesResource.create("${name}_$part", instances).also(keep)
        }
        fun layer(
            resource: MeshInstancesResource,
            part: String,
            material: SaloonMaterial,
            build: () -> MeshBuilder,
        ) {
            val key = "${name}_$part"
            ModelEntity(mesh(key, build), lib.percussion(material)).apply {
                setName(key)
                lib.illuminate(this, SaloonProbe.MALLETS)
                requireNotNull(components[ModelComponent::class.java]).meshInstances = resource
                parent.addChild(this)
            }
        }
        val row = MalletRow(s, stream("mallets"), stream("pneumatic_boards"), stream("push_rods"))
        layer(row.mallets, "mallets", s.arm) { xylophone.malletArm(s) }
        layer(row.mallets, "heads", s.ball) { xylophone.malletHead(s) }
        layer(row.boards, "pneumatic_boards", s.boardWood) { xylophone.pneumaticBoard(s) }
        layer(row.boards, "pneumatic_cloths", SaloonMaterial.LEATHER) { xylophone.pneumaticCloth(s) }
        layer(row.rods, "push_rods", SaloonMaterial.STEEL) { xylophone.pushRod(s) }
        for (midi in notes) pose(row, midi, 0f)
        return row
    }

    /** Aims a unit rod (+Y) from [from] to [to]; both lie in one YZ plane of the machine. */
    private fun placeRod(
        rod: Entity,
        from: V3,
        to: V3,
    ) {
        val d = to - from
        rod.transform().apply {
            setPosition(from.vec())
            setQuaternion(qxRad(atan2(d.z, d.y)))
            setScaleVector(Vector3(1f, d.length(), 1f))
        }
    }

    private fun ring(
        at: Long,
        now: Long,
        decay: Float,
        hz: Float,
    ): Float {
        if (at == 0L) return 0f
        val t = (now - at) / 1e9f
        if (t < 0f || t > decay * 5f) return 0f
        return exp(-t / decay) * sin(2f * PI.toFloat() * hz * t)
    }

    private fun model(
        parent: Entity,
        name: String,
        meshKey: String,
        build: () -> MeshBuilder,
        material: SaloonMaterial,
        position: V3,
    ): Entity =
        ModelEntity(mesh(meshKey, build), lib.percussion(material)).apply {
            setName(name)
            lib.illuminate(this, SaloonProbe.PERCUSSION)
            transform().setPosition(position.vec())
            parent.addChild(this)
        }

    private fun mesh(
        key: String,
        build: () -> MeshBuilder,
    ): MeshResource = uploaded.getOrPut(key) { PreparedMesh.from("band_$key", build()).upload().also(keep) }

    private fun Entity.transform(): TransformComponent =
        requireNotNull(components[TransformComponent::class.java]) { "PICO entity has no TransformComponent" }

    private companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)
        val ONE = Vector3(1f, 1f, 1f)

        fun qx(degrees: Float): Quat = qxRad(Math.toRadians(degrees.toDouble()).toFloat())

        fun qxRad(radians: Float): Quat = Quat(sin(radians / 2f), 0f, 0f, cos(radians / 2f))

        fun qy(degrees: Float): Quat {
            val r = Math.toRadians(degrees.toDouble() / 2.0)
            return Quat(0f, sin(r).toFloat(), 0f, cos(r).toFloat())
        }

        fun qyRad(radians: Float): Quat = Quat(0f, sin(radians / 2f), 0f, cos(radians / 2f))

        fun qz(degrees: Float): Quat {
            val r = Math.toRadians(degrees.toDouble() / 2.0)
            return Quat(0f, 0f, sin(r).toFloat(), cos(r).toFloat())
        }
    }
}
