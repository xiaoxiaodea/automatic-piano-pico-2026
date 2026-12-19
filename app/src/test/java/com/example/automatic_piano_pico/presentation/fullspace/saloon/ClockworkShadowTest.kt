package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockworkShadowTest {
    @Test
    fun enamelWingHasOneChartWithNoGrainReversal() {
        val stand = MeshSet().also { BandClockwork.DRUMS.buildStand(it) }
        val m = stand.entries().getValue(SaloonMaterial.PETROL_ENAMEL)
        val p = m.positionsArray()
        val uv = m.uvArray()
        // Only the long wing spans the left pocket and the main bearing in one piece.
        val wing = (0 until m.patchCount).map { m.patchRange(it) }.single { v ->
            v.maxOf { p[it * 3] } - v.minOf { p[it * 3] } > 0.60f
        }
        for (i in wing) {
            assertEquals(p[3 * i], uv[2 * i] * m.tileU, 1e-5f)
            assertEquals(p[3 * i + 1], uv[2 * i + 1] * m.tileV, 1e-5f)
        }
    }

    @Test
    fun projectedAlphaPreservesTeethSpokesAndOpenWindows() {
        var texels = 0
        for (bank in BandClockwork.ALL) for (rotor in bank.rotors) {
            val stamp = ClockworkShadowProjection(bank, rotor)
            val pixels = stamp.pixels()
            val size = stamp.size
            texels += pixels.size
            assertEquals(size * size, pixels.size)
            assertTrue(pixels.all { it and 0xffffff == 0 && (it ushr 24) <= 156 })
            assertTrue(pixels.any { (it ushr 24) in 140..156 })
            assertTrue(pixels.any { (it ushr 24) in 15..75 })
            for (i in 0 until size) {
                assertEquals(0, pixels[i] or pixels[size * (size - 1) + i])
                assertEquals(0, pixels[i * size] or pixels[i * size + size - 1])
            }

            // Reconstruct UV scale from the receiver mesh. Sample the front of the wheel
            // from +Y towards -X, including odd tooth counts that reveal a flipped image.
            val patch = stamp.patch()
            val extent = patch.positionsArray()[0] / (2f * patch.uvArray()[0] - 1f)
            fun alpha(radius: Float, angle: Double = 0.0): Int {
                val x = ((0.5 - radius * sin(angle) / (2 * extent)) * size).toInt()
                val y = ((0.5 - radius * cos(angle) / (2 * extent)) * size).toInt()
                return pixels[y * size + x] ushr 24
            }
            val n = rotor.wheel.teeth
            val label = "${bank.name} ${rotor.shaft.name}"
            val arms = if (n < 28) 5 else if (n < 56) 6 else 8
            val root = rotor.wheel.radius - 1.20f * rotor.wheel.pitch / PI.toFloat()
            val inside = root - (rotor.wheel.radius * 0.103f).coerceIn(0.0075f, 0.016f)
            val hub = 0.012f + 0.092f * rotor.wheel.radius
            val web = (inside + hub) / 2f
            assertEquals(label, 0, alpha(0f))
            assertTrue(label, alpha(web) > 55)
            assertTrue(label, alpha(web, PI / arms) < 10)
            assertTrue(label, alpha((inside + root) / 2f) > 55)
            val tooth = (root + rotor.outside) / 2f
            assertTrue(label, alpha(tooth) - alpha(tooth, PI / n) > 35)
        }
        assertTrue("shadow texture budget exceeded", texels <= 350_000)
    }

    @Test
    fun patchesStayOnTheirReceiversThroughoutRotation() {
        var count = 0
        for (bank in BandClockwork.ALL) {
            val fixtures = MeshSet().also { bank.buildStand(it) }.entries()
            val apron = SaloonLightPlan.APRON_LIGHTS.first { it.name == "apron_${bank.name}" }
            val source = Rot3.aboutY(-bank.placement.yawDegrees).apply(apron.position - bank.placement.position)
            for (rotor in bank.rotors) {
                count++
                val main = rotor === bank.centre
                val pivot = rotor.pivot
                val stamp = ClockworkShadowProjection(bank, rotor)
                val offset = stamp.origin - pivot
                val shift = hypot(offset.x, offset.y)
                val limit = if (main) 0.00901f else 0.00551f
                assertTrue(shift in 0.001f..limit)
                assertTrue(offset.x * (source.x - pivot.x) + offset.y * (source.y - pivot.y) < 0f)

                // The central hub has an enamel cap too. Only the receiver is behind the shaft.
                val material = if (main) SaloonMaterial.PETROL_ENAMEL else SaloonMaterial.EBONY_TRIM
                val face = fixtures.getValue(material).positionsArray()
                val z = (face.indices step 3).filter {
                    face[it + 2] < pivot.z && abs(face[it] - pivot.x) < 1e-5f && abs(face[it + 1] - pivot.y) < 1e-5f
                }.maxOf { face[it + 2] }
                assertEquals(0.0009f, stamp.origin.z - z, 1e-5f)
                val rear = if (rotor in bank.satellites) 0.030f else 0.039f
                val mesh = stamp.patch()
                val points = mesh.positionsArray()
                val uv = mesh.uvArray()
                assertTrue(mesh.indexCount / 3 <= 192)
                assertTrue(uv.all { it in 0f..1f })
                for (i in points.indices step 3) {
                    val r = hypot(points[i], points[i + 1])
                    val depth = offset.z + points[i + 2]
                    assertTrue(depth < -BandClockwork.THICKNESS * 0.5f - 0.01f)
                    assertTrue(depth > -rear + 0.0008f)
                    if (points[i + 2] < -0.0001f) {
                        // Even the nearest point on a chord cannot sweep under the socket.
                        assertTrue(r * cos(PI / 32) - shift > rotor.outside - 0.011f)
                    }
                    val c = stamp.origin
                    assertTrue(c.x - r > bank.bounds.left && c.x + r < bank.bounds.right)
                    assertTrue(c.y - r > bank.bounds.bottom && c.y + r < bank.bounds.top)
                }
            }
        }
        assertEquals(9, count)
    }
}
