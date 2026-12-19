package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonBake
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaloonDecorTest {
    private val r = SaloonRoomDesign
    private val d = SaloonDecorDesign

    private fun MeshBuilder.points(): Sequence<V3> {
        val xyz = positionsArray()
        return (0 until vertexCount).asSequence().map { i -> V3(xyz[i * 3], xyz[i * 3 + 1], xyz[i * 3 + 2]) }
    }

    @Test
    fun `the music bay clears the lamps and artwork and rests on the chair rail`() {
        val bay = MeshSet().also { SaloonJoinery.musicBay(it) }
        val points = bay.entries().values.flatMap { it.points().toList() }
        assertEquals(r.WAINSCOT_TOP + 0.035f, points.minOf { it.y }, 0.0001f)
        assertEquals(r.BACK + 0.02f, points.minOf { it.z }, 0.0001f)
        assertTrue(points.maxOf { it.y } < r.GALLERY_Y - r.GALLERY_THICKNESS - 0.048f)
        val pictures = d.PICTURES.filter { it.wall == WallFacing.BACK }.map(::extent)
        for (p in points) {
            assertTrue(pictures.none { p.x in it[0]..it[1] && p.y in it[2]..it[3] })
            // The backing of a reflector is wider than its font.
            for (s in r.SCONCES) {
                assertTrue("joinery hits a wall lamp at $p", abs(p.x - s.x) > 0.098f || p.y !in s.y - 0.06f..s.y + 0.35f)
            }
            if (abs(p.x) < PlayerPianoDesign.CASE_WIDTH / 2f) assertTrue(p.y > PlayerPianoDesign.CASE_HEIGHT + 0.65f)
        }
    }

    @Test
    fun `the moving clock hands fit behind the glazing and the pendulum stays behind the dial`() {
        val a = SaloonAutomataDesign
        val clock = MeshSet().also { a.buildStatic(it) }
        val pane = clock.of(SaloonMaterial.GLASS).points().toList()
        val glass = pane.minOf { it.z }
        val span = pane.minOf { it.x }..pane.maxOf { it.x }
        val height = pane.minOf { it.y }..pane.maxOf { it.y }
        val dial = clock.of(SaloonMaterial.IVORY).points().toList()
        assertTrue("glass leaves part of the dial exposed", dial.all { it.x in span && it.y in height })
        val face = dial.maxOf { it.z }
        val back = dial.minOf { it.z }
        assertEquals(face, a.DIAL_CENTER.z, 0.0001f)
        // Rotation about Z preserves both depth and the maximum radius across a full revolution.
        for ((length, width, offset) in listOf(Triple(0.82f, 0.006f, 0.006f), Triple(0.55f, 0.009f, 0.003f))) {
            for (p in a.clockHand(length * a.DIAL_RADIUS, width).points()) {
                val z = a.DIAL_CENTER.z + offset + p.z
                assertTrue("hand outside clock at $p", z > face && z < glass)
                assertTrue(p.x * p.x + p.y * p.y < a.DIAL_RADIUS * a.DIAL_RADIUS)
            }
        }
        // The bob is deeper than the rod, but only the pivot end can enter the bezel's height.
        val low = a.DIAL_CENTER.y - a.DIAL_RADIUS - 0.02f
        for (degrees in listOf(-a.PENDULUM_SWING_DEGREES, 0f, a.PENDULUM_SWING_DEGREES)) {
            val turn = Rot3.aboutZ(degrees)
            val bob = a.pendulum().points().map { turn.apply(it) }
            assertTrue(bob.all { abs(it.x) < a.CLOCK_WIDTH / 2f - 0.04f })
            val rod = a.pendulum().points().map { a.PENDULUM_PIVOT + turn.apply(it) }.filter { it.y >= low }
            assertTrue(rod.maxOf { it.z } < back)
        }
    }

    @Test
    fun `the orrery fits the lid and the carriers can pass one another at any angle`() {
        val frame = MeshSet().also { OrreryDesign.buildStatic(it) }
        val fixed = frame.entries().values.flatMap { it.points().toList() }
        assertEquals(r.PIANO_POSITION.y + PlayerPianoDesign.CASE_HEIGHT, fixed.minOf { it.y }, 0.00001f)
        assertTrue(fixed.maxOf { it.y } < r.ORRERY.y + 0.20f)
        val center = r.ORRERY - r.PIANO_POSITION
        val clearance = minOf(PlayerPianoDesign.CASE_WIDTH / 2f - abs(center.x),
            center.z - PlayerPianoDesign.CASE_BACK_Z, PlayerPianoDesign.FRAME_FRONT_Z - center.z)
        fun radial(p: V3) = sqrt(p.x * p.x + p.z * p.z)
        assertTrue(fixed.all { radial(it - r.ORRERY) < clearance })

        // Rotation around Y preserves both radius and height. The outer post clears the inner
        // planet radially, and the portions passing under the inner carrier clear it vertically.
        val (outer, inner) = OrreryDesign.ORBITS
        fun sweep(orbit: OrreryDesign.Orbit): List<V3> {
            val offset = orbit.pivot - r.ORRERY
            val parts = listOf(orbit.arm(), orbit.globe())
            val points = parts.flatMap { mesh -> mesh.points().map { it + offset }.toList() }
            assertTrue(points.all { radial(it) < clearance && it.y > 0.044f && it.y < 0.19f })
            assertTrue(points.all { it.y < 0.113f || radial(it) > 0.041f })
            return points
        }
        val short = sweep(inner)
        val long = sweep(outer)
        val low = short.minOf { it.y }
        val reach = short.maxOf(::radial)
        assertTrue(long.all { it.y < low - 0.004f || radial(it) > reach + 0.005f })
    }

    @Test
    fun `orrery preview follows both independent clocks and can export each orbit separately`() {
        val preview = SaloonPreviewExport()
        val orbits = OrreryDesign.ORBITS
        assertEquals(2, orbits.map { it.periodSeconds }.distinct().size)
        val steel = SaloonMaterial.BLUED_STEEL.name
        assertTrue(steel !in preview.roomAction(includeOrrery = false))
        for (orbit in orbits) {
            val start = orbit.degreesAt(0.0)
            val time = orbit.periodSeconds * 0.25
            assertEquals(start + 90f, orbit.degreesAt(time), 0.0001f)
            assertEquals(start, orbit.degreesAt(orbit.periodSeconds), 0.0001f)
            val split = preview.orreryAction(orbit, time)
            val together = preview.roomAction(time).getValue(steel)
            assertEquals(orbits.size, together.size)
            val expected = orbit.pivot + Rot3.aboutY(start + 90f).apply(orbit.planet)
            for ((_, place) in split.values.flatten()) {
                assertTrue((place(orbit.planet) - expected).length() < 0.00001f)
            }
            assertTrue(together.any { (_, place) -> (place(orbit.planet) - expected).length() < 0.00001f })
        }
    }

    @Test
    fun liquidStaysInsideTheTaperedGlassAboveItsHeavyBase() {
        val glass = SaloonAutomataDesign.tumbler().points()
        assertEquals(0f, glass.minOf { it.y }, 1e-5f)
        val lip = glass.maxOf { it.y }
        for (p in SaloonAutomataDesign.whiskey().points()) {
            assertTrue(p.y > 0.010f && p.y < lip)
            val inside = 0.030f + (p.y - 0.010f) / 0.074f * 0.004f
            assertTrue(sqrt(p.x * p.x + p.z * p.z) < inside)
        }
    }

    @Test
    fun `the felt is exposed and the deal leaves the drinks and lamp clear`() {
        val room = MeshSet().also { r.build(it) }
        val top = r.CARD_TABLE_SURFACE
        assertEquals(top.y, room.of(SaloonMaterial.FELT_GREEN).points().maxOf { it.y }, 0.0001f)
        val supports = room.of(SaloonMaterial.BRASS).points()
            .filter { abs(it.x - top.x) < 0.45f && abs(it.z - top.z) < 0.45f }
        assertEquals(0f, supports.minOf { it.y }, 0.0001f)
        val wood = room.of(SaloonMaterial.WALNUT).points().filter {
            abs(it.x - top.x) < 0.56f && abs(it.z - top.z) < 0.56f && it.y <= top.y + 0.01f
        }
        assertTrue("wood covers the felt", wood.maxOf { it.y } < top.y - 0.004f)
        val deal = MeshSet().also { d.deal(it) }.entries().values.flatMap { it.points().toList() }
        val lamp = SaloonLightPlan.cardTableLamp.position
        assertEquals(top.y, deal.minOf { it.y }, 0.0001f)
        for (p in deal) {
            assertTrue((p - top).length() < r.CARD_TABLE_RADIUS - 0.055f)
            assertTrue((p - lamp).length() > 0.09f)
            assertTrue(r.GLASSES.all { (it - p).length() > 0.045f })
            assertTrue(d.ASHTRAYS.all { (it - p).length() > 0.065f })
        }
    }

    @Test
    fun `baked room geometry costs fewer triangles than the original rounded mouldings`() {
        val room = SaloonBake.room()
        val sources = SaloonBake.sources(room)
        val triangles = sources.sumOf { it.builder.indexCount / 3 }
        println("Room before hidden-face culling $triangles baked triangles, ${room.entries().values.sumOf { it.indexCount / 3 }} including fittings")
        // The previous layout.bin contained 149,564 triangles across the same ten materials.
        assertTrue(triangles < 149_564)
        assertEquals(SaloonBake.BAKED, sources.map { it.material }.toSet())
        for ((material, mesh) in room.entries()) {
            assertTrue("$material contains invalid positions", mesh.positionsArray().all { it.isFinite() })
            assertTrue("$material contains invalid UVs", mesh.uvArray().all { it.isFinite() })
            assertTrue("$material contains an invalid triangle", mesh.indexArray().all { it in 0 until mesh.vertexCount })
        }
    }

    /** A picture's rectangle on its wall: (along the wall from, to, bottom, top) with its frame. */
    private fun extent(p: Picture): FloatArray {
        val m = if (p.framed) 0.075f else 0f
        val along = if (p.wall == WallFacing.BACK || p.wall == WallFacing.FRONT) p.center.x else p.center.z
        return floatArrayOf(along - p.width / 2f - m, along + p.width / 2f + m, p.center.y - p.height / 2f - m, p.center.y + p.height / 2f + m)
    }

    private fun overlaps(
        a: FloatArray,
        b: FloatArray,
    ) = a[0] < b[1] && b[0] < a[1] && a[2] < b[3] && b[2] < a[3]

    @Test
    fun `pictures hang on the walls clear of each other, the openings, sconces and the clock`() {
        val ps = d.PICTURES
        for (i in ps.indices) for (j in i + 1 until ps.size) {
            if (ps[i].wall == ps[j].wall) assertTrue("${ps[i].asset} overlaps ${ps[j].asset}", !overlaps(extent(ps[i]), extent(ps[j])))
        }
        for (p in ps) {
            val e = extent(p)
            assertTrue("${p.asset} under the wainscot cap", e[2] > r.WAINSCOT_TOP + 0.05f)
            assertTrue("${p.asset} into the ceiling", e[3] < r.CEILING - 0.3f)
            if (p.wall == WallFacing.FRONT) {
                for (o in r.FRONT_WINDOWS + r.DOOR) {
                    // Casings stand 0.1 m around each opening.
                    assertTrue("${p.asset} over an opening", !overlaps(e, floatArrayOf(o.a0 - 0.1f, o.a1 + 0.1f, o.y0, o.y1 + 0.12f)))
                }
            }
            if (p.wall == WallFacing.BACK) {
                // Under the gallery the soffit is at 2.68 m; upstairs pictures sit above the gallery floor.
                val under = p.center.y < r.GALLERY_Y
                if (under) assertTrue("${p.asset} into the gallery", e[3] < r.GALLERY_Y - r.GALLERY_THICKNESS - 0.05f)
                else assertTrue(e[2] > r.GALLERY_Y + 0.5f)
                for (s in r.SCONCES) {
                    assertTrue("${p.asset} on a sconce", !overlaps(e, floatArrayOf(s.x - 0.08f, s.x + 0.08f, s.y - 0.05f, s.y + 0.45f)))
                }
                val clock = SaloonAutomataDesign
                val c = r.CLOCK
                assertTrue("${p.asset} on the clock", !overlaps(e, floatArrayOf(c.x - clock.CLOCK_WIDTH / 2f, c.x + clock.CLOCK_WIDTH / 2f, c.y - clock.CLOCK_HEIGHT / 2f - 0.2f, c.y + clock.CLOCK_HEIGHT / 2f + 0.1f)))
            }
        }
    }

    @Test
    fun `the front windows and door are real openings in the wall`() {
        val room = MeshSet().also { r.build(it) }
        for (m in listOf(SaloonMaterial.WALLPAPER, SaloonMaterial.WAINSCOT)) {
            val b = room.of(m)
            val p = b.positionsArray()
            val idx = b.indexArray()
            for (t in 0 until idx.size / 3) {
                // Every triangle's centroid on the front wall lies outside the openings.
                val c = (0..2).map { k -> V3(p[idx[t * 3 + k] * 3], p[idx[t * 3 + k] * 3 + 1], p[idx[t * 3 + k] * 3 + 2]) }.reduce { a, v -> a + v } * (1f / 3f)
                if (abs(c.z - r.FRONT) > 0.04f) continue
                for (o in r.FRONT_WINDOWS + r.DOOR) {
                    val inside = c.x > o.a0 + 0.01f && c.x < o.a1 - 0.01f && c.y > o.y0 + 0.01f && c.y < o.y1 - 0.01f
                    assertTrue("$m covers an opening at $c", !inside)
                }
            }
        }
    }

    @Test
    fun `moonlight slants in from the front windows as soft shafts clear of the wall and its pictures`() {
        // The moon is high in the front right: light travels down, left and toward the back wall.
        val m = SaloonLightPlan.MOON
        assertTrue(m.y < -0.4f && m.x < 0f && m.z < 0f)
        val beams = SaloonAtmosphereDesign.MOON_BEAMS
        val byShaft = beams.groupBy { it.name.substringBeforeLast('_') }
        assertEquals(setOf("moon_beam_left", "moon_beam_right", "moon_beam_door"), byShaft.keys)
        for ((name, sprites) in byShaft) {
            assertTrue("$name has too few sprites", sprites.size >= 2)
            // Every sprite lies on its window's moonbeam, further in and lower as it goes.
            val first = sprites.first().center
            for (s in sprites.drop(1)) {
                val d = s.center - first
                val along = d.x * m.x + d.y * m.y + d.z * m.z
                val off = (d - m * along).length()
                assertTrue("$name leaves the beam at ${s.center}", along > 0f && off < 1e-3f)
            }
            // The shaft starts well inside the room: no sprite lies on the front wall or its pictures.
            for (s in sprites) assertTrue("$name on the front wall at ${s.center}", r.FRONT - s.center.z >= s.width / 2f + 0.05f)
            // It fades toward the floor and never flashes on at full strength at the window.
            // (A shaft the bar cuts down to two sprites has no middle to be brighter than its ends.)
            println("$name: ${sprites.size} sprites")
            if (sprites.size >= 3) {
                assertTrue("$name flashes on at the window", sprites.first().strength < sprites.maxOf { it.strength })
                assertTrue("$name does not fade toward the floor", sprites.last().strength < sprites.maxOf { it.strength })
            }
            for (s in sprites) assertTrue("${s.name}: strength ${s.strength} width ${s.width}", s.strength in 0f..1f && s.width in 0.24f..0.92f)
        }
        assertTrue("too many shaft sprites for a mobile GPU", beams.size <= 40)
    }

    @Test
    fun `every bottle stands wholly on a back-bar shelf, clear of its neighbours and the shelf above`() {
        val shelves = r.BACK_BAR_SHELVES
        val bottles = d.BOTTLES
        assertTrue("the back bar looks bare: ${bottles.size} bottles", bottles.size >= 30)
        for ((i, shelf) in shelves.withIndex()) assertTrue("shelf $i is empty", bottles.any { it.shelf == i })
        for (b in bottles) {
            val s = shelves[b.shelf]
            val reach = b.shape.reach + 0.001f
            assertEquals("${b.shape} floats above or sinks into its shelf", s.top, b.base.y, 0.002f)
            assertTrue("${b.shape} off the back or front of shelf ${b.shelf}", b.base.x - reach >= s.x0 && b.base.x + reach <= s.x1)
            assertTrue("${b.shape} off the end of shelf ${b.shelf} at z=${b.base.z}", b.base.z - reach >= s.z0 && b.base.z + reach <= s.z1)
            assertTrue("${b.shape} hits the shelf above", b.shape.height + 0.02f <= s.headroom)
        }
        for (i in bottles.indices) for (j in i + 1 until bottles.size) {
            val a = bottles[i]
            val b = bottles[j]
            if (a.shelf != b.shelf) continue
            val gap = V3(a.base.x - b.base.x, 0f, a.base.z - b.base.z).length()
            assertTrue("bottles overlap on shelf ${a.shelf}", gap >= a.shape.reach + b.shape.reach)
        }
        // And the built meshes agree: every vertex of glass, label and seal is over a shelf board,
        // above it and under the next one.
        for ((finish, mesh) in d.bottles()) {
            val p = mesh.positionsArray()
            for (v in 0 until mesh.vertexCount) {
                val x = p[v * 3]
                val y = p[v * 3 + 1]
                val z = p[v * 3 + 2]
                val on = shelves.any { s -> x >= s.x0 - 1e-4f && x <= s.x1 + 1e-4f && z >= s.z0 - 1e-4f && z <= s.z1 + 1e-4f && y >= s.top - 1e-3f && y <= s.top + s.headroom }
                assertTrue("$finish vertex off every shelf at ($x, $y, $z)", on)
            }
        }
        // Old glass is dark: lamplight glints on it, it never glows like the cream plastic it was.
        for (f in listOf(DecorFinish.AMBER_GLASS, DecorFinish.GREEN_GLASS, DecorFinish.BROWN_GLASS, DecorFinish.OLIVE_GLASS)) {
            assertTrue("$f too bright", maxOf(f.rgb.r, f.rgb.g, f.rgb.b) < 0.15f && f.roughness < 0.2f)
        }
        assertTrue(DecorFinish.LABEL.rgb.r < 0.35f)
    }

    @Test
    fun `every flame shows a lit teardrop with a halo in proportion, standing clear of its fitting`() {
        for (h in SaloonAtmosphereDesign.HALOS) {
            assertTrue("${h.name}: halo ${h.size} out of proportion to flame ${h.flameHeight}", h.size in 2f * h.flameHeight..5f * h.flameHeight)
            assertTrue("${h.name}: flame too small to see", h.flameHeight >= 0.025f)
            // The halo stands in front of the font or candle; the flame sprite in front of the wick.
            assertTrue(h.offset > h.clearance && h.flameOffset > h.flameClearance)
            assertTrue("${h.name}: halo detached from its flame", h.offset < 0.08f)
        }
        // The standard lamps' halos clear their fonts, which are wider than their chimneys.
        assertTrue(SaloonAtmosphereDesign.HALOS.first().offset > SaloonAutomataDesign.LAMP_FONT_RADIUS)
        // The flame texture falls to black at every edge, so no sprite edge can show.
        val w = SaloonAtmosphereDesign.FLAME_TEXTURE_W
        val h = SaloonAtmosphereDesign.FLAME_TEXTURE_H
        val px = SaloonAtmosphereDesign.flamePixels(w, h)
        fun lum(c: Int) = maxOf((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF)
        for (x in 0 until w) {
            assertTrue(lum(px[x]) <= 3 && lum(px[(h - 1) * w + x]) <= 3)
        }
        for (y in 0 until h) assertTrue(lum(px[y * w]) <= 3 && lum(px[y * w + w - 1]) <= 3)
        // A hot, near-white core (blue as high as red's warmth allows) low in the flame, over the wick.
        val hot = px.indices.filter { (px[it] and 0xFF) >= 200 }
        assertTrue("no white-hot core", hot.isNotEmpty())
        val coreRow = hot.map { it / w }.average()
        assertTrue("core at row $coreRow of $h, not over the wick", coreRow > h * 0.4 && coreRow < h * 0.85)
    }

    @Test
    fun `the night outside closes every view through the openings`() {
        val box = d.nightBox().positionsArray()
        val xs = box.filterIndexed { i, _ -> i % 3 == 0 }
        val ys = box.filterIndexed { i, _ -> i % 3 == 1 }
        val zs = box.filterIndexed { i, _ -> i % 3 == 2 }
        // The street and the sky backdrops, the street and the room all sit inside the box.
        assertTrue(xs.min() < -d.STREET_WIDTH / 2f && xs.max() > d.SKY_X)
        assertTrue(zs.max() > d.STREET_Z && zs.min() < r.BACK)
        assertTrue(ys.min() < d.STREET_Y && ys.max() > d.SKY_BASE + d.SKY_HEIGHT && ys.max() > d.STREET_BASE + d.STREET_HEIGHT)
        // From the hall's open floor, the view out of the door's top corners lands on the street
        // backdrop; from closer in, at a grazing angle, it ends on the night box, still closed.
        for (eye in listOf(V3(-1.5f, 1.7f, 1.0f), V3(1.5f, 1.7f, 1.0f), V3(0f, 1.2f, 0f), V3(0f, 1.7f, 2.5f))) {
            for (corner in listOf(V3(r.DOOR.a0, r.DOOR.y1, r.FRONT), V3(r.DOOR.a1, r.DOOR.y1, r.FRONT))) {
                val dir = corner - eye
                val t = (d.STREET_Z - eye.z) / dir.z
                val hit = eye + dir * t
                assertTrue("past the backdrop at $hit", abs(hit.x) < d.STREET_WIDTH / 2f && hit.y < d.STREET_BASE + d.STREET_HEIGHT)
            }
        }
    }

    @Test
    fun `the air has a halo for every flame and smoke over every cigar`() {
        val systems = SaloonAtmosphereDesign.SYSTEMS
        val flames = SaloonAutomataDesign.ROOM_FLAMES.size + PlayerPianoDesign.CANDLE_FLAMES.size + SaloonLightPlan.oilLamps.size + SaloonLightPlan.CANDELABRA_FLAMES.size + BandAutomataDesign.LANTERN_FLAMES.size
        assertEquals(flames, SaloonAtmosphereDesign.HALOS.size)
        assertEquals(d.ASHTRAYS.size, SaloonAtmosphereDesign.SMOKE.size)
        for (s in systems) {
            assertTrue("${s.name} outside the room", s.center.x - s.size.x / 2f >= r.LEFT && s.center.x + s.size.x / 2f <= r.RIGHT)
            assertTrue("${s.name} outside the room", s.center.z - s.size.z / 2f >= r.BACK && s.center.z + s.size.z / 2f <= r.FRONT)
            assertTrue("${s.name} outside the room", s.center.y - s.size.y / 2f >= 0f && s.center.y + s.size.y / 2f <= r.CEILING)
            assertTrue(s.intensity in 0.002f..0.05f && s.count in 1..80)
            // Sprites drift but their centres never leave the volume.
            for (sp in s.sprites) for (t in listOf(0f, 13f, 977f)) {
                val p = sp.at(t)
                assertTrue("${s.name} drifts out at $p", p.x >= s.min.x - 1e-3f && p.x <= s.max.x + 1e-3f && p.y >= s.min.y - 1e-3f && p.y <= s.max.y + 1e-3f && p.z >= s.min.z - 1e-3f && p.z <= s.max.z + 1e-3f)
            }
        }
        // Few enough sprites for a mobile GPU.
        assertTrue(systems.sumOf { it.count } + SaloonAtmosphereDesign.SMOKE.sumOf { it.puffs } < 120)
        // Cigar smoke rises, swells and fades, and is gone before it reaches anything above.
        for (sm in SaloonAtmosphereDesign.SMOKE) {
            assertEquals(0f, sm.strength(0, sm.life * 0.9999f), 1e-3f)
            assertTrue(sm.position(0, sm.life * 0.5f).y > sm.ember.y + 0.1f)
            assertTrue(sm.size(0, sm.life * 0.9f) > sm.size(0, sm.life * 0.1f))
        }
        // Dust beads stay inside the room and drift inside their own boxes.
        for (c in SaloonAtmosphereDesign.DUST) {
            assertTrue(c.min.x >= r.LEFT && c.max.x <= r.RIGHT && c.min.z >= r.BACK && c.max.z <= r.FRONT && c.min.y >= 0f && c.max.y <= r.CEILING)
            for (m in c.motes) for (t in listOf(0f, 37f, 512f)) {
                val p = m.at(t)
                assertTrue("${c.name} drifts out at $p", p.y >= c.min.y - 1e-3f && p.y <= c.max.y + 1e-3f)
            }
        }
        assertTrue(SaloonAtmosphereDesign.DUST.sumOf { it.count } <= 200)
    }

    /** An axis-aligned box in stage space. */
    private class Box(val name: String, val min: V3, val max: V3) {
        fun hits(lo: V3, hi: V3) = lo.x < max.x && hi.x > min.x && lo.y < max.y && hi.y > min.y && lo.z < max.z && hi.z > min.z
    }

    @Test
    fun `no haze sprite can reach a wall, the gallery, a fan, the chandelier or the piano`() {
        val g = r.GALLERY_FRONT_Z
        val soffit = r.GALLERY_Y - r.GALLERY_THICKNESS
        val obstacles =
            buildList {
                add(Box("gallery", V3(r.LEFT, soffit - 0.15f, r.BACK), V3(r.RIGHT, r.GALLERY_Y + 1.0f, g + 0.05f)))
                add(Box("stairs", V3(r.STAIR_X0 - 0.05f, 0f, g), V3(r.STAIR_X1, r.GALLERY_Y + 1.0f, r.STAIR_BOTTOM_Z + 0.1f)))
                for (x in r.FAN_X) add(Box("fan", V3(x - 0.66f, r.FAN_HUB_Y - 0.1f, r.SHAFT_Z - 0.66f), V3(x + 0.66f, r.SHAFT_Y + 0.1f, r.SHAFT_Z + 0.66f)))
                add(Box("line shaft", V3(r.SHAFT_X0, r.SHAFT_Y - 0.1f, r.SHAFT_Z - 0.1f), V3(r.SHAFT_X1, r.SHAFT_Y + 0.1f, r.SHAFT_Z + 0.1f)))
                val c = r.CHANDELIER
                add(Box("chandelier", V3(c.x - 0.5f, c.y - 0.3f, c.z - 0.5f), V3(c.x + 0.5f, r.CEILING, c.z + 0.5f)))
                val lamp = SaloonLightPlan.LANTERN_FLAME
                add(Box("hall lamp", V3(lamp.x - 0.22f, lamp.y - 0.12f, lamp.z - 0.22f), V3(lamp.x + 0.22f, soffit, lamp.z + 0.22f)))
                val pz = r.PIANO_POSITION.z
                add(Box("keyboard", V3(-0.9f, 0f, pz - 0.4f), V3(0.9f, 0.8f, pz + 0.2f)))
                add(Box("piano case", V3(-0.9f, 0.8f, pz - 0.4f), V3(0.9f, 2.4f, pz + 0.068f)))
                for (side in listOf(-1f, 1f)) add(Box("case candle", V3(side * 0.72f - 0.05f, 0.95f, pz), V3(side * 0.72f + 0.05f, 1.2f, pz + 0.16f)))
                add(Box("back bar", V3(r.LEFT, 0f, r.BAR_Z0), V3(-3.95f, 3.3f, r.BAR_Z1)))
                add(Box("bar", V3(r.BAR_FRONT_X - 0.7f, 0f, r.BAR_Z0 - 0.1f), V3(r.BAR_FRONT_X + 0.05f, 1.7f, r.BAR_Z1 + 0.1f)))
                val t = r.CARD_TABLE
                add(Box("card table", V3(t.x - 0.6f, 0f, t.z - 0.6f), V3(t.x + 0.6f, 1.15f, t.z + 0.6f)))
                for (x in r.GALLERY_POSTS) add(Box("post", V3(x - 0.1f, 0f, g - 0.13f), V3(x + 0.1f, soffit, g + 0.05f)))
                for (p in d.PICTURES) {
                    val m = if (p.framed) 0.08f else 0f
                    val lo = p.center - V3(p.width / 2f + m, p.height / 2f + m, p.width / 2f + m)
                    val hi = p.center + V3(p.width / 2f + m, p.height / 2f + m, p.width / 2f + m)
                    if (p.wall == WallFacing.FRONT) add(Box(p.asset, V3(lo.x, lo.y, r.FRONT - 0.12f), V3(hi.x, hi.y, r.FRONT)))
                }
                // The lamp inside the doors (its body; the chain above it is a thread).
                val door = SaloonLightPlan.DOOR_LAMP_FLAME
                add(Box("door lamp", V3(door.x - 0.07f, door.y - 0.13f, door.z - 0.07f), V3(door.x + 0.07f, door.y + 0.31f, door.z + 0.07f)))
                // The props standing about the hall.
                for (p in r.PROPS) {
                    val half =
                        when (p.asset) {
                            "wine_barrel_01" -> V3(0.38f, 0.88f, 0.38f)
                            "Rockingchair_01" -> V3(0.5f, 1.1f, 0.5f)
                            "WoodenTable_02" -> V3(0.16f, 0.42f, 0.16f)
                            "bar_chair_round_01" -> V3(0.26f, 0.76f, 0.26f)
                            else -> continue
                        }
                    add(Box(p.asset, V3(p.position.x - half.x, 0f, p.position.z - half.z), V3(p.position.x + half.x, p.position.y + half.y, p.position.z + half.z)))
                }
            }
        for (s in SaloonAtmosphereDesign.SYSTEMS) {
            val reach = V3(s.reach, s.reach, s.reach)
            val lo = s.min - reach
            val hi = s.max + reach
            assertTrue("${s.name} reaches a wall: $lo..$hi", lo.x >= r.LEFT && hi.x <= r.RIGHT && lo.z >= r.BACK && hi.z <= r.FRONT && lo.y >= 0f && hi.y <= r.CEILING)
            for (o in obstacles) assertTrue("${s.name} can reach the ${o.name}", !o.hits(lo, hi))
        }
        // The moonlight's sprites too: each keeps its half-width from every surface.
        for (b in SaloonAtmosphereDesign.MOON_BEAMS) {
            val half = V3(b.width / 2f, b.width / 2f, b.width / 2f)
            val lo = b.center - half
            val hi = b.center + half
            assertTrue("${b.name} reaches a wall or the floor: $lo..$hi", lo.x >= r.LEFT && hi.x <= r.RIGHT && lo.z >= r.BACK && hi.z <= r.FRONT && lo.y >= 0f && hi.y <= r.CEILING)
            for (o in obstacles) assertTrue("${b.name} can reach the ${o.name}", !o.hits(lo, hi))
        }
    }

    @Test
    fun `the card lamp's live light lights the table top but never the floor, the stools' rings or the rocking chair`() {
        val plan = SaloonLightPlan
        val live = plan.LIVE
        val count = live.size + plan.CASE_LIGHTS.size
        assertTrue("$count live lights", count <= 12)
        val card = live.single { it.lightRadius == plan.CARD_LAMP_REACH }
        val top = r.CARD_TABLE_SURFACE
        // Above the lamp's chimney, reaching the cards and chips on the baize...
        assertTrue(card.position.y > plan.flameOf(plan.cardTableLamp).y + 0.15f)
        for (g in r.GLASSES.filter { (it - top).length() < 0.6f }) assertTrue("glass at $g unlit", (g - card.position).length() < card.lightRadius * 0.8f)
        // ...but ending well above the floor, the pedestal's foot and the stools' foot rings, which
        // it lit straight through the tabletop when it had no shadow.
        assertTrue("reaches the floor", card.position.y - card.lightRadius > 0.2f)
        for (p in r.PROPS.filter { it.asset == "bar_chair_round_01" && (it.position - r.CARD_TABLE).length() < 1f }) {
            val ring = p.position + V3(0f, 0.25f, 0f)
            assertTrue("reaches a stool's ring at $ring", (ring - card.position).length() > card.lightRadius)
        }
        // Nor the rocking chair's back, whose flat splat mirrored it as a white board.
        val rocker = r.PROPS.single { it.role == r.ROCKING_CHAIR }
        for (y in listOf(0.5f, 0.8f, 1.0f)) assertTrue((rocker.position + V3(0f, y, 0f) - card.position).length() > card.lightRadius + 0.5f)
        // The lamp inside the doors is only a pilot flame now: the front of the hall is the moon's,
        // so no warm pool lies on the floor under the windows.
        assertTrue(plan.DOOR_LAMP_CANDELA < 2f)
    }
}
