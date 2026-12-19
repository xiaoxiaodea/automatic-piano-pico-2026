package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.sqrt

/**
 * The two instrument fronts. Each has a focal wheel at its golden section and a smaller
 * three-wheel train. The drum case also has an independent wheel in its terminal scroll.
 * Each cabinet keeps all of its teeth in a single plane.
 * Turn the gear builder's YZ plane onto the cabinet front, with +Z toward the guest.
 */
class BandClockwork private constructor(
    val name: String,
    val placement: MachinePlacement,
    val train: GearTrain,
    val bounds: Frame,
    val bezelRadius: Float,
    mainRate: Double,
    trainRate: Double,
) {
    data class Frame(val left: Float, val right: Float, val bottom: Float, val top: Float) {
        fun across(fraction: Float) = left + (right - left) * fraction
        fun up(fraction: Float) = bottom + (top - bottom) * fraction
    }

    class Rotor(
        val shaft: GearShaft,
        val pivot: V3,
        val material: SaloonMaterial,
        val turnsPerSecond: Double,
    ) {
        val wheel = shaft.wheels.single()
        val outside = GalleryWheel.outside(wheel)

        fun radians(seconds: Double) =
            (shaft.phase + (seconds * turnsPerSecond % 1.0) * (2.0 * PI)).toFloat()

        fun mesh(): MeshBuilder = GalleryWheel.build(wheel, THICKNESS)
    }

    val rotors: List<Rotor> = run {
        // The isolated terminal wheel keeps the same approximate rim speed as the
        // flywheel. Propagate the pitch ratio through both contacts in drive order.
        val rates = DoubleArray(train.shafts.size) { mainRate * PHI * PHI }
        rates[0] = mainRate
        rates[train.meshes.first().first] = trainRate
        for ((from, to, _) in train.meshes) {
            val driver = train.shafts[from]
            rates[to] = -rates[from] * driver.wheels.single().teeth / train.shafts[to].wheels.single().teeth
        }
        train.shafts.mapIndexed { i, s ->
            val finish = when {
                i == 0 -> SaloonMaterial.BRASS
                s.name == "pinion" -> SaloonMaterial.COPPER
                else -> SaloonMaterial.CAST_GOLD
            }
            Rotor(s, V3(-s.z, s.y, train.firstLayerX), finish, rates[i])
        }
    }

    val centre = rotors.first()
    val satellites = train.meshes.flatMap { listOf(it.first, it.second) }.distinct().map(rotors::get)
    val front = train.firstLayerX + 0.042f

    fun buildStand(meshes: MeshSet) = InstrumentCase(this, meshes).build()

    companion object {
        const val THICKNESS = 0.018f
        private const val PITCH = 0.018849556f

        val PHI = (1f + sqrt(5f)) / 2f
        val LONG = 1f / PHI
        val SHORT = 1f - LONG

        // From the audience the bass drum is on the left. Counterweight it on the
        // long division. The satellite train steps left from the short division.
        val DRUMS = with(GearTrainBuilder(1f, PITCH, 0.323f, thickness = THICKNESS)) {
            val frame = Frame(-0.614f, 0.814f, 0.017f, 0.415f)
            val second = wheel(0, 28)
            val radius = GalleryWheel.outside(second) * PHI
            input("sun", frame.up(0.5f), -frame.across(LONG), listOf(GalleryWheel.sized(46, radius)))
            val rim = input("counter", frame.up(LONG), -frame.across(SHORT), listOf(second))
            val pinion = driven("pinion", rim, 0, 17, 121f, emptyList())
            driven("return", pinion, 0, 18, 69f, emptyList())
            input("finial", 0.198f, -0.612f, listOf(GalleryWheel.sized(17, radius * LONG * LONG)))
            BandClockwork("drums", DrumMachineDesign.PLACEMENT, build(), frame,
                radius + 0.029f, 0.075, -0.121)
        }

        // The flywheel occupies the upper left intersection. The pipes and the train
        // below them occupy the long side of the cabinet, leaving the bass side open.
        val XYLOPHONE = with(GearTrainBuilder(1f, PITCH, 0.402f, thickness = THICKNESS)) {
            val frame = Frame(-0.520f, 0.520f, 0.036f, 0.703f)
            val second = wheel(0, 38)
            val radius = GalleryWheel.outside(second) * PHI
            input("flywheel", frame.up(LONG), -frame.across(SHORT), listOf(GalleryWheel.sized(63, radius)))
            val rim = input("treble", 0.206f, -0.315f, listOf(second))
            val pinion = driven("pinion", rim, 0, 23, 109f, emptyList())
            driven("return", pinion, 0, 16, 80f, emptyList())
            BandClockwork("xylo", XylophoneAutomatonDesign.PLACEMENT, build(), frame,
                radius + 0.030f, -0.054, 0.095)
        }

        val ALL = listOf(DRUMS, XYLOPHONE)
    }
}
