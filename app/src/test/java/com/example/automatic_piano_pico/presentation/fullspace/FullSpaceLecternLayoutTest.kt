package com.example.automatic_piano_pico.presentation.fullspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FullSpaceLecternLayoutTest {
    @Test
    fun `lectern faces the listener and leans back like a music stand`() {
        val q = FullSpaceLecternLayout.rotation()
        // Rotate the panel's front normal (+Z) by q.
        val (nx, ny, nz) = rotate(q.x, q.y, q.z, q.w, 0f, 0f, 1f)
        val p = FullSpaceLecternLayout.POSITION
        val toListenerX = -p.x
        val toListenerZ = -p.z
        val length = kotlin.math.sqrt(toListenerX * toListenerX + toListenerZ * toListenerZ)

        assertEquals(1f, nx * nx + ny * ny + nz * nz, 1e-4f)
        assertTrue("normal tilts upward toward the eyes", ny > 0.3f)
        val horizontal = kotlin.math.sqrt(nx * nx + nz * nz)
        val cosine = (nx * toListenerX + nz * toListenerZ) / (horizontal * length)
        assertTrue("normal points horizontally at the listener", cosine > 0.99f)
    }

    @Test
    fun `lectern stays below eye level and clear of the piano`() {
        val p = FullSpaceLecternLayout.POSITION
        assertTrue(p.y in 0.9f..1.2f)
        assertTrue(p.x > 0.4f)
        assertTrue(p.z > -1.2f)
    }

    /**
     * Seen from the guest's eye, no part of the lectern may cover the piano case or the
     * xylophone machine. [FullSpaceLecternLayout.POSITION] is the panel's top-edge centre; the
     * panel hangs from it along its own down axis, so sample the top edge and the panel below it
     * for widths up to 0.6 m and heights up to 0.6 m (generous for the 600 dp lectern).
     */
    @Test
    fun `lectern stays clear of the piano and the xylophone from the guest's eye`() {
        val q = FullSpaceLecternLayout.rotation()
        val p = FullSpaceLecternLayout.POSITION
        val (rx, ry, rz) = rotate(q.x, q.y, q.z, q.w, 1f, 0f, 0f)
        val (dx, dy, dz) = rotate(q.x, q.y, q.z, q.w, 0f, -1f, 0f)
        // Piano case: right side x = 0.82 m with the key arms' front at z = -1.46 m, standing on
        // the floor. Xylophone machine: its nearest foot, the lowest point of its silhouette, is
        // at about (1.68, 0, -1.26).
        val pianoRightAzimuth = azimuth(0.82f, -1.46f)
        val pianoLowestElevation = elevation(0f, 0f, -1.46f)
        val xylophoneLowestElevation = elevation(1.68f, 0f, -1.26f)
        var halfWidth = 0f
        while (halfWidth <= 0.30f + 1e-4f) {
            for (side in listOf(-1f, 1f)) {
                var down = 0f
                while (down <= 0.60f + 1e-4f) {
                    val x = p.x + side * halfWidth * rx + down * dx
                    val y = p.y + side * halfWidth * ry + down * dy
                    val z = p.z + side * halfWidth * rz + down * dz
                    val az = azimuth(x, z)
                    val el = elevation(x, y, z)
                    val at = "w=$halfWidth side=$side down=$down az=$az el=$el"
                    assertTrue(
                        "right of the piano case or below it: $at",
                        az > pianoRightAzimuth + 1.5f || el < pianoLowestElevation - 1.5f,
                    )
                    assertTrue(
                        "below the xylophone machine: $at",
                        el < xylophoneLowestElevation - 1.5f,
                    )
                    down += 0.05f
                }
            }
            halfWidth += 0.05f
        }
    }

    /** Degrees to the right of straight ahead (-Z) from the guest at the origin. */
    private fun azimuth(
        x: Float,
        z: Float,
    ): Float = Math.toDegrees(kotlin.math.atan2(x.toDouble(), -z.toDouble())).toFloat()

    /** Degrees above the guest's eye level (eye 1.6 m above the floor at the origin). */
    private fun elevation(
        x: Float,
        y: Float,
        z: Float,
    ): Float =
        Math.toDegrees(
            kotlin.math.atan2((y - GUEST_EYE_HEIGHT).toDouble(), kotlin.math.hypot(x.toDouble(), z.toDouble())),
        ).toFloat()

    private companion object {
        const val GUEST_EYE_HEIGHT = 1.6f
    }

    private fun rotate(
        qx: Float,
        qy: Float,
        qz: Float,
        qw: Float,
        vx: Float,
        vy: Float,
        vz: Float,
    ): Triple<Float, Float, Float> {
        // v' = v + 2w(q×v) + 2q×(q×v)
        val cx = qy * vz - qz * vy
        val cy = qz * vx - qx * vz
        val cz = qx * vy - qy * vx
        val ccx = qy * cz - qz * cy
        val ccy = qz * cx - qx * cz
        val ccz = qx * cy - qy * cx
        return Triple(
            vx + 2f * (qw * cx + ccx),
            vy + 2f * (qw * cy + ccy),
            vz + 2f * (qw * cz + ccz),
        )
    }
}
