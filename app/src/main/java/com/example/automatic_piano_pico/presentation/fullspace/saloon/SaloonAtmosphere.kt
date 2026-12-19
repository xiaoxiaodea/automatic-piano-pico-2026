package com.example.automatic_piano_pico.presentation.fullspace.saloon

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LookAtComponent
import com.pico.spatial.core.ecs.LookAtForwardDirection
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshInstancesResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A volume of haze: [count] soft sprites of [particleSize] (width in metres) drifting slowly inside
 * the box [center] ± [size] / 2, glowing [color] × [intensity] (linear, added to the scene).
 */
data class AirSpec(
    val name: String,
    val center: V3,
    val size: V3,
    val count: Int,
    val particleSize: ClosedFloatingPointRange<Float>,
    val color: Rgb,
    val intensity: Float,
    val drift: Float = 0.12f,
    val seed: Int = 1,
) {
    val min: V3
        get() = center - size * 0.5f
    val max: V3
        get() = center + size * 0.5f

    /** How far past the box a sprite's edge can reach (its sprites' centres never leave the box). */
    val reach: Float
        get() = particleSize.endInclusive / 2f

    /** One sprite of haze: its rest position, width, phase and which puff it shows. */
    class Sprite(
        val base: V3,
        val width: Float,
        val phase: Float,
        val drift: Float,
        val puff: Int,
    ) {
        fun at(t: Float): V3 =
            base + V3(drift * sin(t * 0.05f + phase * 6.3f), 0.5f * drift * sin(t * 0.037f + phase * 4.1f), drift * cos(t * 0.043f + phase * 2.7f))
    }

    /** Sprites placed so that, drifting, their centres stay inside the box. */
    val sprites: List<Sprite>
        get() {
            val random = java.util.Random(seed.toLong())
            val lo = min + V3(drift, drift * 0.5f, drift)
            val hi = max - V3(drift, drift * 0.5f, drift)
            return List(count) {
                Sprite(
                    base = V3(lo.x + random.nextFloat() * (hi.x - lo.x), lo.y + random.nextFloat() * (hi.y - lo.y), lo.z + random.nextFloat() * (hi.z - lo.z)),
                    width = particleSize.start + random.nextFloat() * (particleSize.endInclusive - particleSize.start),
                    phase = random.nextFloat(),
                    drift = drift,
                    puff = random.nextInt(3),
                )
            }
        }
}

/**
 * A thread of smoke from a cigar: [puffs] sprites rising from [ember] in turn, each living
 * [life] seconds, swelling from [startSize] to [endSize], curling and fading as it climbs [rise].
 */
data class SmokeSpec(
    val name: String,
    val ember: V3,
    val puffs: Int = 10,
    val life: Float = 6f,
    val rise: Float = 0.38f,
    val startSize: Float = 0.02f,
    val endSize: Float = 0.16f,
    val tint: Rgb = Rgb(0.075f, 0.075f, 0.08f),
) {
    /** Age of puff [i] (0 at the ember, 1 at the end of its life) at time [t]. */
    fun age(
        i: Int,
        t: Float,
    ): Float {
        val a = t / life + i.toFloat() / puffs
        return a - kotlin.math.floor(a)
    }

    fun position(
        i: Int,
        t: Float,
    ): V3 {
        val a = age(i, t)
        val curl = 0.035f * a
        return ember + V3(curl * sin(t * 0.9f + i * 2.1f + a * 5f), rise * a.pow(0.85f), curl * cos(t * 0.7f + i * 1.3f + a * 4f))
    }

    fun size(
        i: Int,
        t: Float,
    ): Float = startSize + (endSize - startSize) * age(i, t)

    /** Brightness of puff [i]: fading in at the ember and out as it thins. */
    fun strength(
        i: Int,
        t: Float,
    ): Float {
        val a = age(i, t)
        return (a / 0.08f).coerceAtMost(1f) * (1f - a).pow(1.6f)
    }
}

/** Specks of dust drifting inside a box, as additive beads of [color] (linear, added). */
data class DustCloud(
    val name: String,
    val min: V3,
    val max: V3,
    val count: Int,
    val color: Color4,
    val seed: Int,
) {
    /** One speck: a slow rise that wraps inside the box, and a gentle sway. */
    class Mote(
        val base: V3,
        val phase: Float,
        val rise: Float,
        val height: Float,
        val sway: Float,
    ) {
        fun at(t: Float): V3 {
            val y = base.y + ((t * rise + phase * height) % height)
            return V3(base.x + sway * sin(t * 0.21f + phase * 6f), y, base.z + sway * cos(t * 0.17f + phase * 4f))
        }
    }

    val motes: List<Mote>
        get() {
            val random = java.util.Random(seed.toLong())
            return List(count) {
                Mote(
                    base = V3(min.x + random.nextFloat() * (max.x - min.x), min.y, min.z + random.nextFloat() * (max.z - min.z)),
                    phase = random.nextFloat(),
                    rise = 0.006f + random.nextFloat() * 0.018f,
                    height = max.y - min.y,
                    sway = 0.03f + random.nextFloat() * 0.05f,
                )
            }
        }
}

/**
 * A flame as the guest sees it: a small upright teardrop sprite of [flameHeight] burning at
 * [flame], and round it a soft halo of [size] (about three times the flame) glowing [strength] ×
 * [SaloonAtmosphereDesign.HALO_TINT]. Both always face the guest and stand in front of the flame,
 * toward the guest, clear of the lamp's own font or candle ([clearance], their radius), so neither
 * ever cuts through its own fitting.
 */
data class HaloSpec(
    val name: String,
    val flame: V3,
    val size: Float,
    val phase: Float,
    val flameHeight: Float = size / 3f,
    val strength: Float = 1f,
    val clearance: Float = 0.02f,
    /** Radius of the wick, candle or burner right under the flame, which the flame sprite clears. */
    val flameClearance: Float = 0.012f,
) {
    /** How far in front of the flame the halo stands. */
    val offset: Float
        get() = clearance + 0.012f

    /** How far in front of the flame the flame sprite stands: just clear of the wick or burner. */
    val flameOffset: Float
        get() = flameClearance + 0.004f

    val flameWidth: Float
        get() = flameHeight * 0.5f
}

/** A soft sprite of moonlight caught in the air, part of a shaft from a window. */
data class BeamSprite(
    val name: String,
    val center: V3,
    val width: Float,
    /** 0..1 along the shaft's fade (bright near the window, fading toward the floor). */
    val strength: Float,
    val puff: Int,
)

/** An axis-aligned box in stage space that haze and light shafts keep clear of. */
data class AirBox(
    val name: String,
    val min: V3,
    val max: V3,
) {
    /**
     * The largest half-width of an axis-aligned cube centred at [p] that stays clear of the box:
     * the widest gap between them along any one axis (negative inside).
     */
    fun separation(p: V3): Float =
        max(max(min.x - p.x, p.x - max.x), max(max(min.y - p.y, p.y - max.y), max(min.z - p.z, p.z - max.z)))
}

/**
 * The air of the saloon at night: the light you can see. Smoke hangs under the tin ceiling over
 * the front of the hall and a thin haze over the open floor; the hall lamp's cone glows over the
 * piano with dust turning in it, and warm air hangs over the bar lamps. Every flame shows as a
 * small teardrop with a soft halo, the cigars send up threads of smoke, and cold shafts of
 * moonlight slant in through the front windows and over the doors ([MOON_BEAMS]).
 *
 * Everything is drawn with soft additive sprites of the project's own (the SDK's particle sprites
 * showed as hard-edged squares on this runtime). A flat sprite that crosses a wall or an object
 * shows a hard line where it passes behind it, so every haze volume and shaft sprite is kept at
 * least a sprite's half-width away from the room's surfaces and furniture.
 */
object SaloonAtmosphereDesign {
    private val r = SaloonRoomDesign

    val SYSTEMS: List<AirSpec>
        get() =
            listOf(
                // Smoke under the tin ceiling over the front of the hall: behind the fans and the
                // chandelier, above the lamp inside the doors, clear of the back bar's cornice and
                // the stairs.
                AirSpec("smoke_layer", V3(-0.25f, 4.05f, 2.45f), V3(5.9f, 0.9f, 1.9f), 30, 0.8f..1.4f, Rgb(0.62f, 0.55f, 0.48f), 0.016f, seed = 3),
                // A thin haze over the open floor, above the tables and below the gallery, short of
                // the lamp inside the doors.
                AirSpec("hall_haze", V3(0f, 2.15f, 1.4f), V3(4.4f, 0.9f, 2.6f), 22, 0.7f..1.0f, Rgb(0.6f, 0.55f, 0.5f), 0.008f, seed = 5),
                // The hall lamp's cone, between the piano's glass and the lamp: lit air.
                AirSpec("lamp_haze", V3(0f, 1.5f, -1.1f), V3(0.7f, 0.5f, 0.3f), 14, 0.4f..0.6f, Rgb(1f, 0.7f, 0.42f), 0.03f, drift = 0.06f, seed = 7),
                // Warm air over the bar, where the three chimney lamps' light rises into the smoke.
                AirSpec("bar_haze", V3(-3.05f, 2.25f, 1.35f), V3(0.6f, 0.4f, 2.6f), 10, 0.45f..0.6f, Rgb(1f, 0.72f, 0.45f), 0.012f, drift = 0.05f, seed = 9),
            )

    /** Threads of smoke from the cigars smouldering in the ashtrays. */
    val SMOKE: List<SmokeSpec>
        get() = SaloonDecorDesign.CIGAR_EMBERS.mapIndexed { i, p -> SmokeSpec("cigar_smoke_$i", p + V3(0f, 0.006f, 0f)) }

    /**
     * Dust turning in the light: warm in the hall lamp's cone over the piano, cold in the moonlight
     * inside the front windows. Drawn as tiny additive beads, which read as a point from any angle.
     */
    val DUST: List<DustCloud>
        get() =
            buildList {
                add(DustCloud("lamp_dust", V3(-0.7f, 0.9f, r.PIANO_POSITION.z + 0.12f), V3(0.7f, 2.2f, r.PIANO_POSITION.z + 0.95f), 80, Color4(0.5f, 0.36f, 0.2f, 1f), seed = 7))
                for (w in r.FRONT_WINDOWS) {
                    val x = (w.a0 + w.a1) / 2f - 0.9f
                    add(DustCloud("moon_dust_${if (w.a0 < 0f) "left" else "right"}", V3(x - 0.6f, 0.2f, r.FRONT - 2.2f), V3(x + 0.6f, 1.8f, r.FRONT - 0.6f), 36, Color4(0.148f, 0.2f, 0.336f, 1f), seed = if (w.a0 < 0f) 11 else 13))
                }
            }

    /** Radius of a dust bead. */
    const val DUST_BEAD_RADIUS = 0.0018f

    /**
     * A flame and halo for every flame in the room, sized to the flame: a kerosene lamp's flat
     * wick burns about 5 cm tall, a candle about 3.5 cm, the little chimney lamps on the bar and
     * the card table (scanned props at 0.43 scale) about 3 cm.
     */
    val HALOS: List<HaloSpec>
        get() =
            buildList {
                val room = SaloonAutomataDesign.ROOM_FLAMES
                room.forEachIndexed { i, p ->
                    val lantern = i == room.lastIndex
                    val clearance = if (lantern) 0.034f else SaloonAutomataDesign.LAMP_FONT_RADIUS
                    // The flame burns inside its chimney, in front of the burner's collar.
                    add(HaloSpec("room_$i", p, if (lantern) 0.16f else 0.11f, i * 1.7f, flameHeight = if (lantern) 0.06f else 0.05f, clearance = clearance, flameClearance = if (lantern) 0.02f else 0.027f))
                }
                PlayerPianoDesign.CANDLE_FLAMES.forEachIndexed { i, p ->
                    add(HaloSpec("case_candle_$i", p + r.PIANO_POSITION, 0.1f, 9f + i, flameHeight = 0.035f, strength = 0.6f, clearance = 0.014f, flameClearance = 0.011f))
                }
                SaloonLightPlan.oilLamps.forEachIndexed { i, prop ->
                    add(HaloSpec("oil_lamp_$i", SaloonLightPlan.flameOf(prop), 0.135f, 13f + i * 2.3f, flameHeight = 0.039f, strength = 1f, clearance = 0.04f, flameClearance = 0.012f))
                }
                BandAutomataDesign.LANTERN_FLAMES.forEachIndexed { i, p ->
                    add(HaloSpec("machine_lantern_$i", p, 0.09f, 31f + i * 1.9f, flameHeight = 0.03f, strength = 0.8f, clearance = BandAutomataDesign.LANTERN_GLASS_RADIUS + 0.004f, flameClearance = 0.012f))
                }
                SaloonLightPlan.candelabraFlames.forEachIndexed { i, p ->
                    add(HaloSpec("candle_$i", p, 0.1f, 21f + i * 0.9f, flameHeight = 0.034f, strength = 0.45f, clearance = 0.012f, flameClearance = 0.01f))
                }
            }

    /** A thin hot centre inside the glass, visible even when viewed from the
     * side of a lamp. The existing sprites still supply its flicker and halo.
     */
    fun burners() = MeshBuilder().apply {
        for (spec in HALOS) {
            if (!spec.name.startsWith("room_") && !spec.name.startsWith("oil_lamp_")) continue
            val h = spec.flameHeight
            lathe(spec.flame, listOf(0f to -0.22f * h, 0.14f * h to -0.10f * h,
                0.11f * h to 0.05f * h, 0f to 0.4f * h), 8, capBottom = false, capTop = false)
        }
    }

    /** A halo's colour at full strength: linear, added to whatever is behind. */
    val HALO_TINT = Rgb(0.17f, 0.093f, 0.035f)

    /** A flame sprite's colour: the texture carries the flame's own colours, this its brightness. */
    val FLAME_TINT = Color4(1f, 1f, 1f, 1f)

    /** One moonlight shaft sprite's colour at full strength: linear, added to whatever is behind. */
    val MOON_BEAM_TINT = Rgb(0.02f, 0.03f, 0.056f)

    /**
     * Furniture and fittings near the haze and the moonlight that no sprite may reach, besides the
     * room's own walls, floor and ceiling.
     */
    val OBSTACLES: List<AirBox>
        get() =
            buildList {
                add(AirBox("bar", V3(r.BAR_FRONT_X - 0.7f, 0f, r.BAR_Z0 - 0.1f), V3(r.BAR_FRONT_X + 0.05f, 1.7f, r.BAR_Z1 + 0.1f)))
                add(AirBox("back bar", V3(r.LEFT, 0f, r.BAR_Z0), V3(-3.95f, 3.3f, r.BAR_Z1)))
                val t = r.CARD_TABLE
                add(AirBox("card table", V3(t.x - 1.15f, 0f, t.z - 1.15f), V3(t.x + 1.15f, 1.25f, t.z + 1.15f)))
                for (p in r.PROPS) {
                    when (p.asset) {
                        "wine_barrel_01" -> add(AirBox("barrel", p.position - V3(0.4f, 0f, 0.4f), p.position + V3(0.4f, 0.9f, 0.4f)))
                        "Rockingchair_01" -> add(AirBox("rocking chair", p.position - V3(0.55f, 0f, 0.55f), p.position + V3(0.55f, 1.25f, 0.55f)))
                        "WoodenTable_02" -> add(AirBox("side table", p.position - V3(0.2f, 0f, 0.2f), p.position + V3(0.2f, 0.5f, 0.2f)))
                        "bar_chair_round_01" -> add(AirBox("stool", p.position - V3(0.3f, 0f, 0.3f), p.position + V3(0.3f, 0.8f, 0.3f)))
                    }
                }
                add(AirBox("stairs", V3(r.STAIR_X0 - 0.1f, 0f, r.GALLERY_FRONT_Z), V3(r.STAIR_X1, r.GALLERY_Y + 1.0f, r.STAIR_BOTTOM_Z + 0.15f)))
                val (lo, hi) = SaloonAutomataDesign.DOOR_LAMP_BOUNDS
                add(AirBox("door lamp", lo, hi))
                for (p in SaloonDecorDesign.PICTURES) {
                    if (p.wall == WallFacing.FRONT) {
                        val m = if (p.framed) 0.08f else 0f
                        add(AirBox(p.asset, V3(p.center.x - p.width / 2f - m, p.center.y - p.height / 2f - m, r.FRONT - 0.12f), V3(p.center.x + p.width / 2f + m, p.center.y + p.height / 2f + m, r.FRONT)))
                    }
                }
                // The batwing leaves and their casing, at the doorway.
                add(AirBox("batwing doors", V3(r.DOOR.a0 - 0.1f, 0f, r.FRONT - 0.12f), V3(r.DOOR.a1 + 0.1f, 1.6f, r.FRONT)))
            }

    /** Shaft sprites keep this much air between their edge and any surface. */
    private const val BEAM_MARGIN = 0.06f

    /** Spacing of the sprites along a shaft, and the smallest one worth drawing (half-width). */
    private const val BEAM_STEP = 0.4f
    private const val BEAM_MIN_HALF = 0.12f

    /**
     * Shafts of moonlight in the dusty air: a string of soft round sprites along the moonlight
     * from the middle of each front window and of the doorway above the batwing leaves. Each
     * sprite is as wide as the window allows but never reaches a wall, the floor or the furniture
     * (so no flat sprite is cut by a surface into a hard line); the shaft starts clear of the wall
     * and its pictures, brightens over its first half metre and fades toward the floor. Seen from
     * any side it is a soft column of light, never a flat band.
     */
    val MOON_BEAMS: List<BeamSprite>
        get() =
            buildList {
                val moon = SaloonLightPlan.MOON
                val obstacles = OBSTACLES
                fun shaft(
                    name: String,
                    window: V3,
                    maxHalf: Float,
                ) {
                    val length = window.y / -moon.y
                    // The sprites that fit, then their strengths along what is actually drawn: a
                    // shaft cut short by furniture still fades in at the window and out at its end.
                    val fit = ArrayList<Pair<V3, Float>>()
                    var s = 0f
                    while (s <= length) {
                        val c = window + moon * s
                        val clear = minOf(roomClearance(c), obstacles.minOf { it.separation(c) }) - BEAM_MARGIN
                        val half = minOf(maxHalf, clear)
                        if (half >= BEAM_MIN_HALF) fit += c to half
                        s += BEAM_STEP
                    }
                    fit.forEachIndexed { k, (c, half) ->
                        val t = if (fit.size > 1) k.toFloat() / (fit.size - 1) else 0f
                        val fadeIn = 0.3f + 0.7f * smooth(0f, 0.3f, t)
                        val fadeOut = 1f - 0.8f * t
                        add(BeamSprite("${name}_$k", c, 2f * half, fadeIn * fadeOut * (half / maxHalf).coerceAtLeast(0.4f), k % 3))
                    }
                }
                for (w in r.FRONT_WINDOWS) {
                    val name = "moon_beam_${if (w.a0 < 0f) "left" else "right"}"
                    shaft(name, V3((w.a0 + w.a1) / 2f, (w.y0 + w.y1) / 2f, r.FRONT), 0.45f * minOf(w.a1 - w.a0, w.y1 - w.y0))
                }
                shaft("moon_beam_door", V3((r.DOOR.a0 + r.DOOR.a1) / 2f, (1.6f + r.DOOR.y1) / 2f, r.FRONT), 0.45f * minOf(r.DOOR.a1 - r.DOOR.a0, r.DOOR.y1 - 1.6f))
            }

    /** Distance from [p] to the nearest wall, the floor or the ceiling (negative outside). */
    fun roomClearance(p: V3): Float = minOf(p.x - r.LEFT, r.RIGHT - p.x, p.z - r.BACK, r.FRONT - p.z, p.y, r.CEILING - p.y)

    private fun smooth(
        e0: Float,
        e1: Float,
        x: Float,
    ): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * A candle or wick flame for an additive sprite, [w] × [h] ARGB pixels from the top row: a
     * teardrop with a round foot and a drawn-out tip, a near-white core over the wick, yellow to
     * orange outward, a little blue at the foot, and a faint warm glow round it that falls to black
     * well inside the image, so no sprite edge can show.
     */
    fun flamePixels(
        w: Int,
        h: Int,
    ): IntArray =
        IntArray(w * h) { i ->
            val u = ((i % w) + 0.5f) / w * 2f - 1f
            // t: 0 at the bottom row, 1 at the top.
            val t = 1f - ((i / w) + 0.5f) / h
            val foot = 0.3f
            val half =
                if (t < foot) {
                    val k = ((foot - t) / 0.2f).coerceAtMost(1f)
                    0.42f * sqrt(max(0f, 1f - k * k))
                } else {
                    0.42f * (1f - ((t - foot) / 0.66f).coerceIn(0f, 1f)).pow(0.85f)
                }
            val d = if (half > 1e-4f) abs(u) / half else 9f
            // Full in the body, thinning out over the last fifth so the tip trails off.
            val body = smooth(1f, 0.35f, d) * smooth(0.97f, 0.76f, t)
            val core = smooth(0.75f, 0.1f, d) * smooth(0.12f, 0.3f, t) * smooth(0.75f, 0.42f, t)
            val blue = smooth(0.5f, 0f, d) * smooth(0.1f, 0.2f, t) * smooth(0.32f, 0.2f, t)
            val glow = 0.22f * exp(-(u * u / 0.35f + (t - 0.42f) * (t - 0.42f) / 0.12f)) * smooth(1f, 0.8f, abs(u)) * smooth(0f, 0.12f, t) * smooth(1f, 0.85f, t)
            val rr = body * 1.0f + glow * 0.9f
            val gg = body * (0.5f + 0.45f * core) + glow * 0.45f
            val bb = body * (0.12f + 0.55f * core) + 0.5f * blue * (1f - core) + glow * 0.12f
            val l = core * 0.25f
            fun c(v: Float) = ((v + l).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val a = max(rr, max(gg, bb)).coerceIn(0f, 1f)
            (c(a - l) shl 24) or (c(rr) shl 16) or (c(gg) shl 8) or c(bb)
        }

    const val FLAME_TEXTURE_W = 32
    const val FLAME_TEXTURE_H = 64
}

/**
 * Light you can see in the air, drawn by a shader instead of sprites: smooth tubes of additive
 * light whose brightness falls to nothing at their silhouette (the facing term of the
 * `LightVolume` / `MoonVolume` shader graphs in `saloon_shaders.bundle`, authored in Spatial
 * Editor), with slow noise drifting through them. One warm cone hangs under the hall lamp over
 * the keyboard; cold shafts slant in from the right front window and over the batwing doors.
 */
object LightVolumesDesign {
    const val BUNDLE = "asset://saloon_shaders.bundle"
    const val WARM_MATERIAL = "Scenes/Hi/Root/Root/Materials/LightVolume"
    const val MOON_MATERIAL = "Scenes/Hi/Root/Root/Materials/MoonVolume"

    /** Peak brightness written into the meshes (the shaders multiply it by their own 0.5). */
    const val LAMP_LEVEL = 0.22f
    const val MOON_LEVEL = 0.1f

    private fun cross(a: V3, b: V3) = V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)

    /** Direction the hall lamp's cone points, from its spot's pitch. */
    val LAMP_DIRECTION: V3
        get() {
            val p = Math.toRadians(SaloonLightPlan.LANTERN_SPOT.pitchDegrees.toDouble())
            return V3(0f, kotlin.math.sin(p).toFloat(), -kotlin.math.cos(p).toFloat())
        }

    /** The warm cone under the hall lamp: bright at the lamp, gone before the keys. */
    val LAMP_RINGS: List<VolumeRing>
        get() {
            val d = LAMP_DIRECTION
            val x = V3(1f, 0f, 0f)
            val y = cross(d, x).normalized()
            val spread = kotlin.math.tan(Math.toRadians(24.0)).toFloat()
            return listOf(0.06f to 0f, 0.18f to 1f, 0.4f to 0.93f, 0.7f to 0.79f, 1.0f to 0.44f, 1.3f to 0.12f, 1.6f to 0f).map { (s, level) ->
                val r = 0.035f + s * spread
                VolumeRing(SaloonLightPlan.LANTERN_FLAME + d * s, x * r, y * r, level * LAMP_LEVEL)
            }
        }

    /** A shaft from an opening centred at [from] with half-size [halfWidth] × [halfHeight], down to the floor. */
    private fun shaft(
        from: V3,
        halfWidth: Float,
        halfHeight: Float,
    ): List<VolumeRing> {
        val d = SaloonLightPlan.MOON
        val x = (V3(1f, 0f, 0f) - d * d.x).normalized()
        val y = cross(d, x).normalized()
        val length = from.y / -d.y
        return listOf(0.25f to 0f, 0.8f to 1f, 0.4f * length to 0.7f, 0.7f * length to 0.38f, 0.95f * length to 0f).map { (s, level) ->
            VolumeRing(from + d * s, x * halfWidth, y * (halfHeight * 0.85f), level * MOON_LEVEL)
        }
    }

    /** The moonlight shafts: the right front window (the left one's falls on the bar) and the doorway. */
    val MOON_SHAFTS: List<List<VolumeRing>>
        get() {
            val r = SaloonRoomDesign
            val w = r.FRONT_WINDOWS.first { it.a0 > 0f }
            return listOf(
                shaft(V3((w.a0 + w.a1) / 2f, (w.y0 + w.y1) / 2f, r.FRONT), (w.a1 - w.a0) * 0.42f, (w.y1 - w.y0) * 0.42f),
                shaft(V3((r.DOOR.a0 + r.DOOR.a1) / 2f, (1.6f + r.DOOR.y1) / 2f, r.FRONT), (r.DOOR.a1 - r.DOOR.a0) * 0.42f, (r.DOOR.y1 - 1.6f) * 0.42f),
            )
        }

    fun lampCone(): MeshBuilder = MeshBuilder().apply { lightVolume(LAMP_RINGS, 40) }

    fun moonShafts(): MeshBuilder = MeshBuilder().apply { for (s in MOON_SHAFTS) lightVolume(s, 40) }
}

/**
 * Builds the air: soft camera-facing sprites for the haze, the cigar smoke, the moonlight shafts,
 * the flames and their halos, and instanced beads for the dust; [frame] moves them. Main thread
 * only.
 */
class SaloonAtmosphereRig(
    private val lib: SaloonMaterialLibrary,
    private val keep: (AutoCloseable) -> Unit,
) {
    var systems = 0
        private set

    var halos = 0
        private set

    var beams = 0
        private set

    private val haloSprites = mutableListOf<Pair<HaloSpec, TransformComponent>>()
    private val flameSprites = mutableListOf<Pair<HaloSpec, TransformComponent>>()
    private val hazeSprites = mutableListOf<Pair<AirSpec.Sprite, TransformComponent>>()
    private val smokePuffs = mutableListOf<Triple<SmokeSpec, Int, Pair<TransformComponent, UnlitMaterial>>>()
    // Nearby specks ride the same air current. The parent drifts every frame.
    // A speck's local transform changes only when it wraps to the bottom.
    private class DustBatch(
        val instances: MeshInstancesResource,
        val transform: TransformComponent,
        val current: DustCloud.Mote,
        val points: List<V3>,
    ) {
        private val wraps = IntArray(points.size)

        fun move(t: Float) {
            val dy = current.rise * t
            val p = current.phase
            transform.setPosition(
                Vector3(
                    current.sway * sin(t * 0.21f + p * 6f), dy,
                    current.sway * cos(t * 0.17f + p * 4f),
                ),
            )
            for (i in points.indices) {
                val m = points[i]
                val lap = ((m.y + dy) / current.height).toInt()
                if (lap == wraps[i]) continue
                wraps[i] = lap
                val point = Vector3(m.x, current.base.y + m.y - lap * current.height, m.z)
                instances.update("d$i", Transform(point, IDENTITY, ONE))
            }
        }
    }

    private var lastAirTick = -1

    private val dust = mutableListOf<DustBatch>()

    suspend fun attach(
        root: Entity,
        textures: SaloonTextures,
        yieldForInput: suspend () -> Unit,
    ) {
        val quad = quad()
        val puff = PreparedMesh.from("puff_sprite", MeshBuilder().apply { puffSprite() }).upload().also(keep)
        runCatching { attachHaze(root, textures, puff) }.onFailure { Log.w(LOG_TAG, "saloon_haze_failed", it) }
        yieldForInput()
        runCatching { attachSmoke(root, textures, puff) }.onFailure { Log.w(LOG_TAG, "saloon_smoke_failed", it) }
        yieldForInput()
        runCatching { attachHalos(root, textures, quad) }.onFailure { Log.w(LOG_TAG, "saloon_halos_failed", it) }
        yieldForInput()
        runCatching { attachDust(root) }.onFailure { Log.w(LOG_TAG, "saloon_dust_failed", it) }
        yieldForInput()
        // Shader light volumes where the runtime can load them; the sprite shafts otherwise.
        volumes = runCatching { attachVolumes(root) }.onFailure { Log.w(LOG_TAG, "saloon_light_volumes_failed", it) }.getOrDefault(0)
        if (volumes == 0) runCatching { attachMoonBeams(root, textures, puff) }.onFailure { Log.w(LOG_TAG, "saloon_moon_beams_failed", it) }
    }

    /**
     * Per frame: haze drifts, smoke rises, flames flicker and leap with [gust] (heavy bass), their
     * halos breathe with them, dust turns.
     */
    fun frame(
        t: Float,
        gust: Float = 0f,
    ) {
        // Sample slow diffusion at staggered intervals. All positions follow
        // the same clock, including the first frame after a long interruption.
        val tick = (t * 90f).toInt()
        val previous = lastAirTick
        lastAirTick = tick
        fun due(i: Int, period: Int) =
            previous < 0 || (tick + i) / period != (previous + i) / period
        hazeSprites.forEachIndexed { i, (sprite, e) ->
            if (due(i, 20)) e.setPosition(sprite.at(t).vec())
        }
        smokePuffs.forEachIndexed { index, (spec, i, puff) ->
            if (!due(index, 5)) return@forEachIndexed
            val (e, material) = puff
            val s = spec.size(i, t)
            e.setPosition(spec.position(i, t).vec())
            e.setScaleVector(Vector3(s, s, s))
            val k = spec.strength(i, t)
            material.setBaseColor(Color4(spec.tint.r * k, spec.tint.g * k, spec.tint.b * k, 1f))
        }
        for (batch in dust) batch.move(t)
        haloSprites.forEachIndexed { i, (spec, sprite) ->
            if (!due(i, 4)) return@forEachIndexed
            val s = spec.size * (1f + 0.07f * SaloonChoreography.flicker(t, spec.phase))
            sprite.setScaleVector(Vector3(s, s, s))
        }
        flameSprites.forEachIndexed { i, (spec, sprite) ->
            if (!due(i, 2)) return@forEachIndexed
            val f = SaloonChoreography.flicker(t * 1.6f, spec.phase + 0.4f)
            val shiver = 0.04f * sin(t * 31f + i * 1.3f)
            val h = spec.flameHeight * (1f + 0.12f * f + shiver + 0.3f * gust)
            val w = spec.flameWidth * (1f - 0.05f * f)
            sprite.setScaleVector(Vector3(w, h, 1f))
            // The quad scales about its foot, so the flame stretches up from the wick.
            if (due(i, 10)) {
                sprite.setPosition(Vector3(0.0015f * sin(t * 3.1f + i * 2f), flameFootY(spec), spec.flameOffset))
            }
        }
    }

    /** A unit quad facing +Z with UVs over the whole image. */
    private fun quad(): MeshResource =
        PreparedMesh.from(
            "air_sprite",
            MeshBuilder().apply {
                quadUv(V3(-0.5f, -0.5f, 0f), V3(0.5f, -0.5f, 0f), V3(0.5f, 0.5f, 0f), V3(-0.5f, 0.5f, 0f), floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
            },
        ).upload().also(keep)

    /** Turns [e] to face the viewer, its local +Z toward the eyes and its up kept upright. */
    private fun faceViewer(e: Entity) {
        e.components.set(
            LookAtComponent().apply {
                setViewerAsTarget()
                lookAtForwardDirection = LookAtForwardDirection.POSITIVE_Z
                alignLocalUpToWorldUp = true
            }
        )
    }

    private fun attachHaze(
        root: Entity,
        textures: SaloonTextures,
        quad: MeshResource,
    ) {
        for (spec in SaloonAtmosphereDesign.SYSTEMS) {
            val k = spec.intensity
            val materials = textures.puffs.map { lib.additive(it, Color4(spec.color.r * k, spec.color.g * k, spec.color.b * k, 1f)) }
            spec.sprites.forEachIndexed { i, sprite ->
                val e =
                    ModelEntity(quad, materials[sprite.puff]).apply {
                        setName("air_${spec.name}_$i")
                        transform().setPosition(sprite.base.vec())
                        transform().setScaleVector(Vector3(sprite.width, sprite.width, sprite.width))
                        root.addChild(this)
                    }
                faceViewer(e)
                hazeSprites += sprite to e.transform()
            }
            systems += 1
        }
    }

    private fun attachSmoke(
        root: Entity,
        textures: SaloonTextures,
        quad: MeshResource,
    ) {
        for (spec in SaloonAtmosphereDesign.SMOKE) {
            for (i in 0 until spec.puffs) {
                // Each puff fades on its own, so each has its own material.
                val material = lib.additive(textures.puffs[i % textures.puffs.size], Color4(spec.tint.r, spec.tint.g, spec.tint.b, 1f))
                val e =
                    ModelEntity(quad, material).apply {
                        setName("${spec.name}_$i")
                        transform().setPosition(spec.ember.vec())
                        root.addChild(this)
                    }
                faceViewer(e)
                smokePuffs += Triple(spec, i, e.transform() to material)
            }
            systems += 1
        }
    }

    private fun attachDust(root: Entity) {
        val rad = SaloonAtmosphereDesign.DUST_BEAD_RADIUS
        val bead =
            PreparedMesh.from(
                "dust_bead",
                MeshBuilder().apply { lathe(V3(0f, -rad, 0f), listOf(0f to 0f, rad * 0.7f to rad * 0.3f, rad to rad, rad * 0.7f to rad * 1.7f, 0f to 2f * rad), 8) },
            ).upload().also(keep)
        for (cloud in SaloonAtmosphereDesign.DUST) {
            val material = lib.glowBead(cloud.color)
            // Sort by speed to preserve the spread of slow and fast motes.
            // Every speck retains its original position and phase along y.
            val currents = cloud.motes.sortedBy { it.rise }.chunked(16)
            currents.forEachIndexed { index, group ->
                val current = group[group.size / 2]
                val points = group.map { V3(it.base.x, it.phase * it.height, it.base.z) }
                val name = "${cloud.name}_$index"
                val initial = points.mapIndexed { i, m ->
                    val p = Vector3(m.x, cloud.min.y + m.y, m.z)
                    MeshInstancesResource.Instance("d$i", Transform(p, IDENTITY, ONE))
                }
                val instances = MeshInstancesResource.create(name, initial).also(keep)
                val e = ModelEntity(bead, material).apply {
                    setName(name)
                    requireNotNull(components[ModelComponent::class.java]).meshInstances = instances
                    root.addChild(this)
                }
                dust += DustBatch(instances, e.transform(), current, points)
            }
        }
    }

    var volumes = 0
        private set

    /** The shader-drawn light volumes: the hall lamp's cone and the moonlight shafts. */
    private fun attachVolumes(root: Entity): Int {
        val bundle = AssetBundle.load(LightVolumesDesign.BUNDLE)
        var made = 0
        for ((name, path, mesh) in listOf(
            Triple("light_volume_lamp", LightVolumesDesign.WARM_MATERIAL, LightVolumesDesign.lampCone()),
            Triple("light_volume_moon", LightVolumesDesign.MOON_MATERIAL, LightVolumesDesign.moonShafts()),
        )) {
            val material = ShaderGraphMaterial.loadFromAssetBundle(bundle, path)
            check(material.valid) { "shader material $path did not load" }
            material.setBlendingMode(BlendingMode.ADD)
            material.setDepthWrite(false)
            // The additive cone projects both walls across the keyboard. Shade one wall for
            // the lamp and retain both walls of the long shafts seen through the windows.
            val culling = if (path == LightVolumesDesign.WARM_MATERIAL) MaterialCullingMode.BACK else MaterialCullingMode.NONE
            material.setCullingMode(culling)
            material.toGlobal()
            Log.i(LOG_TAG, "saloon_light_volume=$name parameters=${material.getParameterNames().joinToString()}")
            ModelEntity(PreparedMesh.from(name, mesh).upload().also(keep), material).apply {
                setName(name)
                root.addChild(this)
            }
            made += 1
        }
        return made
    }

    /** Moonlight shafts: static soft sprites strung along the beams, a few shared materials. */
    private fun attachMoonBeams(
        root: Entity,
        textures: SaloonTextures,
        quad: MeshResource,
    ) {
        val tint = SaloonAtmosphereDesign.MOON_BEAM_TINT
        val materials = HashMap<Pair<Int, Int>, UnlitMaterial>()
        for (b in SaloonAtmosphereDesign.MOON_BEAMS) {
            val level = (b.strength * BEAM_LEVELS).toInt().coerceIn(0, BEAM_LEVELS)
            if (level == 0) continue
            val k = level / BEAM_LEVELS.toFloat()
            val material = materials.getOrPut(level to b.puff) { lib.additive(textures.puffs[b.puff % textures.puffs.size], Color4(tint.r * k, tint.g * k, tint.b * k, 1f)) }
            val e =
                ModelEntity(quad, material).apply {
                    setName(b.name)
                    transform().setPosition(b.center.vec())
                    transform().setScaleVector(Vector3(b.width, b.width, b.width))
                    root.addChild(this)
                }
            faceViewer(e)
            beams += 1
        }
    }

    private fun attachHalos(
        root: Entity,
        textures: SaloonTextures,
        quad: MeshResource,
    ) {
        val tint = SaloonAtmosphereDesign.HALO_TINT
        val haloMaterials = HashMap<Float, UnlitMaterial>()
        val flameBitmap =
            ProceduralTextures.alphaBitmap(
                SaloonAtmosphereDesign.flamePixels(SaloonAtmosphereDesign.FLAME_TEXTURE_W, SaloonAtmosphereDesign.FLAME_TEXTURE_H),
                SaloonAtmosphereDesign.FLAME_TEXTURE_W,
                SaloonAtmosphereDesign.FLAME_TEXTURE_H,
            )
        val flameMaterial = lib.additive(flameBitmap, SaloonAtmosphereDesign.FLAME_TINT)
        // The flame quad's anchor is near its foot, so it scales up from the wick.
        val flameQuad =
            PreparedMesh.from(
                "flame_sprite",
                MeshBuilder().apply {
                    val b = -FLAME_FOOT
                    quadUv(V3(-0.5f, b, 0f), V3(0.5f, b, 0f), V3(0.5f, b + 1f, 0f), V3(-0.5f, b + 1f, 0f), floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
                },
            ).upload().also(keep)
        for (spec in SaloonAtmosphereDesign.HALOS) {
            val pivot =
                Entity().apply {
                    setName("halo_${spec.name}")
                    transform().setPosition(spec.flame.vec())
                    root.addChild(this)
                }
            faceViewer(pivot)
            val material = haloMaterials.getOrPut(spec.strength) { lib.additive(textures.glow, Color4(tint.r * spec.strength, tint.g * spec.strength, tint.b * spec.strength, 1f)) }
            val sprite =
                ModelEntity(quad, material).apply {
                    setName("halo_${spec.name}_sprite")
                    transform().setPosition(Vector3(0f, 0f, spec.offset))
                    transform().setScaleVector(Vector3(spec.size, spec.size, spec.size))
                    pivot.addChild(this)
                }
            haloSprites += spec to sprite.transform()
            val flame =
                ModelEntity(flameQuad, flameMaterial).apply {
                    setName("flame_${spec.name}")
                    transform().setPosition(Vector3(0f, flameFootY(spec), spec.flameOffset))
                    transform().setScaleVector(Vector3(spec.flameWidth, spec.flameHeight, 1f))
                    pivot.addChild(this)
                }
            flameSprites += spec to flame.transform()
        }
        halos = haloSprites.size
    }

    /** Where the flame quad's anchor sits so that, at rest, the flame's visual centre is the flame point. */
    private fun flameFootY(spec: HaloSpec): Float = -(FLAME_CENTRE - FLAME_FOOT) * spec.flameHeight

    private fun Entity.transform(): TransformComponent =
        requireNotNull(components[TransformComponent::class.java]) { "PICO entity has no TransformComponent" }

    private companion object {
        const val LOG_TAG = "AutomaticPiano"
        val IDENTITY = Quat(0f, 0f, 0f, 1f)
        val ONE = Vector3(1f, 1f, 1f)

        /** Strength levels of the moonlight sprites' materials. */
        const val BEAM_LEVELS = 6

        /** Fraction of the flame quad below its anchor (the texture's foot is just above it). */
        const val FLAME_FOOT = 0.1f

        /** Height (fraction of the quad, from its bottom) of the flame's visual centre in the texture. */
        const val FLAME_CENTRE = 0.4f
    }
}
