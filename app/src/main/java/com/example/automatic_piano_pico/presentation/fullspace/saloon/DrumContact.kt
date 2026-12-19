package com.example.automatic_piano_pico.presentation.fullspace.saloon

/** The two soft spots in [PianoContact.pixels] also fit the beater and the deck. */
internal object DrumContact {
    private val kit = DrumMachineDesign
    private const val LIFT = 0.00055f
    val skinZ = kit.BASS_DRUM.z + kit.BASS_DEPTH / 2f + 0.002f
    private val light: V3 by lazy {
        val local = Rot3.aboutY(-kit.PLACEMENT.yawDegrees)
        val high = SaloonLightPlan.BAND_SPILL.first { it.name == "gallery_drums" }
        val low = SaloonLightPlan.APRON_LIGHTS.first { it.name == "apron_drums" }
        local.apply((high.position + low.position) * 0.5f - kit.PLACEMENT.position)
    }

    class Pose(val centre: V3, val radius: Float)

    /** The projected head tightens as the felt approaches the hide. */
    fun pose(travel: Float): Pose {
        val head = kit.BASS.pivot + kit.BASS.head(travel)
        val ray = head - light
        val distance = head.z - skinZ
        val projected = head + ray * (distance / -ray.z)
        val radius = kit.BASS.ballRadius * 1.7f + (distance - kit.BASS.ballRadius) * 0.88f
        return Pose(projected.copy(z = skinZ + LIFT), radius)
    }

    private fun uv(v: Float) = floatArrayOf(0f, v, 1f, v, 1f, v + 0.5f, 0f, v + 0.5f)

    fun felt() = MeshBuilder().apply {
        quadUv(V3(-1f, -1f, 0f), V3(1f, -1f, 0f), V3(1f, 1f, 0f), V3(-1f, 1f, 0f), uv(0f))
    }

    /** The cylinder rotates about X. Its contact footprint stays on the raised bed. */
    fun deck() = MeshBuilder().apply {
        fun spot(x: Float, z: Float, w: Float, d: Float, rise: Float = 0f, soft: Boolean = false) {
            val y = kit.DECK_TOP + rise + LIFT
            quadUv(V3(x - w, y, z + d), V3(x + w, y, z + d), V3(x + w, y, z - d),
                V3(x - w, y, z - d), uv(if (soft) 0.5f else 0f))
        }
        val drum = kit.BASS_DRUM
        spot(drum.x, drum.z, 0.26f, 0.20f, soft = true)
        for (side in listOf(-1, 1)) spot(drum.x + side * 0.16f, drum.z, 0.04f, kit.BASS_DEPTH * 0.65f)
        for (s in kit.STRIKERS) {
            val x = kit.postX(s)
            val width = minOf(0.032f, kit.DECK_X1 - x - 0.006f, x - kit.DECK_X0 - 0.006f)
            spot(x, s.pivot.z, width, 0.036f)
        }
        val barrel = MusicBarrel.PIVOT
        spot(barrel.x, barrel.z, 0.32f, 0.061f, rise = 0.0165f)
    }
}
