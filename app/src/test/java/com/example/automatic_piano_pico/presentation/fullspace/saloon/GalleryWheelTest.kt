package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryWheelTest {
    private val pitch = 0.018849556f
    private val thickness = 0.013f

    @Test
    fun wheelEnvelopeAndCostAcrossTheFullToothRange() {
        var total = 0
        val sizes = 16..63
        for (n in sizes) {
            val wheel = GearWheel(n % 3, n, pitch)
            val mesh = GalleryWheel.build(wheel, thickness)
            val triangles = mesh.indexCount / 3
            total += triangles
            assertTrue("$n teeth cost $triangles triangles", triangles in 800..2400)
            assertTrue(mesh.indexArray().all { it in 0 until mesh.vertexCount })
            assertTrue(mesh.normalsArray().all { it.isFinite() })
            val p = mesh.positionsArray()
            var outer = 0f
            for (i in p.indices step 3) {
                val r = hypot(p[i], p[i + 1])
                outer = maxOf(outer, r)
                assertTrue(r in 0.008f..(wheel.radius + 0.0061f))
                assertTrue(abs(p[i + 2]) <= 0.011f)
            }
            assertEquals(wheel.radius + 0.0057f, outer, 1e-6f)
        }
        assertTrue("average ${total / sizes.count()} triangles", total / sizes.count() in 1000..1600)
    }

    @Test
    fun mainWheelsHaveStraightUnadornedSpokes() {
        for ((bank, count) in listOf(BandClockwork.DRUMS to 6, BandClockwork.XYLOPHONE to 8)) {
            val rotor = bank.centre
            val points = rotor.mesh().positionsArray()
            val step = 2 * PI / count
            val shoulders = Array(count) { mutableListOf<Double>() }
            for (k in points.indices step 3) {
                val x = points[k].toDouble()
                val y = points[k + 1].toDouble()
                val distance = hypot(x, y) / rotor.wheel.radius
                // Only the axle collar can stand proud of the rim.
                if (distance < 0.25) continue
                assertTrue(points[k + 2] <= BandClockwork.THICKNESS / 2f + 1e-6f)
                if (distance > 0.81) continue
                val angle = atan2(-x, y)
                val arm = kotlin.math.round(angle / step).toInt()
                shoulders[arm.mod(count)].add(angle - arm * step)
            }
            for (angles in shoulders) {
                assertTrue(angles.isNotEmpty())
                assertTrue(angles.all { abs(it) < step * 0.24 })
                assertEquals(-angles.min(), angles.max(), 1e-6)
            }
        }
    }

    /** Polar cross section of the actual back face, in the local radial and tangent axes. */
    private data class Point(val r: Double, val t: Double) {
        val angle get() = atan2(t, r)
        val length get() = hypot(r, t)
    }

    private inner class Profile(val teeth: Int) {
        val step = 2 * PI / teeth
        val radius = GearWheel(0, teeth, pitch).radius.toDouble()
        val tip: Point
        val root: Point

        init {
            val p = GalleryWheel.build(GearWheel(0, teeth, pitch), thickness).positionsArray()
            val edges = buildList<Point> {
                for (i in p.indices step 3) {
                    val point = Point(p[i + 1].toDouble(), -p[i].toDouble())
                    if (abs(p[i + 2] + thickness * 0.5f) < 1e-6f &&
                        point.length > radius - 0.008f && abs(point.angle) < step / 2) add(point)
                }
            }
            val right = edges.filter { it.angle >= 0 }
            tip = right.maxBy { it.length }
            root = right.minBy { it.length }
            // +Y bisects one tooth, including the ground tip.
            assertEquals(-tip.angle, edges.filter { it.angle < 0 }.maxBy { it.length }.angle, 1e-6)
            assertTrue(root.angle > tip.angle)
        }

        /** Distance from shaft centre to a ray's intersection with crest, flank or root land. */
        fun extent(angle: Double): Double {
            val a = abs(angle - step * kotlin.math.round(angle / step))
            if (a <= tip.angle) return tip.r / cos(a)
            if (a >= root.angle) return root.length * cos(step / 2 - root.angle) / cos(step / 2 - a)
            val dr = root.r - tip.r
            val dt = root.t - tip.t
            return (tip.r * dt - tip.t * dr) / (cos(a) * dt - sin(a) * dr)
        }
    }

    @Test
    fun opposingProfilesClearThroughTheMeshAtPitchRadiusSpacing() {
        for ((n, m) in listOf(16 to 16, 16 to 54, 54 to 16, 22 to 36, 34 to 48, 54 to 54, 28 to 17, 17 to 18, 38 to 23, 23 to 16)) {
            val driver = Profile(n)
            val driven = Profile(m)
            val spacing = driver.radius + driven.radius
            var clearance = Double.POSITIVE_INFINITY
            // Sweep the leading and trailing flanks from entry through release, turning the
            // partner in the opposite direction with the gap at the line of centres.
            for (i in -64..64) {
                val a = driver.step * i / 40
                val b = driven.step / 2 - a * n / m
                for (j in -30..30) {
                    val ray = a + driver.step * j / 60
                    val r = driver.extent(ray - a)
                    val x = spacing - r * cos(ray)
                    val y = -r * sin(ray)
                    clearance = minOf(clearance, hypot(x, y) - driven.extent(atan2(y, x) - b))
                }
            }
            assertTrue("$n and $m teeth, clearance $clearance", clearance in 0.0001..0.002)
        }
    }
}
