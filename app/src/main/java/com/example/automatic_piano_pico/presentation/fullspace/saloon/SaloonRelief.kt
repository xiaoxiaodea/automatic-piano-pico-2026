package com.example.automatic_piano_pico.presentation.fullspace.saloon

/** The broad lamp reflections visible on the player piano's front glass. */
internal object SaloonRelief {
    /** Bake the three broad lamp images into one transparent draw at the glass
     * surfaces. Cropping the halos at the rails avoids drawing across the wood.
     */
    fun glazing(): MeshBuilder = MeshBuilder().apply {
        val piano = PlayerPianoDesign
        fun lamp(x: Float, y: Float, w: Float, h: Float, upper: Boolean) {
            val side = if (upper) piano.UPPER_GLASS_HALF_WIDTH else piano.LOWER_GLASS_HALF_WIDTH
            val top = if (upper) piano.UPPER_GLASS_TOP else piano.LOWER_GLASS_TOP
            val bottom = if (upper) piano.UPPER_GLASS_BOTTOM else piano.LOWER_GLASS_BOTTOM
            val z = (if (upper) piano.GLASS_Z else piano.LOWER_GLASS_Z) + 0.003f
            val left = maxOf(-side, x - w)
            val right = minOf(side, x + w)
            val low = maxOf(bottom, y - h)
            val high = minOf(top, y + h)
            fun u(v: Float) = 0.5f + (v - x) / (2f * w)
            fun v(t: Float) = 0.5f + (t - y) / (2f * h)
            quadUv(
                V3(left, low, z), V3(right, low, z), V3(right, high, z), V3(left, high, z),
                floatArrayOf(u(left), v(low), u(right), v(low), u(right), v(high), u(left), v(high)),
            )
        }
        lamp(-0.22f, 1.25f, 0.79f, 0.48f, true)
        lamp(0.28f, 1.24f, 0.64f, 0.43f, true)
        lamp(-0.09f, 0.535f, 0.46f, 0.42f, false)
    }
}
