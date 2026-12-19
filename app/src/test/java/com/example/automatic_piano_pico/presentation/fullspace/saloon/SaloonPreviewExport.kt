package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.domain.PerformanceParser
import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollTimeline
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollWindowSpec
import com.example.automatic_piano_pico.presentation.fullspace.roll.rollLaneOffset
import java.io.File
import kotlin.math.atan2
import org.junit.Test

/**
 * Developer preview, not an assertion: when `SALOON_OBJ_DIR` is set, writes the code-built room,
 * case, mechanism and room machines (moving parts posed mid-performance) and the keys as one OBJ
 * per material in stage space, so the layout can be rendered offline in Blender
 * (`tools/saloon_assets/render_preview.py`) without a headset.
 */
class SaloonPreviewExport {
    private val out = LinkedHashMap<String, MutableList<Pair<MeshBuilder, (V3) -> V3>>>()

    private fun add(
        material: String,
        builder: MeshBuilder,
        place: (V3) -> V3,
    ) {
        out.getOrPut(material) { mutableListOf() } += builder to place
    }

    @Test
    fun exportWhenRequested() {
        val dir = System.getenv("SALOON_OBJ_DIR")?.let(::File) ?: return
        dir.mkdirs()
        val piano = SaloonRoomDesign.PIANO_POSITION
        val inPiano: (V3) -> V3 = { it + piano }
        MeshSet().also {
            SaloonRoomDesign.build(it)
            SaloonAutomataDesign.buildStatic(it)
            BandAutomataDesign.build(it)
        }.entries().forEach { (m, b) -> add(m.name, b) { v -> v } }
        for (bank in BandClockwork.ALL) for (rotor in bank.rotors) {
            val turn = Rot3.aboutZ(Math.toDegrees(rotor.radians(0.0).toDouble()).toFloat())
            add(rotor.material.name, rotor.mesh()) { v -> bank.placement.place(rotor.pivot + turn.apply(v)) }
        }
        // Band machines, a few strikers caught mid-blow.
        val kit = DrumMachineDesign
        val kitPlace = kit.PLACEMENT
        for ((material, mesh) in MusicBarrel.movingParts()) {
            add(material.name, mesh) { v -> kitPlace.place(MusicBarrel.PIVOT + v) }
        }
        kit.STRIKERS.forEachIndexed { i, st ->
            val f = if (i % 2 == 0) 1f else 0f
            val turn = Rot3.aboutX(st.strikeDegrees * f)
            add(st.arm.name, kit.arm(st)) { v -> kitPlace.place(turn.apply(v) + st.pivot) }
            add(st.ball.name, kit.ballHead(st.ballRadius)) { v -> kitPlace.place(turn.apply(st.headRest + v) + st.pivot) }
            val deg = st.bellowsDegrees(f)
            val lid = Rot3.aboutX(-deg)
            add(st.boardWood.name, PlayerPianoMechanism.bellowsBoard(st.bellows)) { v -> kitPlace.place(lid.apply(v) + st.bellows.hinge + V3(0f, Striker.BOARD / 2f, 0f)) }
            val h = PlayerPianoMotion.bellowsHeight(st.bellows, deg)
            add("LEATHER", PlayerPianoMechanism.bellowsLeather(st.bellows)) { v -> kitPlace.place(V3(v.x, v.y * h, v.z) + st.bellows.hinge) }
            add("STEEL", MeshBuilder().also { PlayerPianoMechanism.tube(it, st.lidTip(deg), st.crankAt(f), 0.003f) }) { v -> kitPlace.place(v) }
        }
        val cymbalTilt = Rot3.aboutX(kit.CYMBAL_TILT)
        add("BRASS", kit.cymbal()) { v -> kitPlace.place(cymbalTilt.apply(v) + kit.CYMBAL) }
        add("STEEL", kit.triangle()) { v -> kitPlace.place(v + kit.TRIANGLE_HOOK) }
        // The drive standards and their governors, a little way into a bar, balls half out.
        for (drive in MachineDrives.ALL) {
            val input = drive.inputRadians(0.37)
            for (shaft in drive.train.shafts) {
                add(MachineDrives.material(drive, shaft).name, MachineDrives.shaftMesh(drive, shaft), posedRad(V3(0f, shaft.y, shaft.z), shaft.angle(input), V3.ZERO))
            }
            val governor = BandCouplingDesign.posedGovernor(drive, BandCouplingDesign.governorDegrees(0.5f), drive.spindleRadians(drive.crank.angle(input)))
            for ((m, b) in governor.entries()) add(m.name, b) { v -> v }
        }
        val xy = XylophoneAutomatonDesign
        for (midi in xy.FIRST_MIDI..xy.LAST_MIDI) {
            val st = xy.striker(midi)
            val turn = Rot3.aboutX(if (midi % 7 == 3) st.strikeDegrees else 0f)
            fun pose(v: V3) = xy.PLACEMENT.place(turn.apply(v) + xy.malletPivot(midi))
            add(st.arm.name, xy.malletArm(st), ::pose)
            add(st.ball.name, xy.malletHead(st), ::pose)
        }
        for (f in SaloonAutomataDesign.ROOM_FLAMES) {
            add("FLAME", MeshBuilder().apply { lathe(V3(0f, -0.012f, 0f), listOf(0f to 0f, 0.006f to 0.006f, 0.0075f to 0.014f, 0f to 0.036f), 10) }) { v -> v + f }
        }
        MeshSet().also {
            PlayerPianoDesign.buildCase(it)
            PlayerPianoMechanism.buildStatic(it)
        }.entries().forEach { (m, b) -> add(m.name, b, inPiano) }

        buildPianoAction(piano)
        buildRoomAction()

        for ((material, parts) in out) {
            File(dir, "$material.obj").bufferedWriter().use { w ->
                var base = 1
                w.write("o $material\n")
                for ((builder, place) in parts) {
                    val p = builder.positionsArray()
                    val idx = builder.indexArray()
                    for (v in 0 until builder.vertexCount) {
                        val q = place(V3(p[v * 3], p[v * 3 + 1], p[v * 3 + 2]))
                        w.write("v ${q.x} ${q.y} ${q.z}\n")
                    }
                    for (t in 0 until idx.size / 3) {
                        w.write("f ${idx[t * 3] + base} ${idx[t * 3 + 1] + base} ${idx[t * 3 + 2] + base}\n")
                    }
                    base += builder.vertexCount
                }
            }
        }
    }

    /** Export each moving arm separately for animation, or merge both into the still. */
    internal fun roomAction(
        motionSeconds: Double = 0.0,
        includeOrrery: Boolean = true,
    ): Map<String, List<Pair<MeshBuilder, (V3) -> V3>>> {
        val room = SaloonPreviewExport()
        room.buildRoomAction(motionSeconds, includeOrrery)
        return room.out
    }

    /** Both materials rotate as a unit around the same stage-space pivot as the runtime arm. */
    internal fun orreryAction(
        orbit: OrreryDesign.Orbit,
        motionSeconds: Double = 0.0,
    ): Map<String, List<Pair<MeshBuilder, (V3) -> V3>>> {
        val rotation = Rot3.aboutY(orbit.degreesAt(motionSeconds))
        val place: (V3) -> V3 = { v -> orbit.pivot + rotation.apply(v) }
        return mapOf(
            SaloonMaterial.BRASS.name to listOf(orbit.arm() to place),
            SaloonMaterial.BLUED_STEEL.name to listOf(orbit.globe() to place),
        )
    }

    private fun buildRoomAction(motionSeconds: Double = 0.0, includeOrrery: Boolean = true) {
        val a = SaloonAutomataDesign
        val swing = Rot3.aboutZ(a.PENDULUM_SWING_DEGREES)
        add("BRASS", a.pendulum()) { v -> swing.apply(v) + a.PENDULUM_PIVOT }
        add("EBONY_TRIM", a.clockHand(a.DIAL_RADIUS * 0.82f, 0.006f)) { v -> Rot3.aboutZ(-60f).apply(v) + a.DIAL_CENTER + V3(0f, 0f, 0.006f) }
        add("EBONY_TRIM", a.clockHand(a.DIAL_RADIUS * 0.55f, 0.009f)) { v -> Rot3.aboutZ(-250f).apply(v) + a.DIAL_CENTER + V3(0f, 0f, 0.003f) }
        add("IRON", a.lineShaft()) { v -> v + V3(0f, SaloonRoomDesign.SHAFT_Y, SaloonRoomDesign.SHAFT_Z) }
        add("IRON", a.motorPulley()) { v -> v + V3(a.DRIVE_X, a.MOTOR_AXIS.y, a.MOTOR_AXIS.z) }
        SaloonRoomDesign.FAN_X.forEachIndexed { i, x ->
            val spin = Rot3.aboutY(20f + i * 35f)
            val at = V3(x, SaloonRoomDesign.FAN_HUB_Y, SaloonRoomDesign.SHAFT_Z)
            add("BRASS", a.fanRotor()) { v -> spin.apply(v) + at }
            add("WALNUT", a.fanBlades()) { v -> spin.apply(v) + at }
            add("BRASS", a.fanArms()) { v -> spin.apply(v) + at }
        }
        if (includeOrrery) {
            for (orbit in OrreryDesign.ORBITS) {
                for ((material, parts) in orreryAction(orbit, motionSeconds)) {
                    out.getOrPut(material) { mutableListOf() }.addAll(parts)
                }
            }
        }
        for (g in SaloonRoomDesign.GLASSES) {
            add("GLASS", a.tumbler()) { v -> v + g }
            add("WHISKEY", a.whiskey()) { v -> v + g }
        }
    }

    /** Share the exact posed meshes between the OBJ preview and the Cycles design export. */
    internal fun pianoAction(): Map<String, List<Pair<MeshBuilder, (V3) -> V3>>> {
        buildPianoAction(SaloonRoomDesign.PIANO_POSITION)
        return out
    }

    private fun buildPianoAction(piano: V3) {
        val m = PlayerPianoMechanism
        val d = PlayerPianoDesign
        val file = File("src/main/assets/demo_clockwork_frontier.performance.json")
        val piece = PerformanceParser().parse(file.name, file.readText())
        val timeline = PianoRollTimeline.from(piece)
        val time = 15.64
        val playing = timeline.notes.filter { it.start <= time && it.end > time }.map { it.midi }.toSet()
        for (midi in PianoKeyboardGeometry.FIRST_MIDI..PianoKeyboardGeometry.LAST_MIDI) {
            val down = midi in playing
            val hammerDeg = if (down) m.strikeDegrees(midi) * (if (midi % 2 == 0) 1f else 0.45f) else 0f
            add("MAPLE", m.hammerWood(), posed(m.hammerPivot(midi), hammerDeg, piano))
            add("FELT_WHITE", m.hammerFelt(), posed(m.hammerPivot(midi), hammerDeg, piano))
            if (m.hasDamper(midi)) {
                val deg = if (down) m.DAMPER_LIFT_DEGREES else 0f
                add("STEEL", m.damperWire(), posed(m.damperPivot(midi), deg, piano))
                add("MAPLE", m.damperWood(), posed(m.damperPivot(midi), deg, piano))
                add("FELT_WHITE", m.damperFelt(), posed(m.damperPivot(midi), deg, piano))
            }
            val p = -m.pneumaticDegrees(if (down) 1f else 0f)
            add("MAPLE", m.pneumaticLid(), posed(m.pneumaticHinge(midi), p, piano))
            add("LEATHER", m.pneumaticSkirt(), posed(m.pneumaticHinge(midi), p, piano))
            val black = PianoKeyboardGeometry.isBlack(midi)
            val key = KeyProfile.forNote(midi).mesh()
            val keyDeg = if (down) PlayerPianoDesign.PRESS_DEGREES else 0f
            add(if (black) "EBONY_KEY" else "IVORY_KEY", key, posed(PlayerPianoDesign.keyCenter(midi, keyDeg), keyDeg, piano))
        }

        // Use the shipped piece and the same window as the player.
        val spec = PianoRollWindowSpec()
        val speed = PlayerPianoMotion.NOMINAL_PAPER_SPEED
        val winding = PaperWinding(piece.duration.toFloat() * speed)
        val travel = time.toFloat() * speed
        val clip = DoubleArray(2)
        val tracker = d.BOTTOM_EDGE + V3(0f, spec.pastSeconds.toFloat() * speed, 0f)
        val paper = MeshBuilder().apply {
            roundedBox(d.ROLL_CENTER, V3(d.ROLL_WIDTH, d.ROLL_HEIGHT, 0.0006f))
            fun span(edge: V3, axis: V3, r: Float) {
                val p = m.paperTangent(edge, axis, r)
                val half = V3(d.ROLL_WIDTH / 2f, 0f, 0f)
                quad(edge - half, edge + half, p + half, p - half)
            }
            span(d.TOP_EDGE, d.TOP_SPOOL_CENTER, winding.topRadius(travel))
            span(d.BOTTOM_EDGE, d.BOTTOM_SPOOL_CENTER, winding.bottomRadius(travel))
        }
        add("PAPER", paper) { it + piano }
        val holes = MeshBuilder()
        timeline.forEachVisible(time, spec, 160) { i ->
            val note = timeline.notes[i]
            if (spec.clip(note, time, clip)) {
                val x = rollLaneOffset(note.midi) * m.TRACKER_HOLE_PITCH * PianoKeyboardGeometry.KEY_COUNT
                val y = ((clip[0] + clip[1]) * 0.5 - time).toFloat() * speed
                val h = ((clip[1] - clip[0]).toFloat() * speed).coerceAtLeast(0.0012f)
                holes.roundedBox(tracker + V3(x, y, 0.0009f), V3(m.TRACKER_HOLE_PITCH * 0.62f, h, 0.0005f))
            }
        }
        add("EBONY_TRIM", holes) { it + piano }
        add("BRASS", MeshBuilder().apply {
            roundedBox(tracker + V3(0f, 0f, 0.0022f), V3(d.ROLL_WIDTH * 1.04f, 0.0032f, 0.0026f))
        }) { it + piano }
        val bottomRad = winding.bottomRadians(travel)
        val top = winding.topRadians(travel)
        val supply = PreparedMechanism.spoolFlanges().also(PlayerPianoCounter::addWorm)
        add("BRASS", supply, posedRad(d.TOP_SPOOL_CENTER, top, piano))
        add("BRASS", PreparedMechanism.spoolFlanges(), posedRad(d.BOTTOM_SPOOL_CENTER, bottomRad, piano))
        for (shaft in PlayerPianoCounter.train.shafts) {
            val angle = PlayerPianoCounter.radians(shaft, top)
            val turn = Rot3.aboutZ(Math.toDegrees(angle.toDouble()).toFloat())
            add("BRASS", PlayerPianoCounter.wheel(shaft)) { turn.apply(it) + PlayerPianoCounter.axis(shaft) + piano }
        }
        add("PAPER", m.paperWinding(), scaled(d.TOP_SPOOL_CENTER, V3(1f, winding.topRadius(travel), winding.topRadius(travel)), piano))
        add("PAPER", m.paperWinding(), scaled(d.BOTTOM_SPOOL_CENTER, V3(1f, winding.bottomRadius(travel), winding.bottomRadius(travel)), piano))
        add("BRASS", m.sprocket(m.TAKE_UP_SPROCKET_RADIUS, m.TAKE_UP_SPROCKET_TEETH), posedRad(V3(m.TRANSMISSION_X, d.BOTTOM_SPOOL_CENTER.y, d.BOTTOM_SPOOL_CENTER.z), bottomRad, piano))
        val links = m.CHAIN_LINKS
        val offset = PlayerPianoMotion.chainTravel(bottomRad)
        for (i in 0 until links) {
            val (pt, dir) = m.CHAIN.at(offset + i * m.CHAIN_PITCH)
            add("STEEL", m.chainLink(), posedRad(V3(m.TRANSMISSION_X, pt.u, pt.v), atan2(dir.v, dir.u), piano))
        }
        val crank = PlayerPianoMotion.crankRadians(bottomRad)
        add("STEEL", m.crankshaft(), posedRad(m.CRANKSHAFT_CENTER, crank, piano))
        // Side gear towers, turned to the same moment.
        for (train in PlayerPianoGears.TRAINS) {
            val input = if (train.side < 0f) winding.topRadians(travel) else crank
            for (shaft in train.shafts) add("BRASS", PlayerPianoGears.shaftWheels(train, shaft), posedRad(V3(0f, shaft.y, shaft.z), shaft.angle(input), piano))
        }
        for (k in 0 until m.MOTOR_PNEUMATICS) {
            val deg = m.motorLidDegrees(k, crank)
            add("MAPLE", m.motorLid(), posed(m.motorLidHinge(k), -deg, piano))
            add("LEATHER", m.bellowsLeather(PreparedMechanism.MOTOR_BELLOWS), scaled(m.motorLidHinge(k), V3(1f, PlayerPianoMotion.bellowsHeight(PreparedMechanism.MOTOR_BELLOWS, deg), 1f), piano))
            link(m.motorRod(), m.motorLidAttach(k, deg), m.crankPin(k, crank), piano)
            val slide = m.slideValve(k, crank)
            add("BRASS", m.slideValve(), posed(slide, 0f, piano))
            link(m.valveRod(), slide + m.VALVE_EYE, m.eccentric(k, crank), piano)
        }
        val gov = PlayerPianoMotion.governorDegrees(1f, crank, 1f)
        bellows(m.GOVERNOR, -gov, piano)
        val g = m.GOVERNOR
        val spring = g.hinge + m.rotateX(V3(0f, 0.014f, g.depth * 0.8f), -gov)
        link(m.returnSpring(), spring, V3(spring.x, g.hinge.y + 0.072f, spring.z), piano, stretch = true)
        for (handle in listOf(m.KNIFE_VALVE, PlayerPianoCasework.sustainLever, PlayerPianoCasework.tempoLever)) {
            add("BRASS", m.brassHandle(), posed(handle, 0f, piano))
        }
        dial(m.TEMPO_DIAL, m.TEMPO_DIAL_RADIUS, PlayerPianoMotion.tempoGauge(1f), piano)
        bellows(m.SUSTAIN, -m.SUSTAIN.maxDegrees, piano)
        bellows(m.SOFT, -m.SOFT.maxDegrees, piano)

        // Wind: left foot down, right foot up.
        for (foot in 0..1) {
            val depth = PlayerPianoMotion.pedalDepth(foot, 2.0, 0.9f)
            val treadleDeg = PlayerPianoMotion.treadleDegrees(depth)
            add("IRON", m.treadle(), posed(m.TREADLE_HINGES[foot], -treadleDeg, piano))
            add("RUBBER", m.treadleTread(), posed(m.TREADLE_HINGES[foot], -treadleDeg, piano))
            val spec = m.EXHAUSTERS[foot]
            val ex = PlayerPianoMotion.exhausterDegrees(foot, depth)
            add("MAPLE", m.exhausterBoard(), posed(m.exhausterPivot(foot), ex, piano))
            add("LEATHER", m.bellowsLeather(spec), scaled(spec.hinge, V3(1f, -PlayerPianoMotion.bellowsHeight(spec, ex), 1f), piano))
            val arm = m.TREADLE_HINGES[foot] + m.rotateX(m.TREADLE_ARM, -treadleDeg)
            val grip = m.pitmanGrip(foot, ex)
            link(m.pitman(), arm, grip, piano)
            val seat = PlayerPianoWindwork.springSeat(spec, 0f, ex)
            link(m.returnSpring(), seat, PlayerPianoWindwork.socket(spec, 0f), piano, stretch = true)
        }
        val reservoir = PlayerPianoMotion.reservoirDegrees(2.0, 0.4f, 1f)
        bellows(m.RESERVOIR, -reservoir, piano)
        for (x in PlayerPianoWindwork.reservoirOffsets) {
            val seat = PlayerPianoWindwork.springSeat(m.RESERVOIR, x, -reservoir)
            link(m.returnSpring(), PlayerPianoWindwork.socket(m.RESERVOIR, x), seat, piano, stretch = true)
        }
        dial(PlayerPianoWindwork.dial, PlayerPianoWindwork.DIAL_RADIUS, PlayerPianoWindwork.reading(reservoir), piano)
    }

    private fun dial(center: V3, radius: Float, reading: Float, offset: V3) {
        val turn = Rot3.aboutZ(PlayerPianoMotion.gaugeDegrees(reading) - 90f)
        val base = center + V3(0f, 0f, 0.0085f) + offset
        add("EBONY_TRIM", PlayerPianoMechanism.gaugeNeedle(radius * 0.78f)) { turn.apply(it) + base }
        add("BRASS", PlayerPianoMechanism.gaugeHub()) { it + base }
    }

    private fun bellows(
        spec: BellowsSpec,
        degrees: Float,
        offset: V3,
    ) {
        val m = PlayerPianoMechanism
        add("MAPLE", m.bellowsBoard(spec), posed(spec.hinge + V3(0f, 0.007f, 0f), degrees, offset))
        add("LEATHER", m.bellowsLeather(spec), scaled(spec.hinge, V3(1f, PlayerPianoMotion.bellowsHeight(spec, -degrees), 1f), offset))
    }

    private fun link(mesh: MeshBuilder, from: V3, to: V3, offset: V3, stretch: Boolean = false) {
        val d = to - from
        val place = posedRad(from, atan2(d.z, d.y), offset)
        val scale = if (stretch) d.length() else 1f
        add("STEEL", mesh) { place(V3(it.x, it.y * scale, it.z)) }
    }

    private fun posed(
        pivot: V3,
        degrees: Float,
        offset: V3,
    ): (V3) -> V3 {
        val r = Rot3.aboutX(degrees)
        return { v -> r.apply(v) + pivot + offset }
    }

    private fun posedRad(
        pivot: V3,
        radians: Float,
        offset: V3,
    ): (V3) -> V3 = posed(pivot, Math.toDegrees(radians.toDouble()).toFloat(), offset)

    private fun scaled(
        pivot: V3,
        scale: V3,
        offset: V3,
    ): (V3) -> V3 = { v -> V3(v.x * scale.x, v.y * scale.y, v.z * scale.z) + pivot + offset }
}
