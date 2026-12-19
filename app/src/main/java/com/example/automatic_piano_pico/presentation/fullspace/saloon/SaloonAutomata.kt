package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.FixtureBake
import com.example.automatic_piano_pico.presentation.fullspace.saloon.bake.SaloonProbe
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Geometry of the room's machines (static parts merge into the room meshes; moving parts are
 * built at their pivots). All of them are real machines of the period:
 *
 * - a **regulator clock**: walnut case, glass door, dial and a long brass-bobbed pendulum;
 * - **belt-driven ceiling fans** on a **line shaft** across the hall, driven by a wall-mounted
 *   motor through a flat belt;
 * - a **clockwork orrery** on the piano lid, with independently driven concentric shafts;
 * - **glasses** of whiskey on the bar and the card table.
 */
object SaloonAutomataDesign {
    // Regulator clock.
    const val CLOCK_WIDTH = 0.42f
    const val CLOCK_HEIGHT = 1.15f
    const val CLOCK_DEPTH = 0.11f
    // Leave the pendulum behind the movement and both hand pivots inside the glazed door.
    val DIAL_CENTER = SaloonRoomDesign.CLOCK + V3(0f, 0.36f, CLOCK_DEPTH / 2f - 0.022f)
    const val DIAL_RADIUS = 0.15f
    val PENDULUM_PIVOT = SaloonRoomDesign.CLOCK + V3(0f, 0.2f, 0.0f)
    const val PENDULUM_LENGTH = 0.52f
    const val PENDULUM_SWING_DEGREES = 8f

    // Line shaft and fans.
    const val SHAFT_RADIUS = 0.022f
    const val SHAFT_PULLEY_RADIUS = 0.15f
    const val FAN_PULLEY_RADIUS = 0.1f
    const val DRIVE_PULLEY_RADIUS = 0.2f
    const val MOTOR_PULLEY_RADIUS = 0.07f
    val DRIVE_X = SaloonRoomDesign.SHAFT_X0 + 0.18f
    val MOTOR_AXIS = V3(SaloonRoomDesign.LEFT + 0.25f, 4.2f, SaloonRoomDesign.SHAFT_Z)
    const val FAN_BLADE_RADIUS = 0.64f
    val FAN_PULLEY_Y = SaloonRoomDesign.FAN_HUB_Y + 0.22f

    fun buildStatic(meshes: MeshSet) {
        buildClock(meshes)
        buildLineShaftFrame(meshes)
        OrreryDesign.buildStatic(meshes)
        buildLampFixtures(meshes)
    }

    /** Flames of the chandelier's five burners. */
    private val CHANDELIER_FLAMES: List<V3> =
        (0 until SaloonRoomDesign.CHANDELIER_BURNERS).map { k ->
            val a = 2f * PI.toFloat() * k / SaloonRoomDesign.CHANDELIER_BURNERS
            SaloonRoomDesign.CHANDELIER + V3(SaloonRoomDesign.CHANDELIER_RADIUS * cos(a), 0f, SaloonRoomDesign.CHANDELIER_RADIUS * sin(a))
        }

    /**
     * Where every room flame burns, in stage space: the sconces, the chandelier's burners, the
     * lamp inside the doors and, last, the piano's hall lamp.
     */
    val ROOM_FLAMES: List<V3> =
        SaloonRoomDesign.SCONCES.map { it + SaloonRoomDesign.SCONCE_FLAME } + CHANDELIER_FLAMES + SaloonLightPlan.DOOR_LAMP_FLAME + SaloonLightPlan.LANTERN_FLAME

    /** Flames burning in a standard font and chimney ([font], [chimney]): all but the hall lamp. */
    private val STANDARD_LAMPS: List<V3>
        get() = ROOM_FLAMES.dropLast(1)

    /** Radius of a standard lamp's font and chimney, for anything that must stay clear of them. */
    const val LAMP_FONT_RADIUS = 0.05f
    const val LAMP_CHIMNEY_RADIUS = 0.036f

    /**
     * Oil fonts and burners are unwrapped with the brass fittings. Their chimneys
     * remain a separate translucent mesh.
     */
    fun lampFonts(): MeshBuilder =
        MeshBuilder(0.35f).apply {
            for (f in STANDARD_LAMPS) font(this, f)
            // The hall lamp's slim font, so its shadow under the lamp stays narrow.
            lathe(SaloonLightPlan.LANTERN_FLAME + V3(0f, -0.11f, 0f), listOf(0.012f to 0f, 0.028f to 0.025f, 0.032f to 0.05f, 0.024f to 0.08f, 0.016f to 0.095f, 0.019f to 0.108f), 32)
        }

    /** Every code-built lamp's glass chimney, drawn as glass lit by its own flame. */
    fun lampChimneys(): MeshBuilder =
        MeshBuilder().apply {
            for (f in STANDARD_LAMPS) chimney(this, f)
            lathe(
                SaloonLightPlan.LANTERN_FLAME + V3(0f, -0.004f, 0f),
                listOf(0.019f to 0f, 0.03f to 0.03f, 0.031f to 0.06f, 0.02f to 0.1f, 0.016f to 0.16f, 0.018f to 0.17f),
                32,
                capBottom = false,
                capTop = false,
            )
        }

    /**
     * Brass oil-lamp sconces (wall plate, swan-neck arm), the hall chandelier (column from the
     * ceiling, five arms) and the lamp hung inside the doors. Fonts and chimneys are their own
     * meshes ([lampFonts], [lampChimneys]); flames are moving parts.
     */
    private fun buildLampFixtures(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        for (s in SaloonRoomDesign.SCONCES) {
            val wall = V3(s.x, s.y, s.z + 0.02f)
            val face = Rot3.aboutX(90f)
            brass.lathe(wall, listOf(0.052f to 0f, 0.055f to 0.006f, 0.048f to 0.01f, 0.042f to 0.008f,
                0.03f to 0.016f, 0.012f to 0.02f), 20, face, capBottom = false)
            for (side in listOf(-1f, 1f)) {
                meshes.of(SaloonMaterial.IRON).lathe(wall + V3(side * 0.033f, 0f, 0.012f),
                    listOf(0.005f to 0f, 0.005f to 0.005f, 0.003f to 0.006f), 8, face)
            }
            val flame = s + SaloonRoomDesign.SCONCE_FLAME
            // Cast swan neck, separate drip pan and spun reflector with a rolled rim.
            val arm = listOf(0.016f to 0f, 0.046f to -0.017f, 0.084f to -0.023f, 0.119f to -0.012f,
                0.136f to 0.009f, 0.14f to 0.039f).map { (z, y) -> wall + V3(0f, y, z) }
            for ((a, b) in arm.zipWithNext()) PlayerPianoMechanism.tube(brass, a, b, 0.007f, 8)
            brass.lathe(flame, listOf(0.009f to -0.143f, 0.016f to -0.14f, 0.018f to -0.128f,
                0.043f to -0.12f, 0.046f to -0.114f, 0.041f to -0.113f, 0.026f to -0.12f), 18)
            val dish = wall + V3(0f, 0.2f, 0.006f)
            brass.lathe(dish, listOf(0.029f to 0f, 0.056f to 0.004f, 0.087f to 0.017f,
                0.091f to 0.022f, 0.091f to 0.026f, 0.086f to 0.027f, 0.082f to 0.02f,
                0.056f to 0.01f, 0.034f to 0.006f, 0.024f to 0.009f), 28, face)
            PlayerPianoMechanism.tube(brass, wall + V3(0f, 0.01f, 0.012f), dish + V3(0f, -0.046f, 0.006f), 0.005f, 8)
        }
        val c = SaloonRoomDesign.CHANDELIER
        val ceiling = SaloonRoomDesign.CEILING
        brass.lathe(V3(c.x, ceiling - 0.04f, c.z), listOf(0.09f to 0f, 0.09f to 0.04f), 24)
        brass.lathe(V3(c.x, c.y - 0.2f, c.z), listOf(0f to 0f, 0.035f to 0.04f, 0.05f to 0.1f, 0.03f to 0.16f, 0.018f to 0.2f, 0.012f to ceiling - c.y + 0.16f), 20)
        brass.lathe(V3(c.x, c.y + 0.32f, c.z), listOf(0.03f to 0f, 0.05f to 0.03f, 0.03f to 0.06f), 32)
        for (k in 0 until SaloonRoomDesign.CHANDELIER_BURNERS) {
            val a = 2f * PI.toFloat() * k / SaloonRoomDesign.CHANDELIER_BURNERS
            val dir = V3(cos(a), 0f, sin(a))
            val burner = CHANDELIER_FLAMES[k]
            val arm = listOf(0.036f to -0.102f, 0.112f to -0.117f, 0.187f to -0.174f, 0.268f to -0.207f,
                0.33f to -0.211f, 0.383f to -0.195f, 0.414f to -0.168f, SaloonRoomDesign.CHANDELIER_RADIUS to -0.133f)
                .map { (r, y) -> c + dir * r + V3(0f, y, 0f) }
            for ((a0, a1) in arm.zipWithNext()) PlayerPianoMechanism.tube(brass, a0, a1, 0.009f, 8)
            PlayerPianoMechanism.tube(brass, c + V3(0f, 0.35f, 0f), arm[4], 0.003f, 6)
            brass.lathe(burner, listOf(0.01f to -0.148f, 0.023f to -0.135f, 0.029f to -0.126f,
                0.065f to -0.12f, 0.069f to -0.11f, 0.06f to -0.109f, 0.028f to -0.12f), 16)
        }
        buildHallLamp(meshes)
        buildDoorLamp(meshes)
    }

    /** Open oval links alternate by a quarter turn. Match the span so the last one meets the bell. */
    private fun chain(iron: MeshBuilder, top: Float, bottom: V3) {
        val span = top - bottom.y
        val links = (span / 0.04f).toInt().coerceAtLeast(1)
        val pitch = span / links
        val link = MeshBuilder(iron.tileU)
        fun point(i: Int): V3 {
            val a = i * PI.toFloat() / 5f
            return V3(0.009f * sin(a), (pitch * 0.5f + 0.002f) * cos(a), 0f)
        }
        for (i in 0 until 10) PlayerPianoMechanism.tube(link, point(i), point(i + 1), 0.0023f, 4)
        for (i in 0 until links) {
            iron.appendTransformed(link, Rot3.aboutY(25f + (i % 2) * 90f), V3.ZERO, bottom + V3(0f, (i + 0.5f) * pitch, 0f))
        }
    }

    /**
     * The lamp inside the batwing doors: hung on a long chain from a ceiling rose, a smoke bell
     * over the chimney and three straps down to the font.
     */
    private fun buildDoorLamp(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val iron = meshes.of(SaloonMaterial.IRON)
        val flame = SaloonLightPlan.DOOR_LAMP_FLAME
        val ceiling = SaloonRoomDesign.CEILING
        brass.lathe(V3(flame.x, ceiling - 0.035f, flame.z), listOf(0.07f to 0f, 0.065f to 0.02f, 0.05f to 0.035f), 20)
        chain(iron, ceiling - 0.035f, flame + V3(0f, 0.31f, 0f))
        brass.lathe(V3(flame.x, flame.y + 0.24f, flame.z), listOf(0.05f to 0f, 0.055f to 0.02f, 0.04f to 0.05f, 0.012f to 0.07f), 18, capBottom = false)
        for (s in 0 until 3) {
            val a = s * 2f * PI.toFloat() / 3f + 0.5f
            val out = V3(cos(a), 0f, sin(a))
            PlayerPianoMechanism.tube(brass, flame + V3(0f, 0.24f, 0f) + out * 0.045f, flame + V3(0f, -0.09f, 0f) + out * 0.045f, 0.004f, 6)
        }
    }

    /** The lamp inside the doors, for anything that must stay clear of it: (min, max). */
    val DOOR_LAMP_BOUNDS: Pair<V3, V3>
        get() = SaloonLightPlan.DOOR_LAMP_FLAME.let { f -> V3(f.x - 0.075f, f.y - 0.13f, f.z - 0.075f) to V3(f.x + 0.075f, f.y + 0.32f, f.z + 0.075f) }

    /**
     * The piano's hall lamp: hung on a chain from the gallery beam, a font and chimney under a wide
     * painted-tin reflector that keeps the light off the gallery and throws it down over the
     * keyboard, with a brass smoke bell above.
     */
    private fun buildHallLamp(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val iron = meshes.of(SaloonMaterial.IRON)
        val flame = SaloonLightPlan.LANTERN_FLAME
        // An iron bracket from under the beam out to the hook.
        val beamBottom = SaloonRoomDesign.GALLERY_Y - SaloonRoomDesign.GALLERY_THICKNESS
        val beamFront = SaloonRoomDesign.GALLERY_FRONT_Z
        val hook = beamBottom - 0.07f
        iron.roundedBox(V3(flame.x, beamBottom - 0.01f, (beamFront - 0.06f + flame.z) / 2f), V3(0.03f, 0.012f, flame.z - beamFront + 0.1f), 0.003f)
        iron.roundedBox(V3(flame.x, beamBottom - 0.04f, flame.z), V3(0.03f, 0.07f, 0.012f), 0.003f)
        chain(iron, hook, flame + V3(0f, 0.31f, 0f))
        // Smoke bell and the reflector: a shallow cone, wide enough to shade the gallery soffit.
        brass.lathe(flame, listOf(0.052f to 0.24f, 0.056f to 0.246f, 0.054f to 0.26f,
            0.039f to 0.285f, 0.016f to 0.298f, 0.012f to 0.31f), 24, capBottom = false)
        iron.lathe(
            V3(flame.x, flame.y + 0.12f, flame.z),
            listOf(0.2f to 0f, 0.205f to 0.004f, 0.16f to 0.04f, 0.07f to 0.11f, 0.03f to 0.125f),
            32,
            capBottom = false,
            capTop = false,
        )
        // Rolled edge and crimped seams on the reflector. The suspension straps meet a cradle
        // around the base of the oil reservoir.
        brass.lathe(flame, listOf(0.197f to 0.121f, 0.201f to 0.116f, 0.207f to 0.118f,
            0.208f to 0.123f, 0.203f to 0.127f), 32, capBottom = false, capTop = false)
        for (k in 0 until 8) {
            val dir = Rot3.aboutY(k * 45f).apply(V3(0f, 0f, 1f))
            val rim = flame + dir * 0.204f + V3(0f, 0.122f, 0f)
            val neck = flame + dir * 0.07f + V3(0f, 0.23f, 0f)
            PlayerPianoMechanism.tube(iron, rim, neck, 0.003f, 6)
        }
        brass.lathe(flame, listOf(0.022f to -0.093f, 0.034f to -0.091f, 0.036f to -0.084f,
            0.03f to -0.08f, 0.026f to -0.082f), 18, capBottom = false, capTop = false)
        for (s in 0 until 3) {
            val a = s * 2f * PI.toFloat() / 3f
            val out = V3(cos(a), 0f, sin(a))
            PlayerPianoMechanism.tube(brass, flame + V3(0f, 0.246f, 0f) + out * 0.052f, flame + V3(0f, -0.09f, 0f) + out * 0.032f, 0.004f, 6)
        }
        // Its font and chimney are in [lampFonts] and [lampChimneys].
    }

    /** An oil font and burner collar under a flame at [flame]. */
    private fun font(
        brass: MeshBuilder,
        flame: V3,
    ) {
        // A squat oil font on a foot, a shoulder up to the burner, the burner's gallery that holds
        // the chimney, and the wick tube: the outline of a kerosene lamp rather than a plain pot.
        brass.lathe(
            flame + V3(0f, -0.12f, 0f),
            listOf(
                0.016f to 0f, 0.03f to 0.004f, 0.022f to 0.012f, 0.04f to 0.024f, LAMP_FONT_RADIUS to 0.042f, 0.047f to 0.058f, 0.032f to 0.072f,
                0.018f to 0.08f, 0.018f to 0.088f, 0.03f to 0.092f, 0.031f to 0.104f, 0.025f to 0.108f, 0.012f to 0.112f, 0.009f to 0.122f,
            ),
            32,
        )
        // The wick's thumbwheel on a short stem.
        PlayerPianoMechanism.tube(brass, flame + V3(0.017f, -0.036f, 0f), flame + V3(0.05f, -0.036f, 0f), 0.0025f, 8)
        brass.lathe(flame + V3(0.05f, -0.036f, 0f), listOf(0.011f to 0f, 0.011f to 0.004f), 16, Rot3.aboutZ(-90f))
    }

    /** The glass chimney round a flame at [flame]. */
    private fun chimney(
        glass: MeshBuilder,
        flame: V3,
    ) {
        glass.lathe(
            flame + V3(0f, -0.005f, 0f),
            listOf(0.022f to 0f, 0.034f to 0.03f, LAMP_CHIMNEY_RADIUS to 0.06f, 0.022f to 0.1f, 0.018f to 0.17f, 0.02f to 0.18f),
            32,
            capBottom = false,
            capTop = false,
        )
    }

    private fun buildClock(meshes: MeshSet) {
        val walnut = meshes.of(SaloonMaterial.WALNUT)
        val trim = meshes.of(SaloonMaterial.EBONY_TRIM)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val ivory = meshes.of(SaloonMaterial.IVORY)
        val glass = meshes.of(SaloonMaterial.GLASS)
        val c = SaloonRoomDesign.CLOCK
        val back = c.z - CLOCK_DEPTH / 2f
        // Back board, sides, crest and the drop below.
        walnut.roundedBox(V3(c.x, c.y, back + 0.008f), V3(CLOCK_WIDTH, CLOCK_HEIGHT, 0.016f), 0.004f, grain = GrainAxis.Y)
        for (side in listOf(-1f, 1f)) {
            walnut.roundedBox(V3(c.x + side * (CLOCK_WIDTH / 2f - 0.02f), c.y, c.z), V3(0.04f, CLOCK_HEIGHT, CLOCK_DEPTH), 0.006f, grain = GrainAxis.Y)
            walnut.lathe(V3(c.x + side * (CLOCK_WIDTH / 2f - 0.02f), c.y + CLOCK_HEIGHT / 2f, c.z), listOf(0.02f to 0f, 0.02f to 0.03f, 0.012f to 0.05f, 0.016f to 0.07f, 0f to 0.09f), 14)
        }
        walnut.roundedBox(V3(c.x, c.y + CLOCK_HEIGHT / 2f - 0.03f, c.z), V3(CLOCK_WIDTH, 0.06f, CLOCK_DEPTH + 0.02f), 0.008f)
        walnut.roundedBox(V3(c.x, c.y + CLOCK_HEIGHT / 2f + 0.04f, c.z), V3(CLOCK_WIDTH * 0.7f, 0.08f, CLOCK_DEPTH * 0.7f), 0.01f)
        walnut.roundedBox(V3(c.x, c.y - CLOCK_HEIGHT / 2f + 0.04f, c.z), V3(CLOCK_WIDTH + 0.02f, 0.08f, CLOCK_DEPTH + 0.02f), 0.01f)
        walnut.lathe(V3(c.x, c.y - CLOCK_HEIGHT / 2f - 0.1f, c.z), listOf(0f to 0f, 0.02f to 0.03f, 0.035f to 0.07f, 0.03f to 0.1f), 14)
        val face = Rot3.aboutX(90f)
        val front = c.z + CLOCK_DEPTH / 2f
        // Stepped cornice, reeded door stiles, two hinge knuckles and a catch.
        for (side in listOf(-1f, 1f)) {
            val band = V3(c.x, c.y + side * 0.532f, c.z)
            trim.roundedBox(band, V3(0.452f, 0.028f, 0.143f), 0.005f, steps = 1)
            val x = c.x + side * 0.19f
            walnut.lathe(V3(x, c.y - 0.437f, front), listOf(
                0.015f to 0f, 0.015f to 0.028f, 0.009f to 0.045f, 0.013f to 0.081f,
                0.009f to 0.802f, 0.016f to 0.836f, 0.015f to 0.872f), 12)
            brass.lathe(V3(c.x - 0.208f, c.y + side * 0.331f, front),
                listOf(0.005f to -0.035f, 0.008f to -0.029f, 0.007f to 0.029f, 0.005f to 0.035f), 10)
        }
        brass.lathe(V3(c.x + 0.191f, c.y - 0.062f, front + 0.009f),
            listOf(0.013f to 0f, 0.013f to 0.006f, 0.007f to 0.009f, 0.011f to 0.019f, 0.008f to 0.024f), 12, face)
        val crest = V3(c.x, c.y + 0.604f, c.z + 0.038f)
        trim.moulding(crest, 0.271f, 0.056f, listOf(0f to 0f, 0.006f to 0.008f, 0.012f to 0f))
        brass.lathe(crest, listOf(0.022f to 0f, 0.018f to 0.008f, 0.012f to 0.005f, 0.006f to 0.012f), 12, face)
        // Dial: brass bezel, ivory face, hour marks.
        val d = DIAL_CENTER
        // An open ring: closed with a cap it covered the dial (both faces in the same plane) and
        // the clock showed a black face.
        brass.lathe(d + V3(0f, 0f, -0.02f), listOf(DIAL_RADIUS + 0.02f to 0f, DIAL_RADIUS + 0.02f to 0.02f, DIAL_RADIUS + 0.005f to 0.026f, DIAL_RADIUS to 0.02f), 40, Rot3.aboutX(90f), capBottom = false, capTop = false)
        ivory.lathe(d + V3(0f, 0f, -0.016f), listOf(DIAL_RADIUS to 0f, DIAL_RADIUS to 0.016f), 40, Rot3.aboutX(90f))
        chapterRing(trim, brass)
        // Pendulum window and the glass door over the whole front.
        trim.roundedBox(V3(c.x, c.y - 0.15f, back + 0.018f), V3(CLOCK_WIDTH - 0.1f, 0.62f, 0.004f), 0f)
        trim.moulding(V3(c.x, c.y - 0.163f, front - 0.001f), 0.355f, 0.641f,
            listOf(0f to -0.007f, 0.006f to 0.009f, 0.014f to 0.012f, 0.024f to 0f, 0.024f to -0.006f))
        glass.roundedBox(V3(c.x, c.y, front - 0.004f), V3(CLOCK_WIDTH - 0.08f, CLOCK_HEIGHT - 0.12f, 0.004f))
        // The brass beat scale follows the bob's true arc behind the glass.
        val pivot = PENDULUM_PIVOT.copy(z = back + 0.021f)
        brass.roundedBox(pivot + V3(0f, -0.617f, 0f), V3(0.212f, 0.04f, 0.004f))
        for (i in -8..8) {
            val turn = Rot3.aboutZ(i.toFloat())
            trim.roundedBox(pivot + turn.apply(V3(0f, -0.618f, 0.0025f)),
                V3(0.002f, if (i % 4 == 0) 0.02f else 0.011f, 0.001f), rotation = turn)
        }
    }

    /** Printed minute track and Roman hours, including the traditional four-stroke clock IIII. */
    private fun chapterRing(ink: MeshBuilder, brass: MeshBuilder) {
        val dial = DIAL_CENTER
        val face = Rot3.aboutX(90f)
        for (radius in listOf(0.089f, 0.131f, 0.146f)) {
            ink.lathe(dial, listOf(radius + 0.0014f to 0.00055f, radius to 0.00055f), 56, face,
                capBottom = false, capTop = false)
        }
        for (i in 0 until 60) {
            val rot = Rot3.aboutZ(-6f * i)
            val major = i % 5 == 0
            ink.roundedBox(dial + rot.apply(V3(0f, 0.139f, 0.0005f)),
                V3(if (major) 0.004f else 0.0016f, if (major) 0.013f else 0.007f, 0.0008f), rotation = rot)
        }
        val hours = listOf("XII", "I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI")
        for ((i, hour) in hours.withIndex()) {
            val rot = Rot3.aboutZ(-30f * i)
            fun width(letter: Char) = if (letter == 'I') 0.01f else 0.017f
            var left = -0.5f * hour.fold(0f) { sum, ch -> sum + width(ch) }
            for (ch in hour) {
                val x = left + width(ch) * 0.5f
                fun stroke(bottom: Float, top: Float, half: Float, z: Float) {
                    fun p(dx: Float, y: Float) = dial + rot.apply(V3(x + dx, y, z))
                    ink.quad(p(bottom - half, 0.096f), p(bottom + half, 0.096f),
                        p(top + half, 0.126f), p(top - half, 0.126f))
                }
                if (ch == 'I') stroke(0f, 0f, 0.0022f, 0.0008f)
                else {
                    val offset = if (ch == 'X') 0.0055f else 0f
                    stroke(offset, -0.0055f, 0.0022f, 0.0008f)
                    stroke(-offset, 0.0055f, 0.0013f, 0.0011f)
                }
                left += width(ch)
            }
        }
        for (side in listOf(-1f, 1f)) {
            val hole = dial + V3(side * 0.047f, -0.028f, 0f)
            brass.lathe(hole, listOf(0.01f to 0f, 0.009f to 0.0017f, 0.006f to 0.0016f), 14, face,
                capBottom = false, capTop = false)
            ink.lathe(hole, listOf(0.0063f to 0f, 0.0063f to 0.0009f), 14, face, capBottom = false)
            brass.roundedBox(hole + V3(0f, 0f, 0.0012f), V3(0.004f, 0.004f, 0.0008f))
        }
    }

    /** Hangers from the ceiling, the drive motor and its wall bracket, the fans' down-rods. */
    private fun buildLineShaftFrame(meshes: MeshSet) {
        val iron = meshes.of(SaloonMaterial.IRON)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val belt = meshes.of(SaloonMaterial.BELT_LEATHER)
        val y = SaloonRoomDesign.SHAFT_Y
        val z = SaloonRoomDesign.SHAFT_Z
        val ceiling = SaloonRoomDesign.CEILING
        for (x in listOf(-3.5f, -0.6f, 0.6f, 2.9f)) {
            for (dz in listOf(-0.06f, 0.06f)) iron.roundedBox(V3(x, (y + ceiling) / 2f, z + dz), V3(0.03f, ceiling - y + 0.04f, 0.015f), 0.004f)
            iron.lathe(V3(x - 0.04f, y, z), listOf(0.04f to 0f, 0.04f to 0.08f), 16, Rot3.aboutZ(-90f))
        }
        // Wall-mounted motor on a bracket, under the drive pulley.
        val m = MOTOR_AXIS
        iron.roundedBox(V3(SaloonRoomDesign.LEFT + 0.2f, m.y - 0.2f, m.z), V3(0.4f, 0.04f, 0.36f), 0.008f)
        for (dz in listOf(-0.15f, 0.15f)) {
            iron.roundedBox(V3(SaloonRoomDesign.LEFT + 0.12f, m.y - 0.33f, m.z + dz), V3(0.03f, 0.26f, 0.03f), 0.006f, rotation = Rot3.aboutZ(35f))
        }
        iron.lathe(V3(SaloonRoomDesign.LEFT + 0.04f, m.y, m.z), listOf(0.16f to 0f, 0.17f to 0.03f, 0.17f to 0.3f, 0.16f to 0.33f), 28, Rot3.aboutZ(-90f))
        for (k in 0..2) brass.lathe(V3(SaloonRoomDesign.LEFT + 0.08f + k * 0.1f, m.y, m.z), listOf(0.175f to 0f, 0.175f to 0.012f), 28, Rot3.aboutZ(-90f))
        iron.roundedBox(V3(SaloonRoomDesign.LEFT + 0.2f, m.y - 0.17f, m.z), V3(0.3f, 0.04f, 0.3f), 0.008f)
        // Flat belt from the motor pulley up to the drive pulley.
        beltRibbon(belt, DRIVE_X, BeltLoop(P2(m.y, m.z), MOTOR_PULLEY_RADIUS + 0.004f, P2(y, z), DRIVE_PULLEY_RADIUS + 0.004f), 0.07f)
        // Each fan hangs from its own down-rod; a quarter-twist belt runs up to the shaft.
        for (x in SaloonRoomDesign.FAN_X) {
            iron.lathe(V3(x, FAN_PULLEY_Y + 0.04f, z), listOf(0.012f to 0f, 0.012f to ceiling - FAN_PULLEY_Y - 0.04f), 10)
            brass.lathe(V3(x, ceiling - 0.03f, z), listOf(0.07f to 0f, 0.07f to 0.03f), 20)
            iron.lathe(V3(x, FAN_PULLEY_Y - 0.1f, z), listOf(0.05f to 0f, 0.07f to 0.03f, 0.07f to 0.07f, 0.04f to 0.1f), 20)
            for (side in listOf(-1f, 1f)) {
                val top = V3(x + side * 0.02f, y, z + side * SHAFT_PULLEY_RADIUS)
                val bottom = V3(x + side * FAN_PULLEY_RADIUS, FAN_PULLEY_Y, z)
                belt.quad(top + V3(-0.03f, 0f, 0f), top + V3(0.03f, 0f, 0f), bottom + V3(0f, 0f, 0.03f), bottom + V3(0f, 0f, -0.03f))
            }
        }
    }

    /** A flat belt following [loop] in the YZ plane at [x], [width] wide. */
    private fun beltRibbon(
        b: MeshBuilder,
        x: Float,
        loop: BeltLoop,
        width: Float,
    ) {
        val steps = 64
        var prev = loop.at(0f).first
        for (i in 1..steps) {
            val p = loop.at(loop.length * i / steps).first
            b.quad(V3(x - width / 2f, prev.u, prev.v), V3(x + width / 2f, prev.u, prev.v), V3(x + width / 2f, p.u, p.v), V3(x - width / 2f, p.u, p.v))
            prev = p
        }
    }

    // ---- Moving parts ------------------------------------------------------------------------

    fun pendulum(): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(V3(0f, -PENDULUM_LENGTH / 2f, 0f), V3(0.008f, PENDULUM_LENGTH, 0.003f), 0.001f)
            lathe(V3(0f, -PENDULUM_LENGTH, -0.008f), listOf(
                0.065f to 0f, 0.07f to 0.004f, 0.069f to 0.012f, 0.061f to 0.016f,
                0.057f to 0.013f, 0.052f to 0.016f, 0.014f to 0.022f, 0.01f to 0.025f,
            ), 32, Rot3.aboutX(90f))
            lathe(V3(0f, -PENDULUM_LENGTH - 0.092f, 0f),
                listOf(0.003f to 0f, 0.004f to 0.009f, 0.012f to 0.01f, 0.012f to 0.018f, 0.005f to 0.02f, 0.005f to 0.029f), 12)
        }

    fun clockHand(
        length: Float,
        width: Float,
    ): MeshBuilder =
        MeshBuilder().apply {
            roundedBox(V3(0f, length * 0.225f, 0f), V3(width * 0.65f, length * 0.77f, 0.0016f))
            lathe(V3(0f, length * 0.675f, -0.0008f),
                listOf(width * 1.18f to 0f, width * 1.37f to 0.0008f, width * 1.18f to 0.0016f,
                    width * 0.71f to 0.0016f, width * 0.71f to 0f, width * 1.18f to 0f),
                14, Rot3.aboutX(90f), capBottom = false, capTop = false)
            tri(V3(-width * 0.68f, length * 0.737f, 0f), V3(width * 0.68f, length * 0.737f, 0f), V3(0f, length, 0f))
            lathe(V3(0f, 0f, -0.001f), listOf(0.008f to 0f, 0.008f to 0.004f), 12, Rot3.aboutX(90f))
        }

    /** Shaft with its fan pulleys and drive pulley, turning about X (positioned at x = 0). */
    fun lineShaft(): MeshBuilder =
        MeshBuilder().apply {
            val x0 = SaloonRoomDesign.SHAFT_X0
            val x1 = SaloonRoomDesign.SHAFT_X1
            lathe(V3(x0, 0f, 0f), listOf(SHAFT_RADIUS to 0f, SHAFT_RADIUS to x1 - x0), 14, Rot3.aboutZ(-90f))
            for (x in SaloonRoomDesign.FAN_X) pulley(this, x, SHAFT_PULLEY_RADIUS, 0.07f)
            pulley(this, DRIVE_X, DRIVE_PULLEY_RADIUS, 0.08f)
            for (x in listOf(-3.5f, -0.6f, 0.6f, 2.9f)) lathe(V3(x - 0.05f, 0f, 0f), listOf(0.035f to 0f, 0.035f to 0.012f), 12, Rot3.aboutZ(-90f))
        }

    /** A spoked wooden-rimmed pulley on the X axis at [x]. */
    private fun pulley(
        b: MeshBuilder,
        x: Float,
        radius: Float,
        width: Float,
    ) {
        b.lathe(V3(x - width / 2f, 0f, 0f), listOf(radius - 0.02f to 0f, radius to 0.005f, radius to width - 0.005f, radius - 0.02f to width), 36, Rot3.aboutZ(-90f), capBottom = false, capTop = false)
        b.lathe(V3(x - width / 2f, 0f, 0f), listOf(0.04f to 0f, 0.04f to width), 16, Rot3.aboutZ(-90f))
        for (k in 0 until 6) {
            val r = Rot3.aboutX(60f * k)
            b.roundedBox(V3(x, 0f, 0f) + r.apply(V3(0f, radius / 2f, 0f)), V3(0.018f, radius - 0.04f, 0.014f), 0.004f, rotation = r)
        }
    }

    /** Four wooden paddle blades on a brass hub with the fan's pulley above, turning about Y. */
    fun fanRotor(): MeshBuilder =
        MeshBuilder().apply {
            lathe(V3(0f, -0.04f, 0f), listOf(0.06f to 0f, 0.075f to 0.02f, 0.06f to 0.06f, 0.03f to 0.08f), 20)
            lathe(V3(0f, FAN_PULLEY_Y - SaloonRoomDesign.FAN_HUB_Y - 0.03f, 0f), listOf(FAN_PULLEY_RADIUS - 0.012f to 0f, FAN_PULLEY_RADIUS to 0.008f, FAN_PULLEY_RADIUS to 0.052f, FAN_PULLEY_RADIUS - 0.012f to 0.06f), 28)
            lathe(V3(0f, 0f, 0f), listOf(0.012f to 0f, 0.012f to FAN_PULLEY_Y - SaloonRoomDesign.FAN_HUB_Y), 8)
        }

    fun fanBlades(): MeshBuilder =
        MeshBuilder(0.6f).apply {
            for (k in 0 until 4) {
                val r = Rot3.aboutY(90f * k)
                // Paddle pitched 12° on a brass iron arm.
                roundedBox(r.apply(V3(0f, -0.005f, FAN_BLADE_RADIUS * 0.6f)), V3(0.13f, 0.012f, FAN_BLADE_RADIUS * 0.78f), 0.006f, rotation = r * Rot3.aboutZ(12f), grain = GrainAxis.Z)
            }
        }

    fun fanArms(): MeshBuilder =
        MeshBuilder().apply {
            for (k in 0 until 4) {
                val r = Rot3.aboutY(90f * k)
                roundedBox(r.apply(V3(0f, 0.004f, 0.16f)), V3(0.025f, 0.008f, 0.26f), 0.003f, rotation = r)
            }
        }

    /** The motor's armature pulley, turning about X. */
    fun motorPulley(): MeshBuilder =
        MeshBuilder().apply {
            lathe(V3(-0.04f, 0f, 0f), listOf(MOTOR_PULLEY_RADIUS to 0f, MOTOR_PULLEY_RADIUS to 0.08f), 24, Rot3.aboutZ(-90f))
            for (k in 0 until 4) {
                val r = Rot3.aboutX(45f * k)
                roundedBox(V3(0.041f, 0f, 0f), V3(0.004f, MOTOR_PULLEY_RADIUS * 1.6f, 0.01f), 0.002f, rotation = r)
            }
        }

    /** A cut-glass tumbler, open at the top. */
    fun tumbler(): MeshBuilder =
        MeshBuilder().apply {
            // The rolled lip and bevel at the base catch small reflections at seated eye height.
            lathe(V3.ZERO, listOf(
                0f to 0f, 0.029f to 0f, 0.0315f to 0.002f, 0.032f to 0.008f,
                0.036f to 0.084f, 0.0354f to 0.085f, 0.0345f to 0.085f,
                0.034f to 0.084f, 0.03f to 0.01f, 0f to 0.01f,
            ), 20, capBottom = false, capTop = false)
        }

    fun whiskey(): MeshBuilder =
        MeshBuilder().apply {
            // Leave room for the glass wall and the meniscus just inside it.
            lathe(V3(0f, 0.011f, 0f), listOf(
                0.029f to 0f, 0.0313f to 0.031f, 0.029f to 0.030f,
            ), 20)
        }
}

/** CPU-side meshes of the room's machines. */
class PreparedAutomata(
    val pendulum: PreparedMesh,
    val minuteHand: PreparedMesh,
    val hourHand: PreparedMesh,
    val lineShaft: PreparedMesh,
    val fanRotor: PreparedMesh,
    val fanBlades: PreparedMesh,
    val fanArms: PreparedMesh,
    val motorPulley: PreparedMesh,
    val orrery: List<PreparedOrbit>,
    val tumbler: PreparedMesh,
    val whiskey: PreparedMesh,
) {
    class PreparedOrbit(val orbit: OrreryDesign.Orbit, val arm: PreparedMesh, val globe: PreparedMesh)

    companion object {
        fun build(): PreparedAutomata {
            val d = SaloonAutomataDesign
            fun p(
                n: String,
                b: MeshBuilder,
            ) = PreparedMesh.from(n, b)
            return PreparedAutomata(
                pendulum = p("clock_pendulum", d.pendulum()),
                minuteHand = p("clock_minute_hand", d.clockHand(d.DIAL_RADIUS * 0.82f, 0.006f)),
                hourHand = p("clock_hour_hand", d.clockHand(d.DIAL_RADIUS * 0.55f, 0.009f)),
                lineShaft = p("line_shaft", d.lineShaft()),
                fanRotor = p("fan_rotor", d.fanRotor()),
                fanBlades = p("fan_blades", d.fanBlades()),
                fanArms = p("fan_arms", d.fanArms()),
                motorPulley = p("motor_pulley", d.motorPulley()),
                orrery = OrreryDesign.ORBITS.map { orbit ->
                    PreparedOrbit(orbit, p("orrery_${orbit.name}_arm", orbit.arm()), p("orrery_${orbit.name}_globe", orbit.globe()))
                },
                tumbler = p("tumbler", d.tumbler()),
                whiskey = p("whiskey", d.whiskey()),
            )
        }
    }
}

/** How the room's machines answer the music; pure, so the choreography is testable. */
object SaloonChoreography {
    /**
     * A kerosene flame's flicker at time [t] (seconds) for a lamp of [phase]: a slow sway with a
     * fast shiver, in about −1..1. Pure, so every flame and its light can share one rhythm.
     */
    fun flicker(
        t: Float,
        phase: Float,
    ): Float =
        0.55f * kotlin.math.sin(t * 2.3f + phase) * kotlin.math.sin(t * 0.71f + phase * 0.5f) +
            0.3f * kotlin.math.sin(t * 9.7f + phase * 1.9f) + 0.15f * kotlin.math.sin(t * 23.1f + phase * 3.3f)

    /** Fan speed (radians per second) at a playback [rate] and musical [energy]. */
    fun fanSpeed(
        rate: Float,
        energy: Float,
        activity: Float,
    ): Float = activity * rate.coerceIn(0.25f, 2f) * (3.2f + 4.5f * energy.coerceIn(0f, 1f))

    /** Rocking chair: one rock forward and back per bar. */
    fun rockDegrees(
        bar: Double,
        activity: Float,
    ): Float = (6.0 * activity * sin(2.0 * PI * bar)).toFloat()

    /** Lamps breathe with the music: about ±10% around their rest brightness. */
    fun lampGain(
        energy: Float,
        activity: Float,
    ): Float = 1f + activity * 0.22f * (energy.coerceIn(0f, 1f) - 0.45f)

    /** One beat per half swing. The clutch eases the bob back to centre during a coast. */
    fun pendulumDegrees(pulse: Double, activity: Float): Float =
        SaloonAutomataDesign.PENDULUM_SWING_DEGREES * activity * cos(PI * pulse).toFloat()
}

/** The clock hands tell local time. The pendulum and the piano treadles share a metronome. */
class SaloonAutomata(
    private val lib: SaloonMaterialLibrary,
    private val keep: (AutoCloseable) -> Unit,
) {
    private val uploaded = HashMap<PreparedMesh, MeshResource>()
    private var pendulum: TransformComponent? = null
    private var minuteHand: TransformComponent? = null
    private var hourHand: TransformComponent? = null
    private var shaft: TransformComponent? = null
    private var motorPulley: TransformComponent? = null
    private var fans: List<TransformComponent> = emptyList()
    private var orrery: List<Pair<OrreryDesign.Orbit, TransformComponent>> = emptyList()
    private var glasses: List<TransformComponent> = emptyList()
    private var chair: TransformComponent? = null
    private var chairSpec: PropSpec? = null

    private var glassesMoving = false
    private val chairAngle = ShownPosition()
    private var shownPendulum = 0f
    private var shownMotionSeconds = 0.0
    private var fanAngle = 0.0
    private var fanEnergy = 0f
    private var clockMinute = Long.MIN_VALUE

    fun attach(
        root: Entity,
        prepared: PreparedAutomata,
        fixtures: Map<String, List<PreparedMesh>>,
        fixtureMaterial: Material?,
    ) {
        val d = SaloonAutomataDesign
        fun rig(name: String, pivot: V3, fallback: PreparedMesh, finish: SaloonMaterial): Entity {
            if (fixtureMaterial == null) return model(root, name, fallback, finish, pivot)
            return model(root, name, fixtures.getValue(name).single(), fixtureMaterial, pivot)
        }
        pendulum = rig(FixtureBake.PENDULUM, d.PENDULUM_PIVOT, prepared.pendulum, SaloonMaterial.BRASS).transform()
        hourHand = model(root, "clock_hour_hand", prepared.hourHand, SaloonMaterial.EBONY_TRIM, d.DIAL_CENTER + V3(0f, 0f, 0.003f)).transform()
        minuteHand = model(root, "clock_minute_hand", prepared.minuteHand, SaloonMaterial.EBONY_TRIM, d.DIAL_CENTER + V3(0f, 0f, 0.006f)).transform()
        val room = SaloonRoomDesign
        shaft = rig(FixtureBake.SHAFT, V3(0f, room.SHAFT_Y, room.SHAFT_Z), prepared.lineShaft, SaloonMaterial.IRON).transform()
        motorPulley = rig(FixtureBake.PULLEY, V3(d.DRIVE_X, d.MOTOR_AXIS.y, d.MOTOR_AXIS.z), prepared.motorPulley, SaloonMaterial.IRON).transform()
        fans = room.FAN_X.mapIndexed { i, x ->
            val pivot = V3(x, room.FAN_HUB_Y, room.SHAFT_Z)
            val fan = rig(FixtureBake.fan(i), pivot, prepared.fanRotor, SaloonMaterial.BRASS)
            if (fixtureMaterial == null) {
                model(fan, "fan_blades_$i", prepared.fanBlades, SaloonMaterial.WALNUT, V3.ZERO)
                model(fan, "fan_arms_$i", prepared.fanArms, SaloonMaterial.BRASS, V3.ZERO)
            }
            fan.transform()
        }
        orrery = prepared.orrery.map { part ->
            val arm = model(root, part.arm.name, part.arm, SaloonMaterial.BRASS, part.orbit.pivot)
            val globe = model(arm, part.globe.name, part.globe, SaloonMaterial.BLUED_STEEL, V3.ZERO)
            lib.illuminate(arm, SaloonProbe.PIANO)
            lib.illuminate(globe, SaloonProbe.PIANO)
            part.orbit to arm.transform()
        }
        turnOrrery(0.0)
        turnFans()
        val crystal = lib.tumbler()
        glasses =
            SaloonRoomDesign.GLASSES.mapIndexed { i, p ->
                model(root, "glass_$i", prepared.tumbler, crystal, p).also { glass ->
                    model(glass, "whiskey_$i", prepared.whiskey, SaloonMaterial.WHISKEY, V3.ZERO)
                }.transform()
            }
        uploaded.clear()
        updateClockHands()
    }

    fun bindChair(rockingChair: Entity?) {
        chair = rockingChair?.transform()
        chairSpec = SaloonRoomDesign.PROPS.firstOrNull { it.role == SaloonRoomDesign.ROCKING_CHAIR }
    }

    fun frame(f: PulseFrame) {
        val c = SaloonChoreography
        val elapsed = f.motionSeconds - shownMotionSeconds
        if (elapsed > 0.0) {
            shownMotionSeconds = f.motionSeconds
            turnOrrery(f.motionSeconds)
            // Speed changes and braking are already integrated in the drive. Only smooth
            // the load due to musical energy, so the motor cannot creep once the shaft stops.
            fanEnergy += (f.energy - fanEnergy) * (1.0 - exp(-elapsed / FAN_INERTIA_SECONDS)).toFloat()
            fanAngle += elapsed * c.fanSpeed(1f, fanEnergy, 1f)
            turnFans()
        }
        val swing = c.pendulumDegrees(f.motionPulse, f.motionActivity)
        if (swing != shownPendulum) {
            pendulum?.setQuaternion(qz(swing))
            shownPendulum = swing
        }
        updateClockHands()

        // Glasses rattle on heavy bass.
        val shake = f.bass * f.bass * f.activity
        val t = f.position.toFloat()
        if (shake != 0f || glassesMoving) glasses.forEachIndexed { i, g ->
            val p = SaloonRoomDesign.GLASSES[i]
            val jx = 0.0018f * shake * sin(t * 71f + i * 1.9f)
            val jz = 0.0018f * shake * sin(t * 59f + i * 3.1f)
            g.setPosition(Vector3(p.x + jx, p.y, p.z + jz))
            g.setQuaternion(mul(xRot(3f * shake * sin(t * 43f + i)), zRot(3f * shake * sin(t * 37f + i * 2f))))
        }

        glassesMoving = shake != 0f

        // Rocking chair: one rock per bar.
        val spec = chairSpec
        chair?.let { ch ->
            if (spec == null) return@let
            val rock = c.rockDegrees(f.bar, f.activity)
            if (!chairAngle.changed(rock)) return@let
            val yaw = yRot(spec.yawDegrees)
            ch.setQuaternion(mul(yaw, xRot(rock)))
            val h = ROCK_PIVOT_HEIGHT * spec.scale
            val r = Math.toRadians(rock.toDouble())
            val local = V3(0f, (h * (1.0 - cos(r))).toFloat(), (-h * sin(r)).toFloat())
            val yawR = Math.toRadians(spec.yawDegrees.toDouble())
            val world = V3((local.z * sin(yawR)).toFloat(), local.y, (local.z * cos(yawR)).toFloat())
            ch.setPosition((spec.position + world).vec())
        }
    }

    private fun turnFans() {
        // Wrap each shaft after applying its own ratio. Wrapping the fan first jumps the pulleys.
        val d = SaloonAutomataDesign
        val shaftAngle = fanAngle * d.FAN_PULLEY_RADIUS / d.SHAFT_PULLEY_RADIUS
        val motorAngle = shaftAngle * d.DRIVE_PULLEY_RADIUS / d.MOTOR_PULLEY_RADIUS
        shaft?.setQuaternion(qxRad((shaftAngle % (2.0 * PI)).toFloat()))
        motorPulley?.setQuaternion(qxRad((motorAngle % (2.0 * PI)).toFloat()))
        val angle = (fanAngle % (2.0 * PI)).toFloat()
        fans.forEachIndexed { i, fan -> fan.setQuaternion(qyRad(angle + i * 0.7f)) }
    }

    private fun turnOrrery(motionSeconds: Double) {
        for ((orbit, arm) in orrery) {
            arm.setQuaternion(qyRad(orbit.degreesAt(motionSeconds) * (PI.toFloat() / 180f)))
        }
    }

    private fun updateClockHands() {
        val millis = System.currentTimeMillis()
        val tick = millis / 60_000L
        if (tick == clockMinute) return
        clockMinute = tick
        val now = Calendar.getInstance().apply { timeInMillis = millis }
        val minute = now.get(Calendar.MINUTE)
        val hour = now.get(Calendar.HOUR) + minute / 60f
        minuteHand?.setQuaternion(qz(-6f * minute))
        hourHand?.setQuaternion(qz(-30f * hour))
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
            transform().setPosition(position.vec())
            parent.addChild(this)
        }
    }

    private fun Entity.transform(): TransformComponent =
        requireNotNull(components[TransformComponent::class.java]) { "PICO entity has no TransformComponent" }

    private class Q(
        val x: Float,
        val y: Float,
        val z: Float,
        val w: Float,
    )

    private companion object {
        const val FAN_INERTIA_SECONDS = 1.6f
        const val ROCK_PIVOT_HEIGHT = 0.35f

        fun axis(
            degrees: Float,
            ax: Float,
            ay: Float,
            az: Float,
        ): Q {
            val h = Math.toRadians(degrees.toDouble() / 2.0)
            val s = sin(h).toFloat()
            return Q(ax * s, ay * s, az * s, cos(h).toFloat())
        }

        fun xRot(d: Float) = axis(d, 1f, 0f, 0f)

        fun yRot(d: Float) = axis(d, 0f, 1f, 0f)

        fun zRot(d: Float) = axis(d, 0f, 0f, 1f)

        fun mul(
            a: Q,
            b: Q,
        ): Quat =
            Quat(
                a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y,
                a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
                a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w,
                a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z,
            )

        fun qz(d: Float): Quat = zRot(d).let { Quat(it.x, it.y, it.z, it.w) }

        fun qxRad(r: Float): Quat = Quat(sin(r / 2f), 0f, 0f, cos(r / 2f))

        fun qyRad(r: Float): Quat = Quat(0f, sin(r / 2f), 0f, cos(r / 2f))
    }
}
