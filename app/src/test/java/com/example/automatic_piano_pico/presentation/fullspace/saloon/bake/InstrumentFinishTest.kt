package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.ProceduralTextures
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonSurfaces
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SurfaceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reproducible CPU preparation of the finishes used by both the headset and Cycles.
 * Avoid evaluating octave noise for each texel during the first performance.
 */
class InstrumentFinishTest {
    private val saloon = File("src/main/assets/saloon")
    private val out = File(saloon, "finish")

    @Test
    fun finishChannelsAndGrainAreConsistent() {
        if (System.getenv("SALOON_FINISH_EXPORT") == "1") writeFinishes()
        val maps = listOf(SurfaceSource.VENEER, SurfaceSource.VENEER_TURNED, SurfaceSource.METAL_WEAR)
        for (source in maps) {
            val id = requireNotNull(source.finishId)
            val colour = image(id, "diffuse")
            val normal = image(id, "normal")
            val roughness = image(id, "rough")
            assertEquals(normal.width, roughness.width)
            assertEquals(normal.height, roughness.height)
            assertTrue(colour.width >= normal.width && colour.height >= normal.height)
            var minR = 255
            var maxR = 0
            var sum = 0L
            for (y in 0 until normal.height step 3) for (x in 0 until normal.width step 3) {
                val r = roughness.getRGB(x, y) and 255
                minR = minOf(minR, r)
                maxR = maxOf(maxR, r)
                val n = normal.getRGB(x, y)
                assertTrue((n and 255) >= 192)
                sum += abs(((n shr 8) and 255) - 128)
            }
            assertTrue("microrelief is missing from $id", sum > 4000)
            assertTrue("roughness lost variation for $id", maxR - minR > 35)
        }
        val wood = image("case", "diffuse")
        val vertical = image("turned", "diffuse")
        for (y in 0 until wood.height step 17) for (x in 0 until wood.width step 13) {
            assertEquals(wood.getRGB(x, y), vertical.getRGB(y, x))
        }
    }

    // Android's compile stubs omit java.desktop. Resolve the host JDK codec only
    // inside this local JVM test so no desktop dependency reaches Android.
    private class Sheet(val width: Int, val height: Int, val pixels: IntArray) {
        fun getRGB(x: Int, y: Int) = pixels[y * width + x]
    }

    private val codec = Class.forName("javax.imageio.ImageIO")
    private val buffered = Class.forName("java.awt.image.BufferedImage")
    private val i = Integer.TYPE
    private val block = arrayOf(i, i, i, i, IntArray::class.java, i, i)

    private fun read(file: File): Sheet {
        val sheet = codec.getMethod("read", File::class.java).invoke(null, file)
        val width = buffered.getMethod("getWidth").invoke(sheet) as Int
        val height = buffered.getMethod("getHeight").invoke(sheet) as Int
        val pixels = buffered.getMethod("getRGB", *block).invoke(sheet, 0, 0, width, height, null, 0, width) as IntArray
        return Sheet(width, height, pixels)
    }

    private fun image(id: String, channel: String) = read(File(out, "${id}_$channel.png"))

    private fun writeFinishes() {
        out.mkdirs()
        val scan = read(File(saloon, "tex/${SaloonSurfaces.ROSEWOOD}_diffuse.jpg"))
        // Along a board the scan runs top to bottom. Mirror the adjacent flitch at
        // the bookmatch, preserving the cathedral figure and the fine longitudinal pores.
        fun grain(u: Float, v: Float): Int {
            val width = scan.width / 7
            val sx = scan.width / 4 + (abs(2f * v - 1f) * width).roundToInt()
            val sy = (u * scan.height).toInt() % scan.height
            return scan.getRGB(sx, sy)
        }
        fun channel(v: Float) = v.roundToInt().coerceIn(0, 255)
        fun rgb(r: Float, g: Float, b: Float) = (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
        fun grey(v: Float) = channel(v) * 0x010101
        fun save(name: String, pixels: IntArray, size: Int, flip: Boolean = false) {
            val sheet = buffered.getConstructor(i, i, i).newInstance(size, size, buffered.getField("TYPE_INT_RGB").getInt(null))
            val data = if (flip) IntArray(pixels.size) { pixels[(it % size) * size + it / size] } else pixels
            buffered.getMethod("setRGB", *block).invoke(sheet, 0, 0, size, size, data, 0, size)
            val writer = codec.getMethod("write", Class.forName("java.awt.image.RenderedImage"), String::class.java, File::class.java)
            check(writer.invoke(null, sheet, "png", File(out, "$name.png")) == true)
        }
        val n = 1024
        val wood = ProceduralTextures.veneerPixels(n, roughnessMap = false)
        for (i in wood.indices) {
            val sample = grain((i % n).toFloat() / n, (i / n).toFloat() / n)
            val f = (((sample shr 8) and 255) - 50) * 1.12f
            val w = wood[i]
            // Keep the deep umber tint even where the scan is pale.
            val base = (w shr 16) and 255
            wood[i] = rgb(37f + 0.80f * base + f, 19f + 0.81f * ((w shr 8) and 255) + 0.81f * f,
                13f + 0.9f * (w and 255) + 0.52f * f)
        }
        save("case_diffuse", wood, n)
        save("turned_diffuse", wood, n, true)
        val size = 512
        val woodMask = ProceduralTextures.veneerPixels(size, roughnessMap = true)
        val woodHeight = IntArray(size * size)
        for (i in woodMask.indices) {
            val sample = grain((i % size).toFloat() / size, (i / size).toFloat() / size)
            val pore = (50 - ((sample shr 8) and 255)).toFloat()
            val raw = (woodMask[i] and 255).toFloat()
            woodMask[i] = grey((0.78f * raw + 34 + pore * 0.43f).coerceIn(92f, 197f))
            woodHeight[i] = grey(raw * 0.65f + 49f + pore)
        }
        val turned = IntArray(woodHeight.size) { woodHeight[(it % size) * size + it / size] }
        save("case_rough", woodMask, size)
        save("turned_rough", woodMask, size, true)
        save("case_normal", ProceduralTextures.reliefPixels(woodHeight, size, 0.19f, 0.69f), size)
        save("turned_normal", ProceduralTextures.reliefPixels(turned, size, 0.69f, 0.19f), size)
        val wear = ProceduralTextures.metalWearPixels(size, false)
        val metal = ProceduralTextures.metalWearPixels(size, true)
        for (i in wear.indices) {
            val dull = (((metal[i] and 255) - 89) / 67f).coerceIn(0f, 1f)
            val l = ((wear[i] shr 8) and 255).toFloat()
            wear[i] = rgb(l * (1f - 0.17f * dull), l * (1f - 0.06f * dull), l * (1f - 0.12f * dull))
            metal[i] = grey(((metal[i] and 255) * 1.08f + 5f).coerceIn(83f, 198f))
        }
        save("alloy_diffuse", wear, size)
        save("alloy_rough", metal, size)
        save("alloy_normal", ProceduralTextures.reliefPixels(metal, size, 0.50f, 0.64f), size)
    }
}
