package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandAutomataTest {
    private val kit = DrumMachineDesign
    private val xy = XylophoneAutomatonDesign
    private val room = SaloonRoomDesign

    /** Something standing on the floor: a convex polygon (its corners in the room) over a range of heights. */
    private class Footprint(
        val name: String,
        val corners: List<V3>,
        val y0: Float,
        val y1: Float,
    ) {
        /** Whether the two volumes overlap (separating axes along every edge normal). */
        fun overlaps(o: Footprint): Boolean {
            if (y1 <= o.y0 || o.y1 <= y0) return false
            for (poly in listOf(corners, o.corners)) {
                for (i in poly.indices) {
                    val a = poly[i]
                    val b = poly[(i + 1) % poly.size]
                    val nx = -(b.z - a.z)
                    val nz = b.x - a.x
                    val p = corners.map { it.x * nx + it.z * nz }
                    val q = o.corners.map { it.x * nx + it.z * nz }
                    if (p.max() <= q.min() || q.max() <= p.min()) return false
                }
            }
            return true
        }

        /** Points every centimetre or so round the outline. */
        val outline: List<V3>
            get() =
                corners.indices.flatMap { i ->
                    val a = corners[i]
                    val b = corners[(i + 1) % corners.size]
                    val n = maxOf(2, ((b - a).length() / 0.01f).toInt())
                    (0 until n).map { k -> a + (b - a) * (k / n.toFloat()) }
                }

        /** Floor distance between two outlines that do not overlap. */
        fun gap(o: Footprint): Float = outline.minOf { p -> o.outline.minOf { q -> hypot(p.x - q.x, p.z - q.z) } }
    }

    private fun placed(
        name: String,
        p: MachinePlacement,
        x0: Float,
        x1: Float,
        z0: Float,
        z1: Float,
        y0: Float,
        y1: Float,
    ) = Footprint(name, listOf(V3(x0, 0f, z0), V3(x1, 0f, z0), V3(x1, 0f, z1), V3(x0, 0f, z1)).map(p::place), y0, y1)

    private fun box(
        name: String,
        x0: Float,
        x1: Float,
        z0: Float,
        z1: Float,
        y0: Float,
        y1: Float,
    ) = Footprint(name, listOf(V3(minOf(x0, x1), 0f, z0), V3(minOf(x0, x1), 0f, z1), V3(maxOf(x0, x1), 0f, z1), V3(maxOf(x0, x1), 0f, z0)), y0, y1)

    // The middle studs project farther than the end posts. Bound the swept
    // profile instead of extending the studs across the entire deck width.
    private val kitProfile = listOf(
        V3(kit.DECK_X0 - 0.02f, 0f, kit.DECK_Z0 - 0.02f),
        V3(kit.DECK_X0 - 0.02f, 0f, 0.340f),
        V3(-0.529f, 0f, BandClockwork.DRUMS.front),
        V3(0.770f, 0f, BandClockwork.DRUMS.front),
        V3(kit.DECK_X1 + 0.02f, 0f, 0.340f),
        V3(kit.DECK_X1 + 0.02f, 0f, kit.DECK_Z0 - 0.02f),
    )
    private val kitFootprint = Footprint("drum kit", kitProfile.map(kit.PLACEMENT::place), 0f, 1.5f)

    @Test
    fun `the drum footprint encloses the stands and every wheel through a full turn`() {
        fun checkPoint(x: Float, z: Float) {
            for (i in kitProfile.indices) {
                val a = kitProfile[i]
                val b = kitProfile[(i + 1) % kitProfile.size]
                if ((b.x - a.x) * (z - a.z) > (b.z - a.z) * (x - a.x) + 1e-6f) {
                    throw AssertionError("kit at ($x, $z) outside edge $i")
                }
            }
        }
        val bank = BandClockwork.DRUMS
        for (mesh in MeshSet().also(bank::buildStand).entries().values) {
            val points = mesh.positionsArray()
            for (i in points.indices step 3) checkPoint(points[i], points[i + 2])
        }
        for (rotor in bank.rotors) {
            val points = rotor.mesh().positionsArray()
            for (i in points.indices step 3) {
                val radius = hypot(points[i], points[i + 1])
                val z = rotor.pivot.z + points[i + 2]
                checkPoint(rotor.pivot.x - radius, z)
                checkPoint(rotor.pivot.x + radius, z)
            }
        }
    }

    /** The xylophone's frame, rails, wind chests and lamp shelf. */
    private val xyFootprint = placed("xylophone", xy.PLACEMENT, -xy.HALF_WIDTH - 0.04f, xy.LAMP_SHELF.x + 0.08f, xy.BACK_RAIL.z - 0.06f, BandClockwork.XYLOPHONE.front, 0f, 1.1f)

    private val piano: List<Footprint>
        get() {
            val pz = room.PIANO_POSITION.z
            val half = PlayerPianoDesign.CASE_WIDTH / 2f
            return listOf(
                box("piano", -half, half, pz - 0.345f, pz + 0.21f, 0f, PlayerPianoDesign.FRIEZE_TOP),
                box("piano lid", -half - 0.025f, half + 0.025f, pz - 0.36f, pz + 0.066f, PlayerPianoDesign.FRIEZE_TOP, PlayerPianoDesign.CASE_HEIGHT),
            )
        }

    /** A drive standard: its bed, its frame low and high (wheels, flywheel, drum, comb, governor). */
    private fun standard(d: MachineDrive): List<Footprint> {
        val m = MachineDrives
        val (x0, x1, z0, z1) = d.bed
        val inner = d.x(m.TAKE_OFF_BOSS_X)
        val outer = d.x(m.SPINDLE_X + BandCouplingDesign.ballCentre(BandCouplingDesign.MAX_DEGREES, 1f).x + BandCouplingDesign.BALL)
        val back = d.crank.z - m.BED_BACK
        return listOf(
            box("${d.name} bed", x0, x1, z0, z1, 0f, m.BED_HEIGHT),
            box("${d.name} frame", inner, outer, back, d.drum.z + 0.075f, m.BED_HEIGHT, 0.86f),
            box("${d.name} train", inner, outer, back, d.drum.z + 0.115f, 0.86f, PlayerPianoDesign.FRIEZE_TOP),
        )
    }

    private val lanterns: List<Footprint>
        get() = BandAutomataDesign.LANTERN_BASES.mapIndexed { i, b -> box("lantern $i", b.x - 0.058f, b.x + 0.058f, b.z - 0.058f, b.z + 0.058f, b.y - 0.015f, b.y + BandAutomataDesign.LANTERN_TOP) }

    private val posts: List<Footprint>
        get() = room.GALLERY_POSTS.map { box("post at $it", it - 0.085f, it + 0.085f, room.GALLERY_FRONT_Z - 0.125f, room.GALLERY_FRONT_Z + 0.045f, 0f, room.GALLERY_Y) }

    @Test
    fun `piano, drive standards, machines, lanterns and posts never overlap`() {
        val t = room.CARD_TABLE
        val furniture =
            buildList {
                add(box("card table", t.x - 0.6f, t.x + 0.6f, t.z - 0.6f, t.z + 0.6f, 0f, 1.2f))
                add(box("bar", room.BAR_FRONT_X - 0.7f, room.BAR_FRONT_X + 0.05f, room.BAR_Z0 - 0.1f, room.BAR_Z1 + 0.1f, 0f, 1.7f))
                for (p in room.PROPS.filter { it.asset == "bar_chair_round_01" }) add(box("stool at ${p.position}", p.position.x - 0.3f, p.position.x + 0.3f, p.position.z - 0.3f, p.position.z + 0.3f, 0f, 0.8f))
                add(box("control lectern", 0.3f, 0.95f, -0.6f, -0.15f, 0f, 1.3f))
            }
        val orchestrion = piano + MachineDrives.ALL.flatMap(::standard) + listOf(kitFootprint, xyFootprint) + lanterns
        val parts = orchestrion + posts + furniture
        for (i in orchestrion.indices) for (j in i + 1 until parts.size) {
            assertTrue("${parts[i].name} runs into ${parts[j].name}", !parts[i].overlaps(parts[j]))
        }
        // Inside the room, clear of the back wall and the stairs (the piano's own place is tested with it).
        for (f in orchestrion.filter { !it.name.startsWith("piano") }) for (c in f.corners) {
            assertTrue("${f.name} through the back wall at $c", c.z > room.BACK + 0.03f)
            assertTrue(c.x > room.LEFT + 0.3f && c.x < room.STAIR_X0 - 0.2f)
        }
    }

    @Test
    fun `the piano, its drive standards and its machines stand as one machine`() {
        val (left, right) = MachineDrives.ALL
        for ((d, machine) in listOf(left to kitFootprint, right to xyFootprint)) {
            val bed = standard(d).first()
            // Each standard stands a centimetre or two off the piano's flank...
            val (x0, x1, _, _) = d.bed
            assertTrue(minOf(abs(x0), abs(x1)) - PlayerPianoDesign.CASE_WIDTH / 2f in 0.005f..0.03f)
            // ...and each machine a few centimetres to two decimetres off its standard.
            val gap = machine.gap(bed)
            println("${machine.name}: ${"%.3f".format(gap)} m off the ${d.name} standard")
            assertTrue("${machine.name} stands ${gap} m off its standard", gap in 0.02f..0.2f)
        }
        // The kit is left of the piano and the xylophone right, each wholly beyond its standard.
        assertTrue(kitFootprint.corners.all { it.x < -MachineDrives.BED_OUTER_X })
        assertTrue(xyFootprint.corners.all { it.x > MachineDrives.BED_OUTER_X - 0.05f })
    }

    @Test
    fun `the machines stand clear of the bar, its foot rail and stools, and the card table's chairs`() {
        val kitCorners = kitFootprint.corners
        val xyCorners = xyFootprint.corners
        // The kit stays behind the bar's end.
        assertTrue(kitCorners.all { it.x > room.BAR_FRONT_X || it.z < room.BAR_Z0 - 0.2f })
        val railX = room.BAR_FRONT_X + 0.42f
        val stools = room.PROPS.filter { it.asset == "bar_chair_round_01" && it.position.x < room.BAR_FRONT_X + 1f }
        assertTrue(stools.isNotEmpty())
        for (c in kitFootprint.outline) {
            assertTrue("kit at $c on the bar's foot rail", c.x > railX + 0.08f || c.z < room.BAR_Z0 - 0.1f)
            for (s in stools) assertTrue("kit at $c in a bar stool", hypot((c.x - s.position.x).toDouble(), (c.z - s.position.z).toDouble()) > 0.38)
        }
        // The card table's chairs (seat radius ~0.25 m) keep their room.
        val table = room.CARD_TABLE
        val chairs = room.PROPS.filter { it.asset == "bar_chair_round_01" && hypot((it.position.x - table.x).toDouble(), (it.position.z - table.z).toDouble()) < 1.0 }
        assertEquals(3, chairs.size)
        for (c in xyFootprint.outline) for (chair in chairs) {
            assertTrue("xylophone at $c in a chair", hypot((c.x - chair.position.x).toDouble(), (c.z - chair.position.z).toDouble()) > 0.45)
        }
        // No gallery post base (with 14 cm to spare) inside a machine's footprint.
        for ((p, x0, x1, z0, z1) in listOf(
            Rect(kit.PLACEMENT, kit.DECK_X0 - 0.02f, kit.DECK_X1 + 0.02f, kit.DECK_Z0 - 0.02f, BandClockwork.DRUMS.front),
            Rect(xy.PLACEMENT, -xy.HALF_WIDTH - 0.04f, xy.LAMP_SHELF.x + 0.08f, xy.BACK_RAIL.z - 0.06f, BandClockwork.XYLOPHONE.front),
        )) {
            val ax = p.rotation.apply(V3(1f, 0f, 0f))
            val az = p.rotation.apply(V3(0f, 0f, 1f))
            for (post in room.GALLERY_POSTS) {
                val d = V3(post, 0f, room.GALLERY_FRONT_Z - 0.04f) - p.position
                val qx = d.x * ax.x + d.z * ax.z
                val qz = d.x * az.x + d.z * az.z
                val inside = qx > x0 - 0.225f && qx < x1 + 0.225f && qz > z0 - 0.225f && qz < z1 + 0.225f
                assertTrue("post at $post runs into a machine", !inside)
            }
        }
    }

    private data class Rect(
        val placement: MachinePlacement,
        val x0: Float,
        val x1: Float,
        val z0: Float,
        val z1: Float,
    )

    private fun bearing(v: V3) = Math.toDegrees(atan2(v.x.toDouble(), -v.z.toDouble()))

    @Test
    fun `both machines face the guest and no post hides the drums, the bars or the drive standards`() {
        for (p in listOf(kit.PLACEMENT, xy.PLACEMENT)) {
            val front = p.rotation.apply(V3(0f, 0f, 1f))
            val toGuest = (V3.ZERO - p.position).normalized()
            assertTrue("machine at ${p.position} turned away", front.x * toGuest.x + front.z * toGuest.z > 0.8f)
        }
        for (post in room.GALLERY_POSTS) {
            val b = bearing(V3(post, 0f, room.GALLERY_FRONT_Z - 0.04f))
            assertTrue("post at $post hides the xylophone", abs(bearing(xy.PLACEMENT.position) - b) > 4.5)
        }
        // The bass drum, the snare, the xylophone's bars and each drive standard, over their whole
        // width, stand clear of every post nearer the guest than they are: by 4 degrees from
        // where the guest stands, and still clear when the guest leans half a step either way.
        val tilt = Rot3.aboutX(kit.SNARE_TILT)
        val around = (0 until 32).map { 2.0 * Math.PI * it / 32 }
        val bass =
            listOf(-1f, 1f).flatMap { side ->
                around.map { a -> kit.BASS_DRUM + V3((kit.BASS_RADIUS + 0.025f) * kotlin.math.cos(a).toFloat(), (kit.BASS_RADIUS + 0.025f) * kotlin.math.sin(a).toFloat(), side * (kit.BASS_DEPTH / 2f + 0.03f)) }
            }.map(kit.PLACEMENT::place)
        val snare =
            listOf(-1f, 1f).flatMap { side ->
                around.map { a -> kit.SNARE + tilt.apply(V3((kit.SNARE_RADIUS + 0.015f) * kotlin.math.cos(a).toFloat(), side * (kit.SNARE_DEPTH / 2f + 0.01f), (kit.SNARE_RADIUS + 0.015f) * kotlin.math.sin(a).toFloat())) }
            }.map(kit.PLACEMENT::place)
        val bars =
            (xy.FIRST_MIDI..xy.LAST_MIDI).flatMap { midi ->
                listOf(-0.5f, 0.5f).map { e -> xy.PLACEMENT.place(V3(xy.barX(midi), xy.barTop(midi), xy.barZ(midi) + e * xy.barLength(midi))) }
            }
        val standards =
            MachineDrives.ALL.map { d ->
                d.name to standard(d).flatMap { it.corners }.flatMap { c -> listOf(c, c + V3(0f, 1.4f, 0f)) }
            }
        val postHalf = hypot(0.065, 0.065)
        fun clearance(
            parts: List<V3>,
            eye: V3,
        ): Double {
            val seen = parts.map { it - eye }
            val lo = seen.minOf(::bearing)
            val hi = seen.maxOf(::bearing)
            val far = seen.maxOf { hypot(it.x.toDouble(), it.z.toDouble()) }
            return room.GALLERY_POSTS.mapNotNull { post ->
                val c = V3(post, 0f, room.GALLERY_FRONT_Z - 0.04f) - eye
                val d = hypot(c.x.toDouble(), c.z.toDouble())
                if (d > far) return@mapNotNull null
                val half = Math.toDegrees(kotlin.math.atan(postHalf / d))
                maxOf(lo - (bearing(c) + half), (bearing(c) - half) - hi)
            }.minOrNull() ?: Double.MAX_VALUE
        }
        for ((name, parts) in listOf("bass drum" to bass, "snare" to snare, "xylophone's bars" to bars) + standards) {
            val fromGuest = clearance(parts, V3.ZERO)
            assertTrue("a post cuts the $name ($fromGuest degrees)", fromGuest > 4.0)
            for (lean in listOf(V3(-0.15f, 0f, 0f), V3(0.15f, 0f, 0f), V3(0f, 0f, -0.2f))) {
                val leaning = clearance(parts, lean)
                assertTrue("a post cuts the $name seen from $lean ($leaning degrees)", leaning > 1.5)
            }
        }
    }

    @Test
    fun `every striker rests off its instrument and lands on it`() {
        for (s in kit.STRIKERS + listOf(xy.NATURAL_MALLET, xy.ACCIDENTAL_MALLET)) {
            val struck = s.head(1f)
            assertEquals(0f, (struck - s.contactHead).length(), 1e-4f)
            assertTrue("${s.name} rests on its instrument", (s.head(0f) - s.contactHead).length() > 0.02f)
            // The push rod's crank drops as the arm strikes, as the bellows below pulls it.
            assertTrue(s.crankAt(1f).y < s.crankAt(0f).y)
        }
        // The bass beater's felt ball stops on the head and rests in front of it.
        val bassHead = kit.BASS_DRUM.z + kit.BASS_DEPTH / 2f
        assertEquals(bassHead + 0.003f + 0.04f, (kit.BASS.pivot + kit.BASS.head(1f)).z, 1e-4f)
        assertTrue((kit.BASS.pivot + kit.BASS.head(0f)).z > bassHead + 0.06f)
        // Mallets fall onto their bars from above.
        for (midi in xy.FIRST_MIDI..xy.LAST_MIDI) {
            val s = xy.striker(midi)
            val p = xy.malletPivot(midi)
            assertEquals(xy.barTop(midi) + xy.MALLET_RADIUS, p.y + s.head(1f).y, 1e-4f)
            assertTrue(p.y + s.head(0f).y > xy.barTop(midi) + xy.MALLET_RADIUS + 0.02f)
            assertTrue(abs(p.z + s.head(1f).z - xy.barZ(midi)) < 0.01f)
        }
    }

    /** A box (min, max) in the drum machine's frame. */
    private class Box(val name: String, val min: V3, val max: V3) {
        fun hits(o: Box) = min.x < o.max.x && max.x > o.min.x && min.y < o.max.y && max.y > o.min.y && min.z < o.max.z && max.z > o.min.z
    }

    private fun motorBox(s: Striker): Box {
        val b = s.bellows
        val top = b.hinge.y + s.board + b.depth * kotlin.math.tan(Math.toRadians(b.maxDegrees.toDouble())).toFloat()
        val bottom = if (kit.raised(s)) s.motorBase - kit.VALVE_BOX - 0.01f else s.motorBase - 0.01f
        return Box(s.name, V3(b.hinge.x - b.width / 2f - 0.007f, bottom, b.hinge.z - 0.007f), V3(b.hinge.x + b.width / 2f + 0.007f, top, b.hinge.z + b.depth + 0.012f))
    }

    @Test
    fun `each striker's motor hangs right under its crank and pulls it through a short rod`() {
        for (s in kit.STRIKERS) {
            val b = s.bellows
            assertTrue("${s.name} motor below the deck", s.motorBase >= kit.DECK_TOP - 1e-4f)
            assertTrue("${s.name} motor far from its axle", s.pivot.y - s.motorBase <= kit.MOTOR_DROP + 1e-4f)
            assertTrue("${s.name} motor off the deck's footprint", b.hinge.z > kit.DECK_Z0 && b.hinge.z + b.depth < kit.DECK_Z1)
            assertTrue(b.hinge.x - b.width / 2f > kit.DECK_X0 && b.hinge.x + b.width / 2f < kit.DECK_X1)
            for (f in listOf(0f, 0.5f, 1f)) {
                val tip = s.lidTip(s.bellowsDegrees(f))
                val crank = s.crankAt(f)
                assertEquals("${s.name} rod not over its bellows", tip.z, crank.z, 0.006f)
                assertTrue("${s.name} rod too short", crank.y - tip.y > 0.03f)
                assertTrue("${s.name} rod too long to read as one linkage", crank.y - tip.y < 0.13f)
            }
            // The rod keeps its length within a few millimetres through the blow.
            assertEquals(s.rodLength, (s.crankAt(1f) - s.lidTip(s.bellowsDegrees(1f))).length(), 0.004f)
            // The collapse is big enough to see.
            assertTrue("${s.name} bellows barely moves", b.depth * (kotlin.math.sin(Math.toRadians(b.maxDegrees.toDouble())) - kotlin.math.sin(Math.toRadians(b.minDegrees.toDouble()))) > 0.007)
        }
    }

    @Test
    fun `motors and posts never run into an instrument or each other`() {
        val tilt = Rot3.aboutX(kit.SNARE_TILT)
        val instruments =
            listOf(
                Box("bass drum", kit.BASS_DRUM - V3(kit.BASS_RADIUS + 0.03f, kit.BASS_RADIUS + 0.02f, kit.BASS_DEPTH / 2f + 0.03f), kit.BASS_DRUM + V3(kit.BASS_RADIUS + 0.03f, kit.BASS_RADIUS + 0.02f, kit.BASS_DEPTH / 2f + 0.03f)),
                Box("snare", kit.SNARE - V3(kit.SNARE_RADIUS + 0.02f, 0.11f, kit.SNARE_RADIUS + 0.02f), kit.SNARE + V3(kit.SNARE_RADIUS + 0.02f, tilt.apply(V3(0f, kit.SNARE_DEPTH / 2f, -kit.SNARE_RADIUS)).y + 0.02f, kit.SNARE_RADIUS + 0.02f)),
                Box("cymbal", kit.CYMBAL - V3(kit.CYMBAL_RADIUS, 0.06f, kit.CYMBAL_RADIUS), kit.CYMBAL + V3(kit.CYMBAL_RADIUS, 0.06f, kit.CYMBAL_RADIUS)),
                Box("woodblock", kit.WOODBLOCK - kit.WOODBLOCK_SIZE * 0.5f, kit.WOODBLOCK + kit.WOODBLOCK_SIZE * 0.5f),
                Box("triangle", V3(kit.TRIANGLE_HOOK.x - 0.1f, kit.TRIANGLE_BOTTOM_Y - 0.01f, kit.TRIANGLE_HOOK.z - 0.01f), V3(kit.TRIANGLE_HOOK.x + 0.1f, kit.TRIANGLE_HOOK.y, kit.TRIANGLE_HOOK.z + 0.01f)),
            )
        val motors = kit.STRIKERS.map(::motorBox)
        val posts = kit.STRIKERS.map { s -> Box("${s.name} post", V3(kit.postX(s) - 0.009f, kit.DECK_TOP, s.pivot.z - 0.012f), V3(kit.postX(s) + 0.009f, s.pivot.y, s.pivot.z + 0.012f)) }
        for (m in motors) for (i in instruments) assertTrue("${m.name} motor runs into the ${i.name}", !m.hits(i))
        for (p in posts) for (i in instruments) assertTrue("${p.name} runs into the ${i.name}", !p.hits(i))
        for (a in motors.indices) {
            for (b in motors.indices) if (a != b) assertTrue("${motors[a].name} and ${motors[b].name} collide", !motors[a].hits(motors[b]))
            for (b in posts.indices) if (a != b) assertTrue("${posts[b].name} runs through ${motors[a].name}", !motors[a].hits(posts[b]))
        }
    }

    @Test
    fun malletLayersMeetAtTheHeadThroughoutTheStrike() {
        for (s in listOf(xy.NATURAL_MALLET, xy.ACCIDENTAL_MALLET)) {
            assertEquals(SaloonMaterial.EBONY_TRIM, s.ball)
            assertEquals(SaloonMaterial.MAPLE, s.arm)
            fun vertices(mesh: MeshBuilder) = mesh.displayMesh().positionsArray().asList().chunked(3)
                .map { (x, y, z) -> V3(x, y, z) }
            val head = vertices(xy.malletHead(s))
            val arm = vertices(xy.malletArm(s))
            assertTrue(head.isNotEmpty())
            for (f in listOf(0f, 0.5f, 1f)) {
                val turn = Rot3.aboutX(f * s.strikeDegrees)
                val centre = s.head(f)
                assertTrue(arm.any { (turn.apply(it) - centre).length() < s.ballRadius })
                assertTrue(arm.any { (turn.apply(it) - centre).length() > 0.2f })
                for (v in head) assertEquals(s.ballRadius, (turn.apply(v) - centre).length(), 1e-5f)
            }
        }
    }

    @Test
    fun `every xylophone mallet has its own pneumatic and push rod under its crank`() {
        for (accidental in listOf(false, true)) {
            val s = if (accidental) xy.ACCIDENTAL_MALLET else xy.NATURAL_MALLET
            val b = s.bellows
            // The rod stays the same length through the blow and stands over the board's tip.
            for (f in listOf(0f, 0.5f, 1f)) {
                val tip = s.lidTip(s.bellowsDegrees(f))
                val crank = s.crankAt(f)
                assertEquals(s.rodLength, (crank - tip).length(), 0.0015f)
                assertEquals(tip.z, crank.z, 0.004f)
                assertTrue(crank.y - tip.y > 0.02f)
            }
            // Pneumatics sit behind the bars and under the mallet shafts.
            val row = (xy.FIRST_MIDI..xy.LAST_MIDI).filter { xy.isAccidental(it) == accidental }
            for (midi in row) {
                val barNear = if (accidental) xy.barZ(midi) - xy.barLength(midi) / 2f else xy.barZ(midi) + xy.barLength(midi) / 2f
                val gap = if (accidental) barNear - (b.hinge.z + b.depth) else b.hinge.z - barNear
                assertTrue("pneumatic of $midi over its bar", gap > 0.01f)
            }
            row.zipWithNext { m, n -> assertTrue("pneumatics of $m and $n touch", xy.barX(n) - xy.barX(m) > b.width + 0.004f) }
            // The shaft passes above the board even when the pneumatic is wide open.
            val open = s.lidTip(s.bellowsDegrees(0f))
            val shaftY = s.pivot.y + s.headRest.y * ((open.z - s.pivot.z) / s.headRest.z)
            assertTrue("mallet shaft hits its pneumatic", shaftY - open.y > 0.015f)
            val chest = xy.windChest(accidental)
            assertTrue(chest[2] > xy.FRAME_TOP)
        }
    }

    @Test
    fun `the xylophone is laid out like a keyboard`() {
        assertEquals(44, xy.BARS)
        val naturals = (xy.FIRST_MIDI..xy.LAST_MIDI).filter { !xy.isAccidental(it) }
        val accidentals = (xy.FIRST_MIDI..xy.LAST_MIDI).filter { xy.isAccidental(it) }
        assertEquals(26, naturals.size)
        for (row in listOf(naturals, accidentals)) {
            row.zipWithNext { a, b -> assertTrue("bars $a and $b touch", xy.barX(b) - xy.barX(a) > (xy.barWidth(a) + xy.barWidth(b)) / 2f + 0.003f) }
        }
        // The rows do not overlap in depth, and bars shorten up the scale.
        val naturalBack = naturals.maxOf { xy.NATURAL_Z - xy.barLength(it) / 2f }
        val accidentalFront = accidentals.maxOf { xy.ACCIDENTAL_Z + xy.barLength(it) / 2f }
        assertTrue(accidentalFront < naturalBack)
        assertTrue(xy.barLength(xy.LAST_MIDI) < xy.barLength(xy.FIRST_MIDI))
        // Resonators hang clear of the floor.
        assertTrue((xy.FIRST_MIDI..xy.LAST_MIDI).all { xy.barTop(it) - xy.BAR_THICKNESS - 0.03f - xy.resonatorLength(it) > 0.3f })
    }


    @Test
    fun `a running lantern stands on each standard, in front of its wheels and clear of every part`() {
        val bases = BandAutomataDesign.LANTERN_BASES
        assertEquals(2, bases.size)
        assertEquals(bases.map { it + V3(0f, BandAutomataDesign.LANTERN_FLAME_HEIGHT, 0f) }, BandAutomataDesign.LANTERN_FLAMES)
        MachineDrives.ALL.forEachIndexed { i, d ->
            val b = bases[i]
            val flame = BandAutomataDesign.LANTERN_FLAMES[i]
            assertEquals(d.lanternBase, b)
            // On the piano's side of the wheels and in front of them, below the drum: the faces of
            // the wheels the guest sees (turned toward the piano) are the lit ones.
            for (s in d.train.shafts) for (w in s.wheels) {
                assertTrue("lantern $i lights the far faces of ${s.name}", abs(flame.x) < abs(d.train.layerX(w.layer)))
                assertTrue(flame.z > s.z)
                val dist = (flame - V3(d.train.layerX(w.layer), s.y, s.z)).length()
                assertTrue("lantern $i too far from ${s.name}", dist < SaloonLightPlan.MACHINE_LANTERN_REACH * 0.5f)
            }
            assertTrue(flame.y < d.crank.y)
            assertTrue((flame - d.spindleBase - V3(0f, BandCouplingDesign.HINGE_Y, 0f)).length() < SaloonLightPlan.MACHINE_LANTERN_REACH * 0.8f)
            // Clear of the piano's key cheek and legs, the standard's front legs and every wheel.
            val pz = room.PIANO_POSITION.z
            val lo = V3(b.x - 0.058f, b.y - 0.015f, b.z - 0.058f)
            val hi = V3(b.x + 0.058f, b.y + BandAutomataDesign.LANTERN_TOP, b.z + 0.058f)
            assertTrue("lantern $i on the key cheek", minOf(abs(lo.x), abs(hi.x)) > PlayerPianoDesign.CASE_WIDTH / 2f || lo.z > pz + 0.196f)
            for (s in d.train.shafts) {
                val ny = s.y.coerceIn(lo.y, hi.y)
                val nz = s.z.coerceIn(lo.z, hi.z)
                val reach = s.wheels.maxOf { it.radius } + 0.01f
                assertTrue("lantern $i in ${s.name}'s wheels", hypot(s.y - ny, s.z - nz) > reach)
            }
            assertTrue(hypot(d.crank.y - d.crank.y.coerceIn(lo.y, hi.y), d.crank.z - d.crank.z.coerceIn(lo.z, hi.z)) > MachineDrives.FLYWHEEL_RADIUS + 0.01f || abs(lo.x) > MachineDrives.FLYWHEEL_X + 0.012f || abs(hi.x) < MachineDrives.FLYWHEEL_X - 0.012f)
            assertTrue("lantern $i on the standard's front leg", lo.z > d.drum.z + 0.05f + 0.008f)
            // Clear of the wind trunk, the stools and the posts.
            assertTrue(lo.z > BandCouplingDesign.TRUNK_Z + BandCouplingDesign.TRUNK_RADIUS)
            for (post in room.GALLERY_POSTS) assertTrue(hypot((b.x - post).toDouble(), (b.z - room.GALLERY_FRONT_Z).toDouble()) > 0.3)
        }
    }

    @Test
    fun `the snare stands clear of the bass drum and the cymbal stand`() {
        // The bass drum is a cylinder along Z, the snare one about a near-vertical axis: where
        // their depths overlap, the snare's rim must stay outside the bass drum's hoops and rods.
        val bassRight = kit.BASS_DRUM.x + kit.BASS_RADIUS + 0.025f
        val snareLeft = kit.SNARE.x - kit.SNARE_RADIUS - 0.015f
        assertTrue("snare runs into the bass drum", snareLeft - bassRight > 0.015f)
        val post = hypot((kit.CYMBAL.x - kit.SNARE.x).toDouble(), (kit.CYMBAL.z - kit.SNARE.z).toDouble())
        assertTrue("snare runs into the cymbal stand", post > kit.SNARE_RADIUS + 0.015f + 0.012f)
    }
}
