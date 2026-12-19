package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A spring-driven table orrery. Dimensions in metres, with the dial sitting on the piano lid. */
object OrreryDesign {
    private const val SUN_RADIUS = 0.037f
    private const val SUN_HEIGHT = 0.156f
    private const val ARBOR_RADIUS = 0.006f

    // The long carrier runs below the short one. Both planets start in profile from the keyboard.
    val ORBITS = listOf(
        Orbit("outer", height = 0.069f, reach = 0.131f, globeRadius = 0.021f, tilt = 23f,
            counterweight = 0.045f, periodSeconds = 48.0, phase = 180.0, pointer = true),
        Orbit("inner", height = 0.095f, reach = 0.076f, globeRadius = 0.015f, tilt = -12f,
            counterweight = 0.032f, periodSeconds = 29.0, phase = -6.0, pointer = false),
    )

    /** The winding barrel, graduated dial, fixed spindle and engraved sun share the room's meshes. */
    fun buildStatic(meshes: MeshSet) {
        val c = SaloonRoomDesign.ORRERY
        val brass = meshes.of(SaloonMaterial.BRASS)
        val dark = meshes.of(SaloonMaterial.IRON)
        meshes.of(SaloonMaterial.WALNUT).lathe(c, listOf(
            0.108f to 0f, 0.112f to 0.003f, 0.112f to 0.007f, 0.106f to 0.011f,
            0.103f to 0.012f, 0.103f to 0.025f, 0.106f to 0.029f,
        ), 40, capBottom = false, capTop = false)
        brass.lathe(c, listOf(0.1124f to 0.004f, 0.1124f to 0.006f), 40, capBottom = false, capTop = false)
        brass.lathe(c, listOf(
            0.104f to 0.027f, 0.108f to 0.029f, 0.108f to 0.032f, 0.105f to 0.033f,
            0.093f to 0.042f, 0.091f to 0.042f, 0.089f to 0.040f,
        ), 60, capBottom = false, capTop = false)
        // Each dark stroke follows the slope of the chapter ring. The longer strokes divide the year.
        for (k in 0 until 60) {
            val r = Rot3.aboutY(k * 6f)
            val major = k % 5 == 0
            val w = if (major) 0.0013f else 0.00065f
            val length = if (major) 0.010f else 0.005f
            fun mark(x: Float, d: Float) = c + r.apply(V3(x, 0.0332f + d * 0.75f, 0.105f - d))
            dark.quad(mark(-w, 0.001f), mark(w, 0.001f), mark(w, length), mark(-w, length))
        }
        dark.lathe(c, listOf(0.09f to 0.039f, 0.09f to 0.0405f), 36, capBottom = false)
        val key = Rot3.aboutY(60f)
        brass.lathe(c + key.apply(V3(0f, 0.0185f, 0.10f)), listOf(
            0.007f to 0f, 0.007f to 0.006f, 0.0035f to 0.008f, 0.0035f to 0.012f,
            0.009f to 0.013f, 0.009f to 0.019f, 0.007f to 0.020f,
        ), 12, key * Rot3.aboutX(90f), capBottom = false)

        // Shoulders keep the two rotating sleeves apart and carry the central solar globe.
        brass.lathe(c, listOf(
            0.049f to 0.040f, 0.048f to 0.044f, 0.036f to 0.045f, 0.033f to 0.049f,
            0.025f to 0.050f, 0.018f to 0.057f, 0.018f to 0.060f,
        ), 24, capBottom = false)
        dark.lathe(c, listOf(ARBOR_RADIUS to 0.059f, ARBOR_RADIUS to 0.106f), 16, capBottom = false, capTop = false)
        dark.lathe(c, listOf(0.014f to 0.078f, 0.014f to 0.080f, 0.011f to 0.081f,
            0.011f to 0.083f, 0.014f to 0.084f, 0.014f to 0.086f), 16)
        brass.lathe(c, listOf(0.014f to 0.104f, 0.014f to 0.107f, 0.009f to 0.109f,
            0.008f to 0.115f, 0.013f to 0.118f, 0.013f to 0.122f), 16, capTop = false)
        sun(brass, meshes.of(SaloonMaterial.CAST_GOLD), c + V3(0f, SUN_HEIGHT, 0f))
    }

    private fun latitude(radius: Float, degrees: Int): Pair<Float, Float> {
        val a = degrees * (PI.toFloat() / 180f)
        return radius * cos(a) to radius * sin(a)
    }

    /** A solid globe with a recessed equator and short tapered cuts following the metal surface. */
    private fun sun(brass: MeshBuilder, engraving: MeshBuilder, center: V3) {
        val profile = buildList {
            for (i in -8..-1) add(latitude(SUN_RADIUS, i * 10))
            add(SUN_RADIUS to -0.0025f)
            add(0.0358f to -0.0012f)
            add(0.0358f to 0.0012f)
            add(SUN_RADIUS to 0.0025f)
            for (i in 1..8) add(latitude(SUN_RADIUS, i * 10))
        }
        brass.lathe(center, profile, 32)
        engraving.lathe(center, listOf(0.036f to -0.0013f, 0.036f to 0.0013f), 32, capBottom = false, capTop = false)
        for (k in 0 until 16) for (side in listOf(-1, 1)) {
            fun point(step: Int, width: Float): V3 {
                val (r, h) = latitude(SUN_RADIUS + 0.0002f, side * step * 10)
                return center + Rot3.aboutY(k * 22.5f + side * width).apply(V3(0f, h, r))
            }
            engraving.tri(point(1, 0f), point(2, 3f), point(2, -3f))
            engraving.quad(point(2, -3f), point(2, 3f), point(3, 1.8f), point(3, -1.8f))
            engraving.tri(point(3, -1.8f), point(3, 1.8f), point(4, 0f))
        }
        brass.lathe(center, listOf(0.007f to 0.036f, 0.005f to 0.039f, 0.002f to 0.040f), 12, capBottom = false)
    }

    /** Arm and globe are built relative to the same bearing, leaving just one rotation per orbit. */
    class Orbit(
        val name: String,
        height: Float,
        reach: Float,
        private val globeRadius: Float,
        tilt: Float,
        private val counterweight: Float,
        val periodSeconds: Double,
        private val phase: Double,
        private val pointer: Boolean,
    ) {
        val pivot = SaloonRoomDesign.ORRERY + V3(0f, height, 0f)
        val planet = V3(reach, 0.053f, 0f)
        private val axis = Rot3.aboutZ(tilt)

        // Reduce the time in double precision first, preserving small changes over long sessions.
        fun degreesAt(motionSeconds: Double) = (phase + motionSeconds % periodSeconds * 360.0 / periodSeconds).toFloat()

        fun globe() = MeshBuilder(SaloonMaterial.BLUED_STEEL.uvTileMeters).apply {
            lathe(planet, (-5..5).map { latitude(globeRadius, it * 16) }, 20, axis)
        }

        fun arm() = MeshBuilder(SaloonMaterial.BRASS.uvTileMeters).apply {
            val bore = ARBOR_RADIUS + 0.0004f
            lathe(V3.ZERO, listOf(
                bore to -0.008f, 0.013f to -0.008f, 0.015f to -0.006f, 0.015f to 0.006f,
                0.013f to 0.008f, bore to 0.008f, bore to -0.008f,
            ), 16, capBottom = false, capTop = false)
            // The pierced carrier tapers to a small bearing under the planet.
            for (side in listOf(-1f, 1f)) {
                spar(0.011f, side * 0.007f, 0.004f, planet.x - 0.002f, side * 0.003f, 0.0025f)
            }
            spar(-counterweight, 0f, 0.004f, -0.010f, 0f, 0.005f)
            lathe(V3(-counterweight, 0f, 0f), listOf(
                0.009f to -0.009f, 0.012f to -0.007f, 0.012f to 0.004f,
                0.010f to 0.006f, 0.006f to 0.006f, 0.005f to 0.009f,
            ), 12)
            if (pointer) {
                // A downturned index crosses the dial a few millimetres above its graduations.
                spar(0.084f, 0f, 0.006f, 0.091f, 0f, 0.005f)
                val tip = V3(0.103f, -0.024f, 0f)
                val a = V3(0.085f, 0f, -0.005f)
                val b = V3(0.085f, 0f, 0.005f)
                val ridge = V3(0.091f, -0.003f, 0f)
                tri(a, b, ridge)
                tri(a, ridge, tip)
                tri(ridge, b, tip)
                tri(b, a, tip)
            }
            val foot = V3(planet.x, 0f, 0f)
            lathe(foot, listOf(0.005f to -0.006f, 0.008f to -0.004f, 0.008f to 0.004f,
                0.005f to 0.007f, 0.004f to 0.010f), 12)

            // An inclined pin, brass equator and polar caps turn rigidly with the carrier.
            val r = globeRadius
            val bottom = planet + axis.apply(V3(0f, -r - 0.004f, 0f))
            val neck = foot + V3(0f, 0.008f, 0f)
            val post = bottom - neck
            val turn = Rot3.aboutZ(atan2(-post.x, post.y) * (180f / PI.toFloat()))
            lathe(neck, listOf(0.0035f to 0f, 0.002f to 0.005f, 0.002f to post.length(),
                0.004f to post.length() + 0.002f), 10, turn, capBottom = false)
            lathe(planet, listOf(0.003f to -r - 0.005f, 0.005f to -r - 0.002f, 0.005f to -r + 0.001f),
                10, axis, capTop = false)
            lathe(planet, listOf(r + 0.0003f to -0.0009f, r + 0.0003f to 0.0009f),
                20, axis, capBottom = false, capTop = false)
            lathe(planet, listOf(0.004f to r - 0.001f, 0.004f to r + 0.001f, 0.002f to r + 0.003f),
                10, axis, capBottom = false)
        }

        /** Chamfered rectangular section between two bosses. The ends are buried in the bosses. */
        private fun MeshBuilder.spar(x0: Float, z0: Float, w0: Float, x1: Float, z1: Float, w1: Float) {
            fun end(x: Float, z: Float, w: Float) = listOf(
                V3(x, -0.003f, z - 0.7f * w), V3(x, -0.002f, z - w), V3(x, 0.002f, z - w),
                V3(x, 0.003f, z - 0.7f * w), V3(x, 0.003f, z + 0.7f * w), V3(x, 0.002f, z + w),
                V3(x, -0.002f, z + w), V3(x, -0.003f, z + 0.7f * w),
            )
            val a = end(x0, z0, w0)
            val b = end(x1, z1, w1)
            for (i in a.indices) {
                val j = (i + 1) % a.size
                quad(a[i], a[j], b[j], b[i])
            }
        }
    }
}
