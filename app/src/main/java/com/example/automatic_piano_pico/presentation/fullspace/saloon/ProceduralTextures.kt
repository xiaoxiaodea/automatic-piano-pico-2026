package com.example.automatic_piano_pico.presentation.fullspace.saloon

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Linear-ish sRGB colour used while painting textures. */
data class Rgb(
    val r: Float,
    val g: Float,
    val b: Float,
) {
    fun mix(o: Rgb, t: Float): Rgb {
        val k = t.coerceIn(0f, 1f)
        return Rgb(r + (o.r - r) * k, g + (o.g - g) * k, b + (o.b - b) * k)
    }

    fun toArgb(): Int {
        fun c(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }
}

/** The painted environment map for image-based lighting, cached on disk. */
object ProceduralTextures {
    /**
     * Equirectangular environment for image-based lighting: a dark brick-and-iron room, small
     * bright lamp spots and a cool night window. Mostly dark and neutral, so reflections show as
     * crisp highlights instead of an orange wash. Kept low-frequency, so its exact orientation
     * convention does not matter.
     */
    fun saloonEnvironment(
        width: Int,
        height: Int,
    ): Bitmap {
        val pixels = IntArray(width * height)
        val floor = Rgb(0.10f, 0.075f, 0.055f)
        val wall = Rgb(0.13f, 0.085f, 0.07f)
        val wainscot = Rgb(0.07f, 0.065f, 0.06f)
        val ceiling = Rgb(0.05f, 0.042f, 0.036f)
        val lamp = Rgb(1.0f, 0.86f, 0.66f)
        val window = Rgb(0.10f, 0.16f, 0.30f)
        val lamps = listOf(0.25f to 0.30f, 0.50f to 0.27f, 0.78f to 0.30f, 0.05f to 0.33f)
        for (y in 0 until height) {
            val v = y.toFloat() / height
            val base =
                when {
                    v < 0.30f -> ceiling.mix(wall, v / 0.30f)
                    v < 0.52f -> wall
                    v < 0.62f -> wainscot
                    else -> wainscot.mix(floor, (v - 0.62f) / 0.38f)
                }
            for (x in 0 until width) {
                val u = x.toFloat() / width
                var c = base
                for ((lu, lv) in lamps) {
                    val du = wrapDistance(u, lu) * 2f
                    val dv = v - lv
                    val d2 = du * du + dv * dv
                    c = c.mix(lamp, exp(-d2 / 0.0009f) + 0.12f * exp(-d2 / 0.012f))
                }
                val wu = wrapDistance(u, 0.62f)
                if (wu < 0.05f && v in 0.36f..0.5f) c = c.mix(window, 0.75f)
                pixels[y * width + x] = c.toArgb()
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /**
     * One two-foot tile of a pressed-tin ceiling (1890s pattern): a raised rim and bead frame, a
     * flat field, and a centre medallion of a boss, a bead ring, eight petals and a ring of studs.
     * Returns either the painted colour (cream paint darkened with grime in the hollows) or the
     * tangent-space normal map of the same relief. Tiles seamlessly.
     */
    fun pressedTin(size: Int, normal: Boolean): Bitmap = bitmap(pressedTinPixels(size, normal), size)

    /** Pixels of [pressedTin], ARGB rows from the top; pure Kotlin so the offline bake can paint it too. */
    fun pressedTinPixels(size: Int, normal: Boolean): IntArray {
        val h = FloatArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                h[y * size + x] = tinHeight((x + 0.5f) / size, (y + 0.5f) / size)
            }
        }
        val pixels = IntArray(size * size)
        val strength = 6f
        for (y in 0 until size) {
            for (x in 0 until size) {
                val i = y * size + x
                if (normal) {
                    val dx = (h[y * size + (x + 1) % size] - h[y * size + (x - 1 + size) % size]) * size / 2f / size
                    val dy = (h[((y + 1) % size) * size + x] - h[((y - 1 + size) % size) * size + x]) * size / 2f / size
                    var nx = -dx * strength * size / 64f
                    var ny = dy * strength * size / 64f
                    var nz = 1f
                    val l = sqrt(nx * nx + ny * ny + nz * nz)
                    nx /= l
                    ny /= l
                    nz /= l
                    pixels[i] = Rgb(nx * 0.5f + 0.5f, ny * 0.5f + 0.5f, nz * 0.5f + 0.5f).toArgb()
                } else {
                    // Mostly one cream: the relief reads through the normal map. Bright rims on a
                    // dark field baked into a thin light grid seen from across the hall.
                    val v = h[i]
                    val grime = 0.74f + 0.26f * v
                    pixels[i] = Rgb(0.86f * grime, 0.80f * grime, 0.66f * grime).toArgb()
                }
            }
        }
        return pixels
    }

    /**
     * Printed wallpaper of the concept art: faded ochre palmettes on matte russet paper
     * (`#783F31`) in a half-drop repeat, two motifs per tile, with faint paper mottling. Tiles.
     * The ink is only about one and a half times the paper's brightness: brighter, the motifs
     * glowed in the dark room as if lit from inside.
     */
    fun wallpaper(size: Int): Bitmap = bitmap(wallpaperPixels(size), size)

    /** Pixels of [wallpaper], ARGB rows from the top; pure Kotlin so the offline bake can paint it too. */
    fun wallpaperPixels(size: Int): IntArray {
        val paper = Rgb(0.47f, 0.25f, 0.19f)
        val ink = Rgb(0.55f, 0.36f, 0.215f)
        val pixels = IntArray(size * size)
        val aa = 1.5f / size
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = (x + 0.5f) / size
                val v = (y + 0.5f) / size
                // Half-drop: motifs at (¼, ¼) and (¾, ¾), each in a half-tile cell.
                var coverage = 0f
                for ((cx, cy) in listOf(0.25f to 0.25f, 0.75f to 0.75f, 0.25f to 1.25f, 0.75f to -0.25f, 1.25f to 0.75f, -0.25f to 0.25f)) {
                    val px = (u - cx) * 2f
                    val py = (cy - v) * 2f
                    coverage = max(coverage, palmette(px, py, aa * 2f))
                }
                val mottle = 0.94f + 0.06f * hashNoise(x / 9, y / 9) + 0.02f * sin(x * 0.9f)
                val base = Rgb(paper.r * mottle, paper.g * mottle, paper.b * mottle)
                val inked = ink.mix(Rgb(0.5f, 0.32f, 0.2f), 0.4f * hashNoise(x / 3 + 7, y / 3))
                pixels[y * size + x] = base.mix(inked, 0.85f * coverage).toArgb()
            }
        }
        return pixels
    }

    private data class V3f(
        val x: Float,
        val y: Float,
    )

    /** Coverage (0..1) of a palmette (anthemion) centred in a unit cell at (x, y) ∈ [-1, 1]. */
    private fun palmette(
        x: Float,
        y: Float,
        soft: Float,
    ): Float {
        fun ellipse(
            cx: Float,
            cy: Float,
            rx: Float,
            ry: Float,
            degrees: Float = 0f,
        ): Float {
            val a = Math.toRadians(degrees.toDouble()).toFloat()
            val dx = x - cx
            val dy = y - cy
            val lx = dx * cos(a) + dy * sin(a)
            val ly = -dx * sin(a) + dy * cos(a)
            val d = (sqrt((lx / rx) * (lx / rx) + (ly / ry) * (ly / ry)) - 1f) * min(rx, ry)
            return 1f - smoothstep(-soft, soft, d)
        }
        // Seven petals fanning up from the base, longest in the middle, each leaning outward.
        val base = V3f(0f, -0.2f)
        var c = 0f
        val angles = floatArrayOf(0f, 24f, 48f, 72f)
        val lengths = floatArrayOf(0.5f, 0.42f, 0.32f, 0.22f)
        val widths = floatArrayOf(0.075f, 0.065f, 0.052f, 0.04f)
        for (k in angles.indices) {
            for (side in if (k == 0) floatArrayOf(1f) else floatArrayOf(-1f, 1f)) {
                val theta = Math.toRadians((side * angles[k]).toDouble()).toFloat()
                val reach = 0.07f + lengths[k] / 2f
                c = max(c, ellipse(base.x + sin(theta) * reach, base.y + cos(theta) * reach, widths[k], lengths[k] / 2f, -side * angles[k]))
            }
        }
        // Scrolled base: a crescent cup, two curled volutes and a bead below.
        c = max(c, ellipse(0f, -0.2f, 0.16f, 0.05f) * (1f - ellipse(0f, -0.17f, 0.12f, 0.04f)))
        c = max(c, ellipse(-0.16f, -0.27f, 0.045f, 0.045f))
        c = max(c, ellipse(0.16f, -0.27f, 0.045f, 0.045f))
        c = max(c, ellipse(0f, -0.33f, 0.035f, 0.035f))
        return c
    }

    private fun hashNoise(
        x: Int,
        y: Int,
    ): Float {
        var h = x * 374_761_393 + y * 668_265_263
        h = (h xor (h ushr 13)) * 1_274_126_177
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 65_535f
    }

    private fun tinHeight(
        u: Float,
        v: Float,
    ): Float {
        val x = u - 0.5f
        val y = v - 0.5f
        val box = max(abs(x), abs(y))
        var h = 0.3f
        h = max(h, smoothstep(0.455f, 0.475f, box) * 0.85f)
        h = max(h, bead(box, 0.43f, 0.011f) * 0.75f)
        h = max(h, bead(box, 0.36f, 0.007f) * 0.6f)
        val r = sqrt(x * x + y * y)
        if (r < 0.065f) h = max(h, 0.3f + 0.65f * sqrt(1f - (r / 0.065f) * (r / 0.065f)))
        h = max(h, bead(r, 0.1f, 0.011f) * 0.8f)
        val a = atan2(y, x)
        val lobe = (0.5f + 0.5f * cos(8f * a)).let { it * it }
        val petal = 0.13f + 0.15f * lobe
        if (r in 0.12f..petal) h = max(h, 0.3f + 0.35f * smoothstep(petal, petal - 0.02f, r) * smoothstep(0.12f, 0.135f, r))
        val stud = 2f * PI.toFloat() / 16f
        val nearest = Math.round(a / stud) * stud
        val sx = 0.33f * cos(nearest)
        val sy = 0.33f * sin(nearest)
        val ds = sqrt((x - sx) * (x - sx) + (y - sy) * (y - sy))
        if (ds < 0.016f) h = max(h, 0.3f + 0.45f * sqrt(1f - (ds / 0.016f) * (ds / 0.016f)))
        for (cx in listOf(-0.5f, 0.5f)) {
            for (cy in listOf(-0.5f, 0.5f)) {
                val dc = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
                if (dc < 0.05f) h = max(h, 0.85f + 0.15f * sqrt(1f - (dc / 0.05f) * (dc / 0.05f)))
            }
        }
        return h
    }

    private fun bead(
        d: Float,
        center: Float,
        width: Float,
    ): Float {
        val t = (d - center) / width
        return exp(-t * t)
    }

    private fun smoothstep(
        e0: Float,
        e1: Float,
        x: Float,
    ): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // ---- Ageing ------------------------------------------------------------------------------

    /** Tileable value noise with [period] cells across the tile, smooth-interpolated, 0..1. */
    private fun valueNoise(
        u: Float,
        v: Float,
        period: Int,
        seed: Int,
    ): Float {
        val x = u * period
        val y = v * period
        val x0 = kotlin.math.floor(x).toInt()
        val y0 = kotlin.math.floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        fun h(
            ix: Int,
            iy: Int,
        ) = hashNoise(Math.floorMod(ix, period) + seed * 977, Math.floorMod(iy, period) + seed * 389)
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val a = h(x0, y0) + (h(x0 + 1, y0) - h(x0, y0)) * sx
        val b = h(x0, y0 + 1) + (h(x0 + 1, y0 + 1) - h(x0, y0 + 1)) * sx
        return a + (b - a) * sy
    }

    private fun fbm(
        u: Float,
        v: Float,
        basePeriod: Int,
        octaves: Int,
        seed: Int,
    ): Float {
        var sum = 0f
        var amp = 0.5f
        var norm = 0f
        var p = basePeriod
        for (o in 0 until octaves) {
            sum += amp * valueNoise(u, v, p, seed + o * 31)
            norm += amp
            amp *= 0.5f
            p *= 2
        }
        return sum / norm
    }

    /**
     * Pores follow the same wear masks as the diffuse and roughness. A rough patch sits
     * slightly lower. V increases up the surface, opposite to the bitmap's row numbers.
     * Wrapped central differences keep a tile's normal continuous at both edges.
     */
    fun reliefPixels(roughness: IntArray, size: Int, gainU: Float, gainV: Float): IntArray {
        require(roughness.size == size * size)
        fun at(x: Int, y: Int) = roughness[((y + size) % size) * size + (x + size) % size] and 255
        return IntArray(roughness.size) { i ->
            val x = i % size
            val y = i / size
            val a = (at(x + 1, y) - at(x - 1, y)) * gainU / 255f
            val b = (at(x, y - 1) - at(x, y + 1)) * gainV / 255f
            val k = 0.5f / sqrt(1f + a * a + b * b)
            Rgb(0.5f + k * a, 0.5f + k * b, 0.5f + k).toArgb()
        }
    }

    /** Reuse the cached mask to avoid a second pass of procedural noise on first launch. */
    fun relief(mask: Bitmap, gainU: Float, gainV: Float): Bitmap {
        val size = mask.width
        val source = IntArray(size * size)
        mask.getPixels(source, 0, size, 0, 0, size, size)
        return bitmap(reliefPixels(source, size, gainU, gainV), size)
    }

    /** Close, pale grain of quarter-sawn action wood, without the wall panels' rails and joints. */
    fun maplePixels(size: Int): IntArray =
        IntArray(size * size) { i ->
            val u = (i % size).toFloat() / size
            val v = (i / size).toFloat() / size
            val bend = 0.022f * (fbm(u, v, 3, 3, 107) - 0.5f)
            val fibre = anisotropicNoise(u, v + bend, 5, 98, 103)
            val curl = anisotropicNoise(u, v + bend, 12, 4, 101)
            val rings = smoothstep(0.66f, 0.93f, anisotropicNoise(u, v + bend, 3, 32, 105))
            Rgb(0.65f, 0.42f, 0.24f).mix(Rgb(0.92f, 0.76f, 0.53f), 0.22f + 0.38f * curl + 0.32f * fibre - 0.3f * rings).toArgb()
        }

    /** Unbleached paper seen on the winding, both leaders and the tracker window. */
    fun paperPixels(size: Int): IntArray =
        IntArray(size * size) { i ->
            val u = (i % size).toFloat() / size
            val v = (i / size).toFloat() / size
            val pulp = fbm(u, v, 9, 3, 117)
            val fibre = anisotropicNoise(u, v, 165, 43, 119)
            Rgb(0.69f, 0.59f, 0.44f).mix(Rgb(0.86f, 0.81f, 0.69f), 0.18f + 0.35f * pulp + 0.29f * fibre).toArgb()
        }

    /**
     * Wear on old metal, as a neutral colour map (tinted per metal by its material) and a
     * roughness map: tarnish in broad dull patches, darker grime in fine mottling, a scatter of
     * pits, and fine polishing scratches where the metal is still bright. Tiles seamlessly.
     */
    fun metalWear(size: Int, roughnessMap: Boolean, seed: Int = 7): Bitmap = bitmap(metalWearPixels(size, roughnessMap, seed), size)

    /** Pixels of [metalWear], ARGB rows from the top; pure Kotlin so the offline bake can paint it too. */
    fun metalWearPixels(size: Int, roughnessMap: Boolean, seed: Int = 7): IntArray {
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val v = y.toFloat() / size
                val tarnish = smoothstep(0.38f, 0.66f, fbm(u, v, 4, 4, seed))
                val grime = fbm(u, v, 24, 3, seed + 11)
                val pit = if (hashNoise(x * 3 + seed, y * 5) > 0.9965f) 1f else 0f
                // Brushing follows the part, with finer cross-scuffs in the polished areas.
                val streak = anisotropicNoise(u, v, 10, 312, seed + 3)
                val scratch = smoothstep(0.78f, 0.94f, streak) * (1f - tarnish)
                if (roughnessMap) {
                    val r = 0.29f + 0.23f * tarnish + 0.09f * grime - 0.07f * scratch + 0.24f * pit
                    pixels[y * size + x] = Rgb(r, r, r).toArgb()
                } else {
                    val l = (1f - 0.30f * tarnish) * (0.87f + 0.15f * grime) * (1f - 0.48f * pit) + 0.08f * scratch
                    // Tarnish greys and greens the colour a touch before the material tint is applied.
                    pixels[y * size + x] = Rgb(l * (1f - 0.08f * tarnish), l, l * (1f - 0.18f * tarnish)).toArgb()
                }
            }
        }
        return pixels
    }

    /**
     * Old ivory key tops: cream yellowed unevenly toward the back and edges, the fine parallel
     * grain of real ivory, a darker dirt line where the key meets its neighbour, and a hairline
     * crack or two. [seed] gives each group of keys its own ageing.
     */
    fun agedIvory(size: Int, seed: Int): Bitmap = bitmap(agedIvoryPixels(size, seed), size)

    /** Pixels of [agedIvory], ARGB rows from the top; pure Kotlin so the offline bake can paint it too. */
    fun agedIvoryPixels(size: Int, seed: Int): IntArray {
        val pixels = IntArray(size * size)
        val fresh = Rgb(0.92f, 0.90f, 0.84f)
        val yellowed = Rgb(0.80f, 0.72f, 0.58f)
        val crackX = 0.2f + 0.6f * hashNoise(seed, 3)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val v = y.toFloat() / size
                // U runs along the key, V across it; the key's sides fall at v = 0.5 (the tile wraps).
                val tone = 0.2f + 0.65f * fbm(u, v, 3, 3, seed)
                val grain = 0.5f + 0.5f * sin((v * 40f + 1.5f * fbm(u, v, 6, 2, seed + 5)) * 2f * PI.toFloat())
                var c = fresh.mix(yellowed, tone).mix(Rgb(0.74f, 0.66f, 0.5f), 0.14f * grain)
                c = c.mix(Rgb(0.42f, 0.34f, 0.24f), 0.55f * (1f - smoothstep(0f, 0.07f, abs(v - 0.5f))))
                val crack = 1f - smoothstep(0f, 0.012f, abs(v - crackX - 0.05f * sin(u * 9f + seed)))
                if (u in 0.15f..0.45f) c = c.mix(Rgb(0.4f, 0.32f, 0.22f), 0.16f * crack)
                pixels[y * size + x] = c.toArgb()
            }
        }
        return pixels
    }

    /** Pressed wool felt: soft fibre mottling and a few faded, dusty patches. Neutral, tinted per use. */
    fun felt(size: Int): Bitmap = bitmap(feltPixels(size), size)

    /** Pixels of [felt], ARGB rows from the top; pure Kotlin so the offline bake can paint it too. */
    fun feltPixels(size: Int): IntArray {
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val v = y.toFloat() / size
                val fibre = 0.86f + 0.14f * fbm(u, v, 48, 3, 21)
                val faded = smoothstep(0.55f, 0.8f, fbm(u, v, 3, 3, 23))
                val l = fibre * (1f + 0.25f * faded)
                pixels[y * size + x] = Rgb(l * (1f + 0.05f * faded), l, l * (1f - 0.04f * faded)).toArgb()
            }
        }
        return pixels
    }

    /**
     * Old mahogany veneer for the piano case and the band's woodwork, the grain running along U
     * (the way the mesh builder lays U along a part's length): long, slightly wandering grain
     * lines with darker latewood, fine open pores, broad changes of tone from leaf to leaf of the
     * veneer, and smoke grime in the hollows. Tiles seamlessly, so long parts read as one board.
     * With [roughnessMap], the satin finish instead: duller in the grime and pores, rubbed to a
     * soft sheen elsewhere. [turned] swaps the axes, for lathe-turned parts whose grain runs
     * along their V (legs).
     */
    fun veneer(size: Int, roughnessMap: Boolean, turned: Boolean = false): Bitmap = bitmap(veneerPixels(size, roughnessMap, turned), size)

    /** Pixels of [veneer], ARGB rows from the top; pure Kotlin so the offline bake can paint it too. */
    fun veneerPixels(size: Int, roughnessMap: Boolean, turned: Boolean = false): IntArray {
        val pixels = IntArray(size * size)
        // Ribbon mahogany. Broad, undulating bands catch the light under thin shellac.
        val light = Rgb(0.46f, 0.235f, 0.128f)
        val deep = Rgb(0.16f, 0.066f, 0.037f)
        val grimeColour = Rgb(0.07f, 0.045f, 0.032f)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = (if (turned) y else x).toFloat() / size
                val v = (if (turned) x else y).toFloat() / size
                // Grain lines across V, wandering slowly along U; an integer count keeps the tile seamless.
                val wander = fbm(u, v, 2, 3, 81)
                val figure = fbm(u, v, 5, 2, 83)
                val curl = sin(2f * PI.toFloat() * (u * 2f + v * 3f + wander + figure * 0.4f))
                val ribbon = 0.5f + 0.5f * sin(2f * PI.toFloat() * (v * 8f + wander + 0.18f * curl))
                val line = v * 34f + 2.9f * wander + 0.6f * figure + 0.48f * curl
                val f = line - kotlin.math.floor(line)
                val late = smoothstep(0.5f, 0.8f, f) * (1f - smoothstep(0.86f, 0.99f, f))
                val pore = smoothstep(0.62f, 0.9f, anisotropicNoise(u, v, 12, 220, 85))
                val leaf = fbm(u, v, 3, 3, 87)
                val grime = smoothstep(0.52f, 0.82f, fbm(u, v, 4, 4, 89))
                // Age: broad patches where the varnish has worn thin and dull, and fine scratches
                // across the grain from decades of glasses, sleeves and dusters.
                val worn = smoothstep(0.55f, 0.8f, fbm(u, v, 2, 2, 93))
                val scratch = smoothstep(0.88f, 0.97f, anisotropicNoise(u, v, 150, 7, 95)) * (0.4f + 0.6f * fbm(u, v, 6, 2, 97))
                if (roughnessMap) {
                    val r = 0.315f + 0.075f * ribbon + 0.11f * grime + 0.12f * pore + 0.042f * late + 0.15f * worn + 0.19f * scratch
                    pixels[y * size + x] = Rgb(r, r, r).toArgb()
                } else {
                    var c = deep.mix(light, 0.12f + 0.62f * leaf + 0.25f * ribbon)
                    c = c.mix(deep, 0.39f * late)
                    c = c.mix(grimeColour, 0.3f * pore + 0.45f * grime)
                    c = c.mix(Rgb(0.3f, 0.21f, 0.15f), 0.32f * worn + 0.4f * scratch)
                    pixels[y * size + x] = c.toArgb()
                }
            }
        }
        return pixels
    }

    /**
     * A calfskin drum head, the whole head on one image (centre at the middle, rim at the edge):
     * cloudy cream hide with darker blotches and fibre, a darker greyed patch worn by the beater
     * at the centre, and the collar darkened where the skin wraps over the bearing edge. With
     * [roughnessMap]: a dry, matte hide, polished smoother where it is struck.
     */
    fun calfskin(size: Int, roughnessMap: Boolean): Bitmap = bitmap(calfskinPixels(size, roughnessMap), size)

    /** Pixels of [calfskin], ARGB rows from the top; pure Kotlin so the offline bake can paint it too. */
    fun calfskinPixels(size: Int, roughnessMap: Boolean): IntArray {
        val pixels = IntArray(size * size)
        val pale = Rgb(0.82f, 0.73f, 0.56f)
        val tawny = Rgb(0.66f, 0.53f, 0.35f)
        val worn = Rgb(0.46f, 0.37f, 0.26f)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val u = (x + 0.5f) / size
                val v = (y + 0.5f) / size
                val r = sqrt((u - 0.5f) * (u - 0.5f) + (v - 0.5f) * (v - 0.5f)) * 2f
                val mottle = fbm(u, v, 4, 4, 91)
                val fibre = fbm(u, v, 40, 2, 93)
                val blotch = smoothstep(0.6f, 0.78f, fbm(u, v, 7, 3, 95))
                val struck = exp(-(r / 0.26f) * (r / 0.26f)) * (0.7f + 0.3f * mottle)
                val collar = smoothstep(0.78f, 0.97f, r)
                if (roughnessMap) {
                    val rough = 0.7f + 0.14f * mottle + 0.06f * collar - 0.3f * struck
                    pixels[y * size + x] = Rgb(rough, rough, rough).toArgb()
                } else {
                    var c = pale.mix(tawny, 0.15f + 0.7f * mottle)
                    c = c.mix(tawny, 0.45f * blotch)
                    val k = 0.94f + 0.1f * fibre
                    c = Rgb(c.r * k, c.g * k, c.b * k)
                    c = c.mix(worn, 0.5f * struck + 0.55f * collar)
                    pixels[y * size + x] = c.toArgb()
                }
            }
        }
        return pixels
    }

    /**
     * Value noise with [cellsU] cells along U and [cellsV] across V (streaks along U when
     * cellsV is much larger), tileable, 0..1.
     */
    private fun anisotropicNoise(
        u: Float,
        v: Float,
        cellsU: Int,
        cellsV: Int,
        seed: Int,
    ): Float {
        val x = u * cellsU
        val y = v * cellsV
        val x0 = kotlin.math.floor(x).toInt()
        val y0 = kotlin.math.floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        fun h(
            ix: Int,
            iy: Int,
        ) = hashNoise(Math.floorMod(ix, cellsU) + seed * 977, Math.floorMod(iy, cellsV) + seed * 389)
        val sx = fx * fx * (3f - 2f * fx)
        val sy = fy * fy * (3f - 2f * fy)
        val a = h(x0, y0) + (h(x0 + 1, y0) - h(x0, y0)) * sx
        val b = h(x0, y0 + 1) + (h(x0 + 1, y0 + 1) - h(x0, y0 + 1)) * sx
        return a + (b - a) * sy
    }

    private fun bitmap(
        pixels: IntArray,
        size: Int,
    ): Bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)

    // ---- Air and light -------------------------------------------------------------------------

    /**
     * A soft puff of smoke for additive haze sprites: a cloudy blob in both colour and alpha that
     * falls to black well inside the square, so no sprite edge can ever show, whichever of the two
     * channels the renderer uses.
     */
    fun puffPixels(
        size: Int,
        seed: Int,
    ): IntArray =
        IntArray(size * size) { i ->
            val x = (i % size + 0.5f) / size * 2f - 1f
            val y = (i / size + 0.5f) / size * 2f - 1f
            val r = sqrt(x * x + y * y)
            val cloud = 0.45f + 0.55f * fbm(x * 0.5f + 0.5f, y * 0.5f + 0.5f, 3, 4, seed)
            val a = (1f - smoothstep(0.1f, 0.9f, r)) * cloud
            argb(a, a, a, a)
        }

    /** A round glow for flame halos (additive): bright core, long soft falloff. */
    fun glowPixels(size: Int): IntArray =
        IntArray(size * size) { i ->
            val x = (i % size + 0.5f) / size * 2f - 1f
            val y = (i / size + 0.5f) / size * 2f - 1f
            val r2 = x * x + y * y
            val v = (0.75f * exp(-r2 * 7f) + 0.25f * exp(-r2 * 30f)) * (1f - smoothstep(0.8f, 1f, sqrt(r2)))
            argb(v, v, v, v)
        }

    /** A speck of dust (additive). */
    fun speckPixels(size: Int): IntArray =
        IntArray(size * size) { i ->
            val x = (i % size + 0.5f) / size * 2f - 1f
            val y = (i / size + 0.5f) / size * 2f - 1f
            val v = exp(-(x * x + y * y) * 6f) * (1f - smoothstep(0.85f, 1f, sqrt(x * x + y * y)))
            argb(v, v, v, v)
        }

    /**
     * A shaft of light seen from the side (additive): u across the shaft, soft at both edges;
     * v along it, bright at the window (the bitmap's bottom row, v = 0) and fading toward the
     * floor, with faint dust striations along its length.
     */
    fun beamPixels(
        width: Int,
        height: Int,
    ): IntArray =
        IntArray(width * height) { i ->
            val u = (i % width + 0.5f) / width
            val v = 1f - (i / width + 0.5f) / height
            val edge = smoothstep(0f, 0.32f, u) * smoothstep(1f, 0.68f, u)
            val along = (0.3f + 0.7f * (1f - v) * (1f - v)) * smoothstep(0f, 0.06f, v) * smoothstep(1f, 0.85f, v)
            val streaks = 0.7f + 0.3f * valueNoise(u * 0.999f, v * 0.25f, 12, 61)
            val l = edge * along * streaks
            argb(1f, l, l, l)
        }

    /** Packed, moonlit dirt for the street: ruts along it, hoof-pocked, dusty. Tiles. */
    fun dirtPixels(size: Int): IntArray =
        IntArray(size * size) { i ->
            val u = (i % size).toFloat() / size
            val v = (i / size).toFloat() / size
            val base = 0.55f + 0.3f * fbm(u, v, 6, 4, 71)
            val ruts = 1f - 0.18f * smoothstep(0.55f, 0.8f, valueNoise(u * 0.25f, v, 8, 73))
            val pits = if (hashNoise(i % size * 7 + 3, i / size * 11) > 0.996f) 0.7f else 1f
            val l = base * ruts * pits
            Rgb(l * 0.62f, l * 0.55f, l * 0.47f).toArgb()
        }

    private fun argb(
        a: Float,
        r: Float,
        g: Float,
        b: Float,
    ): Int {
        fun c(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (c(a) shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
    }

    /** A bitmap that keeps its alpha channel (particles and glows). */
    fun alphaBitmap(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

    /** Loads [name] from [dir] or paints and caches it; textures are deterministic per version. */
    fun cached(
        dir: File,
        name: String,
        paint: () -> Bitmap,
    ): Bitmap {
        val file = cacheFile(dir, name)
        if (file.isFile) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { return it }
        }
        val bitmap = paint()
        runCatching {
            dir.mkdirs()
            val tmp = File(dir, file.name + ".tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            tmp.renameTo(file)
        }
        return bitmap
    }

    fun cacheFile(
        dir: File,
        name: String,
    ): File = File(dir, "saloon_${TEXTURE_VERSION}_$name.png")

    /** Deletes textures cached by earlier painter versions. */
    fun pruneOldVersions(dir: File) {
        val current = "saloon_${TEXTURE_VERSION}_"
        dir.listFiles { f -> f.isFile && f.name.startsWith("saloon_") && !f.name.startsWith(current) }?.forEach { runCatching { it.delete() } }
    }

    private fun wrapDistance(
        a: Float,
        b: Float,
    ): Float {
        val d = abs(a - b)
        return min(d, 1f - d)
    }

    /** Bump when the painter changes so cached files are regenerated. */
    private const val TEXTURE_VERSION = 12
}
