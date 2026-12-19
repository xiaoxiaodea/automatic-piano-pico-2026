package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.sqrt

/** Moonlight through a window: the pane's size, the direction it faces into the room, and the beam. */
data class WindowBeam(
    val width: Float,
    val height: Float,
    /** Unit normal of the pane, pointing into the room. */
    val facing: V3,
    /** Unit direction the moonlight travels. */
    val beam: V3,
)

/**
 * One light of the saloon at night. [candela] is its luminous intensity: a candle is about 1, a
 * kerosene lamp with a round wick 6–20. The bake uses every light at its real position with soft
 * shadows of [sourceRadius]; at runtime a smaller set of live lights ([SaloonLightPlan.LIVE])
 * lights the piano, the machines and the props to the same plan.
 */
data class NightLight(
    val name: String,
    val position: V3,
    val candela: Float,
    val tone: LampTone,
    val sourceRadius: Float = 0.012f,
    val window: WindowBeam? = null,
    /** A shaded lamp's cone (the bake's counterpart of the live spot). */
    val spot: SpotSpec? = null,
)

/**
 * The lighting design of the saloon at night: warm pools of kerosene light with real darkness
 * between them, the piano the brightest place in the room.
 *
 * - The piano: a hanging hall lamp with a tin reflector, hung from the gallery beam in front of
 *   the bay, throws the strongest pool down over the keyboard and the floor before it; the two
 *   wall sconces either side, the candelabra on the lid and the candles on the case add to it.
 * - The bar: three chimney lamps on the counter light the bar top, the stools and the bottles.
 * - The card table: one lamp on the baize, a pool for the chairs.
 * - The entrance: a lamp hung inside the batwing doors lights the way in and the pictures and
 *   the bill either side of the doors, which no other lamp reaches.
 * - Above: the chandelier turned low, two dim sconces on the gallery, so the ceiling and the
 *   upper walls fall into shadow.
 * - Cold moonlight through the front windows and the stair window lays pale patches on the floor
 *   and the stairs, the only light that is not warm.
 */
object SaloonLightPlan {
    /**
     * Hall lamp hung from a bracket on the front of the gallery beam: its flame. Far enough in
     * front of the piano that the keyboard lies outside the shadow of the lamp's own oil font.
     */
    val LANTERN_FLAME = V3(0f, 2.2f, SaloonRoomDesign.GALLERY_FRONT_Z + 0.06f)

    /**
     * The lamp hung inside the batwing doors: its flame, far enough into the room to light the
     * front wall's pictures nearer face on, high enough to clear the doors and the guests.
     */
    val DOOR_LAMP_FLAME = V3(0f, 2.55f, SaloonRoomDesign.FRONT - 0.85f)

    /** Brass candelabra on the piano lid (its prop's flames, from the CC0 model, prop space). */
    val CANDELABRA_FLAMES =
        listOf(
            V3(-0.400f, 0.354f, 0f), V3(0f, 0.389f, 0f), V3(-0.106f, 0.371f, 0f), V3(0.106f, 0.370f, 0f),
            V3(0.401f, 0.818f, 0f), V3(0.572f, 0.733f, 0f), V3(0.229f, 0.733f, 0f), V3(0.488f, 0.739f, 0.149f),
            V3(0.312f, 0.739f, -0.149f), V3(0.487f, 0.739f, -0.151f), V3(0.313f, 0.741f, 0.147f),
        )

    /** Flame of the chimney oil-lamp prop above its base, at full size. */
    private const val OIL_LAMP_FLAME_HEIGHT = 0.497f

    /** Direction the moonlight travels, in through the front and stair windows. */
    val MOON = V3(-0.35f, -0.42f, -0.84f).normalized()

    /** The stair window faces the side: its light keeps the steeper slant across the stairs. */
    private val MOON_STAIR = V3(-0.45f, -0.6f, -0.66f).normalized()

    fun flameOf(prop: PropSpec): V3 = prop.position + V3(0f, OIL_LAMP_FLAME_HEIGHT * prop.scale, 0f)

    val oilLamps: List<PropSpec>
        get() = SaloonRoomDesign.PROPS.filter { it.asset == "vintage_oil_lamp" }

    val candelabra: PropSpec
        get() = SaloonRoomDesign.PROPS.first { it.asset == "brass_candleholders" }

    /** The chimney lamp standing on the card table's baize. */
    val cardTableLamp: PropSpec
        get() = oilLamps.minBy { (it.position - SaloonRoomDesign.CARD_TABLE_SURFACE).length() }

    /** Where every candle on the candelabra burns, in the room. */
    val candelabraFlames: List<V3>
        get() = candelabra.let { c -> CANDELABRA_FLAMES.map { c.position + it * c.scale } }

    // Soft light bounced off the apron. The short reach picks out metal edges
    // below the overhang without casting a second hot spot on the keyboard.
    val APRON_LIGHTS: List<NightLight>
        get() = listOf(
            NightLight("apron_drums", DrumMachineDesign.PLACEMENT.place(V3(0.07f, 0.56f, 0.80f)), 0.92f, LampTone.CABINET, 0.22f),
            NightLight("apron_xylo", XylophoneAutomatonDesign.PLACEMENT.place(V3(-0.10f, 0.65f, 0.86f)), 0.87f, LampTone.NEUTRAL, 0.21f),
            NightLight("orrery_bounce", SaloonRoomDesign.ORRERY + V3(-0.24f, 0.29f, 0.18f), 0.16f, LampTone.CABINET, 0.125f),
        )

    // A point at the centre of the broad Cycles source misses the web at seated eye
    // height. Place its live equivalent lower and farther out to widen the glint.
    internal fun reflectionPosition(light: NightLight): V3 = when (light.name) {
        "apron_drums" -> DrumMachineDesign.PLACEMENT.place(V3(0.275f, 0.283f, 1.025f))
        "apron_xylo" -> XylophoneAutomatonDesign.PLACEMENT.place(V3(-0.064f, 0.535f, 1.065f))
        else -> light.position
    }

    internal val BAND_SPILL: List<NightLight>
        get() = listOf(
            NightLight("gallery_drums", DrumMachineDesign.PLACEMENT.place(V3(-0.54f, 1.96f, 0.68f)), 1.21f, LampTone.NEUTRAL, 0.16f),
            NightLight("gallery_xylo", XylophoneAutomatonDesign.PLACEMENT.place(V3(0.56f, 1.91f, 0.57f)), 1.05f, LampTone.CABINET, 0.17f),
        )

    /** Every light, at its true position, for the offline bake. */
    val BAKE: List<NightLight>
        get() =
            buildList {
                // The key: one strong lamp on the piano. Everything else is turned low around it, so the
                // room is a pool of light on the instrument with darkness and cold moonlight beyond.
                add(NightLight("piano_lamp", LANTERN_FLAME, KEY_CANDELA, LampTone.FLAME, sourceRadius = 0.085f, spot = LANTERN_SPOT))
                val sconces = SaloonRoomDesign.SCONCES.map { it + SaloonRoomDesign.SCONCE_FLAME }
                // Either side of the piano, over the drums and over the xylophone, two low on the gallery.
                val sconceCandela = SCONCE_CANDELA
                // A broad source (flame plus its chimney and reflector), so the shadows the sconces
                // throw across the gallery soffit and the walls have soft edges the lightmap can hold.
                sconces.forEachIndexed { i, p -> add(NightLight("sconce_$i", p, sconceCandela[i], LampTone.FLAME, 0.055f)) }
                SaloonAutomataDesign.ROOM_FLAMES.subList(sconces.size, sconces.size + SaloonRoomDesign.CHANDELIER_BURNERS).forEachIndexed { i, p ->
                    add(NightLight("chandelier_$i", p, 0.094f, LampTone.FLAME, 0.069f))
                }
                add(NightLight("door_lamp", DOOR_LAMP_FLAME, DOOR_LAMP_CANDELA, LampTone.FLAME, 0.06f))
                oilLamps.forEachIndexed { i, prop ->
                    val byBar = prop.position.x < SaloonRoomDesign.BAR_FRONT_X
                    val intensity = when {
                        byBar -> BAR_LAMP_CANDELA
                        prop == cardTableLamp -> 0.32f
                        else -> 0.2f
                    }
                    add(NightLight("oil_lamp_$i", flameOf(prop), intensity, LampTone.FLAME, if (byBar || prop == cardTableLamp) 0.066f else 0.02f))
                }
                // Soft spill from the three chimney shades across the counter lip.
                // The sources are above seat level and cast shadows through the stools.
                for (z in listOf(0.54f, 2.24f)) {
                    add(NightLight("bar_spill_$z", V3(SaloonRoomDesign.BAR_FRONT_X + 0.25f, 1.43f, z),
                        0.12f, LampTone.FLAME, 0.36f))
                }
                // A running lantern on the floor by each band machine's drive, so its wheels can be seen.
                BandAutomataDesign.LANTERN_FLAMES.forEachIndexed { i, p -> add(NightLight("machine_lantern_$i", p, MACHINE_LANTERN_CANDELA, LampTone.FLAME, 0.01f)) }
                addAll(APRON_LIGHTS)
                // Soft spill from the gallery. The oblique pools separate the feet from the
                // floor and pick up the playing surfaces above the two low cabinet lights.
                addAll(BAND_SPILL)
                val c = candelabra
                CANDELABRA_FLAMES.forEachIndexed { i, f -> add(NightLight("candle_$i", c.position + f * c.scale, CANDLE_CANDELA, LampTone.FLAME, 0.008f)) }
                PlayerPianoDesign.CANDLE_FLAMES.forEachIndexed { i, f ->
                    add(NightLight("case_candle_$i", f + SaloonRoomDesign.PIANO_POSITION, 0.03f, LampTone.FLAME, 0.008f))
                }
                // The lamps inside the glazed piano and the band cabinet glow through their glass.
                PlayerPianoDesign.CABINET_LIGHTS.forEachIndexed { i, p ->
                    add(NightLight("piano_cabinet_$i", p + SaloonRoomDesign.PIANO_POSITION, CABINET_CANDELA[i], LampTone.CABINET, 0.03f))
                }
                PlayerPianoDesign.GEAR_LIGHTS.forEachIndexed { i, p ->
                    add(NightLight("piano_gear_bay_$i", p + SaloonRoomDesign.PIANO_POSITION, 0.08f, LampTone.CABINET, 0.02f))
                }
                // Moonlight through the two front windows, over the batwing doors and the stair window:
                // a little stronger than the first plan, so the front of the hall shows its pale
                // patches on the floor and some cold bounce instead of falling to black.
                val inset = 0.07f
                val front = SaloonRoomDesign.FRONT - inset
                val south = V3(0f, 0f, -1f)
                for (x in listOf(-2.7f, 2.7f)) {
                    add(NightLight("moon_window_${if (x < 0) "left" else "right"}", V3(x, 1.9f, front), 1.0f, LampTone.MOON, window = WindowBeam(1.0f, 1.5f, south, MOON)))
                }
                add(NightLight("moon_door", V3(0f, 1.95f, front), 0.7f, LampTone.MOON, window = WindowBeam(1.3f, 1.0f, south, MOON)))
                add(
                    NightLight(
                        "moon_stair_window",
                        V3(SaloonRoomDesign.RIGHT - inset, 3.95f, 1.6f),
                        0.4f,
                        LampTone.MOON,
                        window = WindowBeam(0.9f, 1.3f, V3(-1f, 0f, 0f), MOON_STAIR),
                    )
                )
            }

    /** App light intensity per candela, on the scale the live lights have always used. */
    const val LIVE_PER_CANDELA = 650f

    /**
     * Live reach: the light fades out where its pool has become darkness. Kept a little short of
     * where the inverse square would leave anything visible, so a lamp's glints on the varnished
     * floor and woodwork stay near the lamp instead of streaking across the dark hall.
     */
    fun reach(candela: Float) = 1.3f + 1.1f * sqrt(candela)

    private fun live(
        position: V3,
        candela: Float,
        tone: LampTone = LampTone.FLAME,
        breathes: Boolean = true,
        spot: SpotSpec? = null,
        reach: Float = reach(candela),
    ) = LampSpec(position, candela * LIVE_PER_CANDELA, reach, tone, breathes, spot)

    /** The running lanterns by the band machines' drives: a small flame with a short live reach. */
    const val MACHINE_LANTERN_CANDELA = 0.2f
    const val MACHINE_LANTERN_REACH = 1.1f

    /** The hall lamp over the piano, the room's key light (bake and live). */
    const val KEY_CANDELA = 10f

    /**
     * How much brighter a live light must be than its baked twin for the piano and the machines
     * to match the offline render of the same plan (measured on the emulator against the Blender
     * design preview, 2026-12-09: keys 3.3 times, case 4.5 times darker at equal candela).
     */
    const val LIVE_MATCH = 3.8f


    /**
     * Broad, reflected illumination across the action. The two virtual sources sit on the
     * listener side of the glazing. A short falloff prevents them lighting the rear wall.
     * Narrow spots at the top of the case made a pair of sharp pools on the white keys.
     */
    val CASE_LIGHTS = buildList {
        add(NightLight("piano_cabinet_bass", V3(-0.38f, 1.51f, 0.54f), 1.36f, LampTone.CABINET, 0.19f))
        add(NightLight("piano_cabinet_treble", V3(0.42f, 1.40f, 0.46f), 0.82f, LampTone.NEUTRAL, 0.16f))
        add(NightLight("piano_cabinet_wind", V3(-0.13f, 0.49f, 0.46f), 0.52f, LampTone.CABINET, 0.16f))
        for (side in listOf(-1, 1)) {
            add(NightLight("piano_gear_${if (side < 0) "bass" else "treble"}",
                V3(side * 0.92f, 1.21f, 0.19f), 0.19f, LampTone.CABINET, 0.072f))
        }
    }

    /** The bake carries the broad fill. Concentrate the live glints just in front
     * of each pane so the lamps no longer overlap across the keyboard and both
     * gear towers. The small gain changes compensate for the shorter falloff.
     */
    internal fun liveCase(lamp: NightLight): LampSpec {
        val (inset, reach, gain) = when (lamp.name) {
            "piano_cabinet_bass" -> Triple(0.150f, 0.64f, 1.08f)
            "piano_cabinet_treble" -> Triple(0.130f, 0.58f, 1.05f)
            "piano_cabinet_wind" -> Triple(0.106f, 0.575f, 1.12f)
            else -> Triple(0f, 0.54f, 1.29f)
        }
        return live(lamp.position - V3(0f, 0f, inset), lamp.candela * LIVE_MATCH * gain,
            lamp.tone, breathes = false, reach = reach)
    }

    /** The little chimney lamps on the bar, turned low. */
    const val BAR_LAMP_CANDELA = 0.64f

    /**
     * The sconces: the two beside the piano turned right down so the wall behind it falls away
     * from the lit instrument, those over the drums and the xylophone a little higher, the two
     * on the gallery low.
     */
    private val SCONCE_CANDELA = floatArrayOf(0.23f, 0.23f, 0.38f, 0.10f, 0.10f, 0.34f)

    /** One candle of the candelabra on the piano's lid. */
    const val CANDLE_CANDELA = 0.02f

    /** Candela of the lamp hung inside the doors (bake and live). */
    const val DOOR_LAMP_CANDELA = 0.30f

    /**
     * The card-table lamp's live light. A live light casts no shadow, so at the flame it lit the
     * floor and the stools' rings straight through the tabletop, the brightest spot in the room.
     * It is lifted above the chimney and its reach cut so it ends before the floor: it lights
     * the cards, chips, glasses and the lamp; the baize, the floor and their shadows come from
     * the bake, which has the real lamp with real shadows.
     */
    val CARD_LAMP_LIFT = V3(0f, 0.24f, 0f)
    const val CARD_LAMP_LIVE_CANDELA = 0.6f
    const val CARD_LAMP_REACH = 0.95f

    /**
     * The hall lamp's tin reflector turns it into a downlight: a cone tilted back from straight
     * down onto the roll and keys, which also throws the candles' and the orrery's shadows across
     * the piano and keeps the light off the gallery.
     */
    val LANTERN_SPOT = SpotSpec(pitchDegrees = -58f, innerDegrees = 16f, outerDegrees = 36f)

    // The moving instrument needs a wider pool than the baked spill on the floor.
    val PERFORMANCE_LANTERN = NightLight(
        "piano_lamp", LANTERN_FLAME, 7.4f, LampTone.CABINET, 0.14f,
        spot = LANTERN_SPOT.copy(innerDegrees = 36f, outerDegrees = 60f, castsShadow = false),
    )
    const val MACHINE_LIVE_CANDELA = MACHINE_LANTERN_CANDELA * 1.35f

    /**
     * The live lights: the same plan with nearby flames merged, so the moving parts and props are
     * lit like the baked room around them without the cost of every flame.
     */
    val LIVE: List<LampSpec>
        get() =
            buildList {
                add(live(PERFORMANCE_LANTERN.position, PERFORMANCE_LANTERN.candela * LIVE_MATCH, PERFORMANCE_LANTERN.tone, spot = PERFORMANCE_LANTERN.spot))
                // The room panorama supplies ambient fill. Local lamps add the highlights
                // that travel across the beaters, pipe rims and the moving gear teeth.
                for (spill in BAND_SPILL) {
                    add(live(spill.position, spill.candela * LIVE_MATCH * 1.32f, spill.tone, breathes = false, reach = 1.55f))
                }
                for (light in APRON_LIGHTS) {
                    // Keep a little bounce at floor level without overpowering the recesses.
                    val onLid = light.name == "orrery_bounce"
                    val gain = LIVE_MATCH * if (onLid) 1.07f else 2.24f * 1.48f
                    add(live(reflectionPosition(light), light.candela * gain, light.tone,
                        breathes = false, reach = if (onLid) 0.57f else 1.16f))
                }
                add(live(flameOf(cardTableLamp) + CARD_LAMP_LIFT, CARD_LAMP_LIVE_CANDELA, reach = CARD_LAMP_REACH))
            }

    /** The three lamps inside the piano: upper action, wind chest, and the strip under the spoolbox. */
    private val CABINET_CANDELA = floatArrayOf(0.2f, 0.35f, 0.12f)
}
