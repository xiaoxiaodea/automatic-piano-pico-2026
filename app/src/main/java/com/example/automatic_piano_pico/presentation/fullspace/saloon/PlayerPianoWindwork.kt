package com.example.automatic_piano_pico.presentation.fullspace.saloon

/** Fixed wind chest and the sockets for the articulated spring seats in the lower window. */
internal object PlayerPianoWindwork {
    val dial = V3(0f, 0.292f, -0.044f)
    const val DIAL_RADIUS = 0.042f
    const val OVERHANG = 0.025f
    private val m = PlayerPianoMechanism

    // Compressing the reservoir under atmospheric pressure increases the vacuum reading.
    fun reading(degrees: Float): Float {
        val r = m.RESERVOIR
        return ((r.maxDegrees - degrees) / (r.maxDegrees - r.minDegrees)).coerceIn(0f, 1f)
    }

    fun socket(spec: BellowsSpec, x: Float) = spec.hinge + V3(x, 0f, spec.depth + OVERHANG)

    fun springSeat(spec: BellowsSpec, x: Float, angle: Float): V3 {
        val offset = if (spec == m.RESERVOIR) 0.007f else -0.007f
        return spec.hinge + V3(0f, offset, 0f) + m.rotateX(V3(x, -offset, spec.depth + OVERHANG), angle)
    }

    val reservoirOffsets = listOf(-0.12f, 0.12f)

    fun seatOffsets(spec: BellowsSpec) =
        if (spec == m.RESERVOIR) reservoirOffsets else listOf(0f)

    fun build(meshes: MeshSet) {
        val brass = meshes.of(SaloonMaterial.BRASS)
        val iron = meshes.of(SaloonMaterial.IRON)
        val copper = meshes.of(SaloonMaterial.COPPER)
        val steel = meshes.of(SaloonMaterial.STEEL)
        val facing = Rot3.aboutX(90f)
        val shelf = m.SHELF_Y
        // The pressure dial hangs under the wind chest. Its capillary tees into the two inlets.
        iron.lathe(dial + V3(0f, 0f, -0.024f), listOf(0.035f to 0f, 0.045f to 0.006f, 0.045f to 0.021f, 0.042f to 0.026f), 32, facing)
        PlayerPianoDesign.gauge(meshes, dial, DIAL_RADIUS)
        brass.lathe(V3(0f, dial.y + 0.041f, -0.055f), listOf(
            0.013f to 0f, 0.013f to 0.008f, 0.008f to 0.011f, 0.008f to 0.052f,
            0.013f to 0.055f, 0.013f to 0.068f,
        ), 12)
        iron.roundedBox(V3(0f, 0.406f, -0.076f), V3(0.056f, 0.015f, 0.067f), 0.003f, steps = 1)
        for (spec in m.EXHAUSTERS + m.RESERVOIR) {
            for (x in seatOffsets(spec)) {
                val p = socket(spec, x)
                val upper = spec == m.RESERVOIR
                val root = p + V3(0f, if (upper) -0.005f else 0.005f, -0.026f)
                iron.roundedBox(root, V3(0.036f, 0.010f, 0.080f), 0.002f, steps = 1)
                brass.lathe(p + V3(0f, -0.003f, 0f), listOf(0.015f to 0f, 0.015f to 0.006f), 12)
            }
        }
        for (s in listOf(-1f, 1f)) {
            // Turned check-valve bodies with removable caps and flanged unions.
            val x = s * 0.355f
            val base = V3(x, shelf + m.SHELF_THICKNESS, -0.14f)
            iron.lathe(base, listOf(
                0.043f to 0f, 0.043f to 0.007f, 0.032f to 0.013f, 0.031f to 0.079f,
                0.035f to 0.084f, 0.035f to 0.090f, 0.027f to 0.092f,
            ), 18)
            brass.lathe(base + V3(0f, 0.09f, 0f), listOf(0.037f to 0f, 0.037f to 0.005f, 0.024f to 0.014f, 0.013f to 0.016f), 18)
            steel.lathe(base + V3(0f, 0.104f, 0f), listOf(0.012f to 0f, 0.012f to 0.009f), 6)
            for (h in listOf(0.018f, 0.069f)) {
                brass.lathe(base + V3(0f, h, 0f), listOf(0.031f to 0f, 0.033f to 0.001f, 0.033f to 0.005f, 0.031f to 0.006f), 18)
            }
            // Narrow, exposed copper runs connect the front tapping to the gauge behind the seats.
            val path = listOf(
                V3(x, 0.476f, -0.11f), V3(x, 0.476f, -0.068f),
                V3(s * 0.349f, 0.476f, -0.05f), V3(s * 0.335f, 0.476f, -0.038f),
                V3(s * 0.233f, 0.476f, -0.038f), V3(s * 0.217f, 0.47f, -0.038f),
                V3(s * 0.211f, 0.454f, -0.038f), V3(s * 0.211f, 0.396f, -0.038f),
                V3(s * 0.205f, 0.377f, -0.038f), V3(s * 0.187f, 0.368f, -0.038f),
                V3(s * 0.071f, 0.368f, -0.055f), V3(0f, 0.368f, -0.055f),
            )
            path.zipWithNext { a, b -> m.tube(copper, a, b, 0.0044f, 8) }
            for (z in listOf(-0.110f, -0.091f)) {
                brass.lathe(V3(x, 0.476f, z), listOf(0.010f to 0f, 0.010f to 0.008f), 6, facing)
            }
            for (y in listOf(0.402f, 0.428f)) {
                brass.lathe(V3(s * 0.211f, y, -0.038f), listOf(0.007f to 0f, 0.007f to 0.010f), 8)
            }
            // Flanged foot and cap for the pumper shelf standard.
            for (h in listOf(0.12f, 0.37f)) {
                brass.lathe(V3(s * 0.53f, h, -0.20f), listOf(0.026f to 0f, 0.026f to 0.005f, 0.019f to 0.010f, 0.019f to 0.030f), 12)
            }
            iron.roundedBox(V3(s * 0.51f, 0.395f, -0.20f), V3(0.080f, 0.012f, 0.052f), 0.002f, steps = 1)
            // A diagonal knee brace on each side, with a bolted cleat above the treadle.
            m.tube(iron, V3(s * 0.47f, 0.125f, -0.138f), V3(s * 0.53f, 0.238f, -0.20f), 0.009f)
            iron.roundedBox(V3(s * 0.47f, 0.125f, -0.138f), V3(0.065f, 0.010f, 0.05f))
        }
    }
}
