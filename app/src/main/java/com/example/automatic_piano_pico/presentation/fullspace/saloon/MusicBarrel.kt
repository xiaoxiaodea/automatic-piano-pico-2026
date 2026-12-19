package com.example.automatic_piano_pico.presentation.fullspace.saloon

/**
 * A pinned music cylinder in front of the percussion stands. The copper shell, pin courses and
 * winding wheel turn together around local +X. The cylinder shares the cabinet wheels’ beat stroke.
 * Only the turned pieces are pivot-relative. The bed and the comb use the drum deck's coordinates.
 */
object MusicBarrel {
    val PIVOT = V3(0.3625f, DrumMachineDesign.DECK_TOP + 0.091f, 0.176f)
    const val TURNS_PER_SECOND = 1.0 / 17.0
    fun radians(seconds: Double) = (seconds * TURNS_PER_SECOND % 1.0 * 2 * kotlin.math.PI).toFloat()

    private const val NOTES = 28
    private const val RADIUS = 0.0515f
    private const val BEARING_X = 0.322f
    private val alongX = Rot3.aboutZ(-90f)

    private fun lane(i: Int) = (i - (NOTES - 1) * 0.5f) * 0.0168f

    fun movingParts(): Map<SaloonMaterial, MeshBuilder> {
        val parts = MeshSet()
        val copper = parts.of(SaloonMaterial.COPPER)
        val brass = parts.of(SaloonMaterial.BRASS)
        copper.lathe(V3.ZERO, listOf(RADIUS to -0.265f, RADIUS to 0.265f), 40, alongX,
            capBottom = false, capTop = false)
        copper.lathe(V3.ZERO, listOf(0.007f to -0.348f, 0.007f to 0.348f), 16, alongX)

        // Rolled end cheeks, a recessed copper face and the turned shoulders of the axle.
        for (side in listOf(-1f, 1f)) {
            val out = Rot3.aboutZ(-90f * side)
            val end = V3(side * 0.260f, 0f, 0f)
            brass.lathe(end, listOf(
                0.051f to 0f, 0.054f to 0.002f, 0.055f to 0.009f, 0.053f to 0.012f,
                0.047f to 0.012f, 0.045f to 0.009f, 0.040f to 0.009f,
            ), 40, out, capBottom = false, capTop = false)
            copper.lathe(end, listOf(
                0.046f to 0.008f, 0.021f to 0.008f, 0.018f to 0.012f,
                0.015f to 0.013f, 0.012f to 0.019f, 0.009f to 0.019f,
            ), 28, out, capBottom = false)
            brass.lathe(V3(side * 0.244f, 0f, 0f), listOf(
                0.051f to -0.003f, 0.0527f to -0.002f, 0.0527f to 0.002f, 0.051f to 0.003f,
            ), 40, out, capBottom = false, capTop = false)
        }
        brass.lathe(V3.ZERO, listOf(0.051f to -0.004f, 0.053f to -0.002f,
            0.053f to 0.002f, 0.051f to 0.004f), 40, alongX, capBottom = false, capTop = false)

        // Four staggered phrases spiral across the shell. A few rests and pairs of notes
        // interrupt the helix. Every pin lies directly in the plane of one comb tooth.
        val pin = listOf(0.0025f to 0f, 0.00225f to 0.0058f, 0.0015f to 0.007f)
        for (i in 0 until NOTES) {
            fun stud(angle: Float) {
                val turn = Rot3.aboutX(angle)
                brass.lathe(turn.apply(V3(lane(i), RADIUS - 0.0008f, 0f)), pin, 5, turn, capBottom = false)
            }
            val first = 9f + 9f * i
            stud(first)
            if (i % 4 != 2) stud(first + 80f)
            stud(first + 181f)
            if (i % 3 != 1) stud(first + 271f)
            if (i % 7 == 1 || i % 7 == 4) stud(first + 212f)
        }
        windingWheel(brass)
        return parts.entries()
    }

    /** Fine ratchet teeth on the winding end. The broad web reads as a single disc in profile. */
    private fun windingWheel(brass: MeshBuilder) {
        val center = V3(0.292f, 0f, 0f)
        brass.lathe(center, listOf(
            0.014f to -0.010f, 0.014f to -0.004f, 0.059f to -0.004f, 0.059f to 0.004f,
            0.050f to 0.004f, 0.048f to 0.001f, 0.022f to 0.001f,
            0.017f to 0.006f, 0.014f to 0.006f, 0.011f to 0.010f,
        ), 36, alongX)
        for (i in 0 until 36) {
            val turn = Rot3.aboutX(10f * i)
            val profile = listOf(0.058f to -0.0034f, 0.064f to -0.0013f,
                0.064f to 0.0012f, 0.058f to 0.0028f).map { (y, z) ->
                val p = turn.apply(V3(0f, y, z))
                p.y to p.z
            }
            brass.sectionX(center, 0.007f, profile)
        }
    }

    fun buildStand(meshes: MeshSet) {
        val wood = meshes.of(SaloonMaterial.VENEER)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val dark = meshes.of(SaloonMaterial.EBONY_TRIM)
        val deck = DrumMachineDesign.DECK_TOP
        // The bed steps down to an ebonised foot. One fine bead echoes the piano's brass stringing.
        dark.roundedBox(V3(PIVOT.x, deck + 0.003f, 0.191f), V3(0.715f, 0.006f, 0.168f), 0.002f, 1)
        wood.roundedBox(V3(PIVOT.x, deck + 0.011f, 0.191f), V3(0.706f, 0.011f, 0.16f),
            0.002f, 1, grain = GrainAxis.X)
        brass.roundedBox(V3(PIVOT.x, deck + 0.011f, 0.271f), V3(0.699f, 0.002f, 0.0014f))
        for (side in listOf(-1f, 1f)) bearing(meshes, side)
        comb(meshes)
    }

    /** Two splayed, open castings take the axle in shouldered brass bushings. */
    private fun bearing(meshes: MeshSet, side: Float) {
        val blue = meshes.of(SaloonMaterial.BLUED_STEEL)
        val brass = meshes.of(SaloonMaterial.BRASS)
        val c = PIVOT + V3(side * BEARING_X, 0f, 0f)
        val out = Rot3.aboutZ(-90f * side)
        blue.lathe(c, listOf(
            0.014f to -0.012f, 0.021f to -0.012f, 0.024f to -0.009f,
            0.024f to 0.009f, 0.021f to 0.012f, 0.014f to 0.012f,
        ), 20, out, capBottom = false, capTop = false)
        brass.lathe(c, listOf(
            0.008f to -0.014f, 0.016f to -0.014f, 0.016f to 0.012f, 0.019f to 0.013f,
            0.019f to 0.016f, 0.014f to 0.018f, 0.012f to 0.022f,
            0.008f to 0.022f, 0.008f to -0.014f,
        ), 20, out, capBottom = false, capTop = false)
        for (s in listOf(-1f, 1f)) {
            val foot = c + V3(0f, -0.069f, s * 0.043f)
            blue.roundedBox(foot, V3(0.044f, 0.012f, 0.034f), 0.002f, 1)
            val leg = listOf(
                -0.065f to 0.030f, -0.020f to 0.006f, -0.010f to 0.016f,
                -0.015f to 0.026f, -0.065f to 0.054f,
            ).map { (y, z) -> y to z * s }
            blue.sectionX(c, 0.015f, if (s > 0f) leg else leg.reversed())
            val face = c + V3(side * 0.008f, 0f, 0f)
            PlayerPianoMechanism.tube(brass, face + V3(0f, -0.063f, s * 0.043f),
                face + V3(0f, -0.018f, s * 0.017f), 0.0015f, 6)
            for (bolt in listOf(-1f, 1f)) {
                brass.lathe(foot + V3(0.015f * bolt, 0.006f, 0f),
                    listOf(0.005f to 0f, 0.005f to 0.002f, 0.004f to 0.003f), 6, capBottom = false)
            }
        }
        brass.lathe(c + V3(0f, 0.022f, 0f), listOf(0.005f to 0f, 0.005f to 0.005f,
            0.008f to 0.006f, 0.008f to 0.010f, 0.004f to 0.012f), 10, capBottom = false)
    }

    /** Graduated spring-steel tongues approach the barrel on its lower, audience-facing quadrant. */
    private fun comb(meshes: MeshSet) {
        val blue = meshes.of(SaloonMaterial.BLUED_STEEL)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val brass = meshes.of(SaloonMaterial.BRASS)
        blue.roundedBox(PIVOT + V3(0f, -0.067f, 0.078f), V3(0.502f, 0.016f, 0.032f), 0.002f, 1)
        brass.roundedBox(PIVOT + V3(0f, -0.058f, 0.089f), V3(0.501f, 0.005f, 0.010f), 0.001f, 1)
        for (i in 0 until NOTES) {
            val t = i.toFloat() / (NOTES - 1)
            val c = PIVOT + V3(lane(i), 0f, 0f)
            val width = 0.0115f - 0.003f * t
            steel.sectionX(c, width, listOf(
                -0.061f to 0.075f, -0.024f to 0.055f, -0.021f to 0.056f,
                -0.023f to 0.059f, -0.058f to 0.083f, -0.061f to 0.083f,
            ))
            // The lower notes have longer damping weights under the tongue.
            blue.sectionX(c, width + 0.001f, listOf(
                -0.059f to 0.069f, -0.036f - t * 0.014f to 0.061f + t * 0.008f,
                -0.036f - t * 0.014f to 0.064f + t * 0.008f, -0.059f to 0.077f,
            ))
        }
        for (i in 0..6) {
            val at = PIVOT + V3((i - 3) * 0.08f, -0.056f, 0.089f)
            steel.lathe(at, listOf(0.004f to 0f, 0.004f to 0.002f, 0.003f to 0.003f), 8, capBottom = false)
            blue.roundedBox(at + V3(0f, 0.003f, 0f), V3(0.005f, 0.0005f, 0.001f), rotation = Rot3.aboutY(i * 27f))
        }
    }
}
