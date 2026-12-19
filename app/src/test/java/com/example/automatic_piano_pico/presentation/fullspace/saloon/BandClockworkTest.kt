package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.round
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandClockworkTest {
    @Test
    fun `a held beat still permits smooth turns, even after hours and at a turn boundary`() {
        for (bank in BandClockwork.ALL) {
            val speeds = bank.rotors.map { it.turnsPerSecond }
            assertTrue(speeds.min() < 0 && speeds.max() > 0)
            for (rotor in bank.rotors) {
                val speed = rotor.turnsPerSecond
                assertTrue(abs(speed) in 0.04..0.85)
                val step = 1.0 / 90.0
                val wrap = 1.0 / abs(speed)
                for (start in listOf(0.0, wrap - step / 2, 25_000.0, 604_800.0)) {
                    val delta = rotor.radians(start + step).toDouble() - rotor.radians(start)
                    val turns = delta / (2 * PI)
                    assertEquals(speed * step, turns - round(turns), 0.000002)
                }
            }
        }
    }

    @Test
    fun `teeth stay phased across both cabinets`() {
        for (bank in BandClockwork.ALL) for ((i, j, layer) in bank.train.meshes) {
            val first = bank.rotors[i]
            val second = bank.rotors[j]
            val w1 = first.shaft.wheels.single { it.layer == layer }
            val w2 = second.shaft.wheels.single { it.layer == layer }
            val d = second.pivot - first.pivot
            assertEquals(w1.radius + w2.radius, d.length(), 0.00001f)
            val contact = atan2(-d.x.toDouble(), d.y.toDouble())
            for (time in listOf(0.0, 0.1, 1.4, 9.7, 120.3, 86_400.0)) {
                val a = (contact - first.radians(time)) * w1.teeth
                val b = (contact + PI - second.radians(time)) * w2.teeth
                // At every interface the tooth and gap fractions add to half a pitch.
                assertEquals(1.0, abs(sin((a + b) / 2.0)), 0.0001)
            }
        }
    }

    @Test
    fun `the focal wheel and the three-wheel train have clear silhouettes in one plane`() {
        for (bank in BandClockwork.ALL) {
            val main = bank.centre
            val bounds = bank.bounds
            assertEquals(2, bank.train.meshes.size)
            assertTrue(bank.rotors.all { it.turnsPerSecond != 0.0 })
            assertEquals(3, bank.satellites.size)
            assertTrue(main.outside + 0.025f < bank.bezelRadius)
            for ((i, rotor) in bank.rotors.withIndex()) {
                val p = rotor.pivot
                val r = if (i == 0) bank.bezelRadius else rotor.outside
                assertEquals(main.pivot.z, p.z, 0f)
                assertTrue(p.x - r > bounds.left && p.x + r < bounds.right)
                assertTrue(p.y - r > bounds.bottom && p.y + r < bounds.top)
                if (i > 0) {
                    assertTrue(r * 1.45f < main.outside)
                    // Even a tilted view must keep the central dial and its full bezel clear.
                    assertTrue((p - main.pivot).length() > bank.bezelRadius + r + 0.012f)
                }
                for (j in 0 until i) {
                    if (Triple(j, i, 0) in bank.train.meshes) continue
                    val other = bank.rotors[j]
                    assertTrue((p - other.pivot).length() > r + other.outside + 0.025f)
                }
                val points = rotor.mesh().positionsArray()
                for (k in points.indices step 3) {
                    assertTrue(kotlin.math.hypot(points[k], points[k + 1]) <= rotor.outside + 1e-6f)
                    assertTrue(abs(points[k + 2]) <= 0.011f)
                }
            }
        }
    }

    @Test
    fun `golden sections locate the actual shafts and size the finished tooth circles`() {
        val phi = (1.0 + kotlin.math.sqrt(5.0)) / 2.0
        fun radius(rotor: BandClockwork.Rotor): Double {
            val pts = rotor.mesh().positionsArray()
            return (pts.indices step 3).maxOf { kotlin.math.hypot(pts[it], pts[it + 1]).toDouble() }
        }
        for (bank in BandClockwork.ALL) {
            val b = bank.bounds
            val x = (bank.centre.pivot.x - b.left) / (b.right - b.left)
            val drum = bank === BandClockwork.DRUMS
            assertEquals(if (drum) 1 / phi else 1 - 1 / phi, x.toDouble(), 1e-6)
            val second = bank.satellites.first()
            assertEquals(phi, radius(bank.centre) / radius(second), 1e-5)
            if (drum) {
                val secondX = (second.pivot.x - b.left) / (b.right - b.left)
                assertEquals(1 - 1 / phi, secondX.toDouble(), 1e-6)
                assertEquals(phi, radius(second) / radius(bank.rotors.last()), 1e-5)
            }
            val high = if (drum) second else bank.centre
            assertEquals(1 / phi, ((high.pivot.y - b.bottom) / (b.top - b.bottom)).toDouble(), 1e-6)
            val offset = bank.rotors.drop(1).map { it.pivot.x - bank.centre.pivot.x }
            assertTrue(offset.none { x0 -> offset.any { x1 -> abs(x0 + x1) < 0.005f } })
        }
    }

    @Test
    fun `the music cylinder has its own period even when the piece is stopped`() {
        assertEquals(0f, MusicBarrel.radians(17.0), 1e-6f)
        assertEquals(PI.toFloat(), MusicBarrel.radians(8.5), 1e-6f)
        assertEquals(MusicBarrel.radians(2.5), MusicBarrel.radians(17.0 * 100000 + 2.5), 1e-6f)
    }

    @Test
    fun `all corner inlays stay on the wood and clear the moving teeth`() {
        for (bank in BandClockwork.ALL) {
            val parts = MeshSet()
            val surface = bank.centre.pivot.z - 0.039f
            CaseMarquetry(parts, surface).build(bank)
            val panel = bank.bounds
            val pieces = parts.entries()
            assertTrue(pieces.containsKey(SaloonMaterial.MAPLE))
            assertTrue(pieces.values.sumOf { it.indexCount / 3 } < 2100)
            for ((material, mesh) in pieces) {
                val p = mesh.positionsArray()
                val normals = mesh.normalsArray()
                for (i in p.indices step 3) {
                    assertTrue(p[i] in panel.left..panel.right && p[i + 1] in panel.bottom..panel.top)
                    assertTrue(p[i + 2] in surface..(surface + 0.0031f))
                    assertTrue(p[i + 2] < bank.centre.pivot.z - BandClockwork.THICKNESS)
                    assertTrue(normals[i + 2] > 0f)
                    if (material == SaloonMaterial.MAPLE || material == SaloonMaterial.SPRUCE) {
                        for (rotor in bank.rotors) {
                            val d = kotlin.math.hypot(p[i] - rotor.pivot.x, p[i + 1] - rotor.pivot.y)
                            assertTrue(rotor.shaft.name, d > rotor.outside + 0.010f)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `the nine plain wheels and cylinder fit below the previous rotating triangle count`() {
        val rotors = BandClockwork.ALL.flatMap { it.rotors }
        val barrel = MusicBarrel.movingParts()
        assertEquals(9, rotors.size)
        assertEquals(11, rotors.size + barrel.size)
        assertTrue(rotors.sumOf { it.mesh().indexCount / 3 } + barrel.values.sumOf { it.indexCount / 3 } < 21_644)
    }
}
