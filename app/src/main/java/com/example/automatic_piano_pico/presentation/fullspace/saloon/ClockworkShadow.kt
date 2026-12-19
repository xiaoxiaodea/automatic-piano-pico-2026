package com.example.automatic_piano_pico.presentation.fullspace.saloon

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Prepared with the other band meshes on the scene loader. No frame-time rasterisation. */
class ClockworkShadow private constructor(
    val origin: V3,
    val patch: PreparedMesh,
    val mask: Bitmap,
) {
    companion object {
        fun prepare(): Map<BandClockwork.Rotor, ClockworkShadow> = buildMap {
            for (bank in BandClockwork.ALL) {
                for (rotor in bank.rotors) {
                    val projection = ClockworkShadowProjection(bank, rotor)
                    val name = "shadow_${bank.name}_${rotor.shaft.name}"
                    val size = projection.size
                    put(rotor, ClockworkShadow(
                        projection.origin,
                        PreparedMesh.from(name, projection.patch()),
                        ProceduralTextures.alphaBitmap(projection.pixels(), size, size),
                    ))
                }
            }
        }
    }
}

/**
 * Project the wheel silhouette onto the stepped bearing plate in cabinet space.
 * The projected centre stays still. Only the cut-out shape turns with the shaft.
 * The back of the rim is 9 mm behind the shaft plane. [InstrumentCase] puts the
 * enamel dial 23 mm behind it, the shallow bearing sockets 25.5 mm, the common
 * train plates 30 mm and the drum finial's wooden backboard 39 mm.
 */
internal class ClockworkShadowProjection(bank: BandClockwork, private val rotor: BandClockwork.Rotor) {
    private val main = rotor === bank.centre
    private val finial = !main && rotor !in bank.satellites
    private val faceDepth = if (main) 0.023f else 0.0255f
    private val outerDepth = if (finial) 0.039f else 0.030f
    private val rear = BandClockwork.THICKNESS / 2f
    private val light = SaloonLightPlan.APRON_LIGHTS.first { it.name == "apron_${bank.name}" }
    private val source = Rot3.aboutY(-bank.placement.yawDegrees).apply(light.position - bank.placement.position)
    private val ray = rotor.pivot - source
    private val divergence = (faceDepth - rear) / (-ray.z + rear).coerceAtLeast(0.10f)
    // The source is a broad bounce. Keep the contact core close to the wheel and let the
    // surrounding penumbra fall off before the raised bead around each group of teeth.
    private val shift = if (main) {
        min(0.009f, hypot(ray.x, ray.y) * divergence)
    } else {
        min(0.0055f, hypot(ray.x, ray.y) * divergence * 0.60f)
    }
    private val sigma = (light.sourceRadius * divergence * 0.34f).coerceIn(0.0018f, 0.0025f)
    private val magnification = 1f + 0.30f * divergence
    private val extent = rotor.outside * magnification + 0.012f
    val size = if (rotor.outside > 0.080f) 256 else 128
    val origin = rotor.pivot + V3(ray.x, ray.y, 0f).normalized() * shift + V3(0f, 0f, LIFT - faceDepth)

    /**
     * A flat annulus on the enamel. The smaller wheels have a second, recessed outer land
     * for the teeth. The slope starts beyond the entire stationary socket, including offset
     * and chord error, so no part of the patch slides through the shoulder as the wheel turns.
     */
    fun patch(): MeshBuilder = MeshBuilder().apply {
        val inner = 0.008f
        val shoulder = (rotor.outside - 0.011f + shift + 0.0003f) / cos(PI.toFloat() / SEGMENTS)
        val recess = faceDepth - outerDepth
        val bands = if (main) {
            listOf(inner to 0f, extent to 0f)
        } else {
            listOf(inner to 0f, shoulder to 0f, shoulder + 0.006f to recess, extent to recess)
        }
        fun ringPoint(i: Int, band: Pair<Float, Float>): V3 {
            val a = 2f * PI.toFloat() * (i % SEGMENTS) / SEGMENTS
            return V3(band.first * cos(a), band.first * sin(a), band.second)
        }
        fun uv(x: Float) = x / (2f * extent) + 0.5f
        for (i in 0 until SEGMENTS) {
            for (j in 1..bands.lastIndex) {
                val a = ringPoint(i, bands[j - 1])
                val b = ringPoint(i, bands[j])
                val c = ringPoint(i + 1, bands[j])
                val d = ringPoint(i + 1, bands[j - 1])
                quadUv(a, b, c, d, floatArrayOf(uv(a.x), uv(a.y), uv(b.x), uv(b.y), uv(c.x), uv(c.y), uv(d.x), uv(d.y)))
            }
        }
    }

    /** Android rows start at the top. UV zero is the lower edge of the patch. */
    fun pixels(): IntArray {
        val metresPerTexel = 2f * extent / size
        val coverage = silhouette(magnification / metresPerTexel)
        val tmp = FloatArray(coverage.size)
        val width = sigma / metresPerTexel
        val radius = ceil(3f * width).toInt()
        val kernel = FloatArray(2 * radius + 1) { i ->
            val x = (i - radius) / width
            exp(-0.5f * x * x)
        }
        val inv = 1f / kernel.sum()
        for (i in kernel.indices) kernel[i] *= inv
        // Convolve along contiguous rows both times. Each pass transposes its output.
        fun blur(src: FloatArray, dst: FloatArray) {
            for (y in 0 until size) {
                for (x in radius until size - radius) {
                    val first = y * size + x - radius
                    var value = 0f
                    for (k in kernel.indices) value += src[first + k] * kernel[k]
                    dst[x * size + y] = value
                }
            }
        }
        blur(coverage, tmp)
        blur(tmp, coverage)
        val pixels = IntArray(coverage.size)
        // Exclude the stationary shaft and its polished bush, even with the cast offset.
        val clear = 0.008f + shift
        val end = rotor.outside + if (finial) 0.004f else 0.008f
        for (y in 0 until size) {
            val dy = (y + 0.5f) * metresPerTexel - extent
            for (x in 0 until size) {
                val alpha = coverage[y * size + x]
                if (alpha <= 0f) continue
                val dx = (x + 0.5f) * metresPerTexel - extent
                val r = sqrt(dx * dx + dy * dy)
                val hubFade = ((r - clear) / 0.004f).coerceIn(0f, 1f)
                val edgeFade = ((end - r) / 0.003f).coerceIn(0f, 1f)
                val value = (alpha * hubFade * edgeFade * MAX_ALPHA + 0.5f).toInt()
                pixels[(size - y - 1) * size + x] = value shl 24
            }
        }
        return pixels
    }

    /**
     * Orthographic coverage of the actual teeth, web, spokes and hub. Union the front-facing
     * triangles before filtering so overlapping castings cannot darken one another.
     */
    private fun silhouette(scale: Float): FloatArray {
        val mesh = rotor.mesh()
        val p = mesh.positionsArray()
        val index = mesh.indexArray()
        val mask = FloatArray(size * size)
        for (i in p.indices step 3) {
            p[i] = p[i] * scale + (size - 1) * 0.5f
            p[i + 1] = p[i + 1] * scale + (size - 1) * 0.5f
        }
        for (i in index.indices step 3) {
            val a = index[i] * 3
            val b = index[i + 1] * 3
            val c = index[i + 2] * 3
            val ax = p[a]
            val ay = p[a + 1]
            val bx = p[b] - ax
            val by = p[b + 1] - ay
            val cx = p[c] - ax
            val cy = p[c + 1] - ay
            val area = bx * cy - by * cx
            if (area <= 1e-6f) continue
            // Every triangle lies inside the padded texture by construction.
            val left = ceil(minOf(ax, p[b], p[c])).toInt()
            val right = maxOf(ax, p[b], p[c]).toInt()
            val bottom = ceil(minOf(ay, p[b + 1], p[c + 1])).toInt()
            val top = maxOf(ay, p[b + 1], p[c + 1]).toInt()
            for (y in bottom..top) {
                val j = y * size
                for (x in left..right) {
                    val u = (x - ax) * cy - (y - ay) * cx
                    val v = bx * (y - ay) - by * (x - ax)
                    if (u >= -1e-4f && v >= -1e-4f && u + v <= area + 1e-4f) mask[j + x] = 1f
                }
            }
        }
        return mask
    }

    private companion object {
        const val SEGMENTS = 32
        const val LIFT = 0.0009f
        const val MAX_ALPHA = 156
    }
}
