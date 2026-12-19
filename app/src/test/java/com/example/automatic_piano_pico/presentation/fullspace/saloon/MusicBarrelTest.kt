package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicBarrelTest {
    private val stand = MeshSet().also(MusicBarrel::buildStand).entries()
    private val moving = MusicBarrel.movingParts()
    private val pivot = MusicBarrel.PIVOT

    private fun MeshBuilder.points(): List<V3> {
        val xyz = positionsArray()
        return List(vertexCount) { i -> V3(xyz[3 * i], xyz[3 * i + 1], xyz[3 * i + 2]) }
    }

    @Test
    fun `the barrel fits ahead of the percussion stands for a full turn`() {
        val kit = DrumMachineDesign
        val base = stand.values.flatMap { it.points() }
        assertEquals(kit.DECK_TOP, base.minOf { it.y }, 0.00001f)
        val rear = base.minOf { it.z }
        val front = base.maxOf { it.z }
        val left = base.minOf { it.x }
        val right = base.maxOf { it.x }
        assertTrue(left > kit.DECK_X0 && right < kit.DECK_X1 && front < kit.DECK_Z1)
        for (s in kit.STRIKERS) {
            val post = kit.postX(s)
            assertTrue(post !in (left - 0.01f)..(right + 0.01f) || s.pivot.z + 0.022f < rear)
            assertTrue(s.motorBase > 0.59f || s.pivot.x + s.bellows.width / 2f < left)
        }
        for (p in moving.values.flatMap { it.points() }) {
            val radius = hypot(p.y, p.z)
            assertTrue(p.x + pivot.x in left..right)
            assertTrue(pivot.z - radius > rear && pivot.z + radius < front)
            assertTrue(pivot.y - radius > kit.DECK_TOP && pivot.y + radius < 0.59f)
        }
    }

    @Test
    fun `pins align with the steel comb and pass clear of the fixed metalwork`() {
        val spun = moving.values.flatMap { it.points() }
        val fixed = stand.values.flatMap { it.points() }.map { it - pivot }
        // The spindle, pinned shell and ratchet occupy different intervals along X.
        val axle = spun.filter { abs(it.x) > 0.305f }.maxOf { hypot(it.y, it.z) }
        val pins = spun.filter { abs(it.x) < 0.239f }.maxOf { hypot(it.y, it.z) }
        val ratchet = spun.maxOf { hypot(it.y, it.z) }
        for (p in fixed) {
            val limit = when {
                abs(p.x) > 0.305f -> axle
                abs(p.x) < 0.255f -> pins
                else -> ratchet
            }
            assertTrue("stand intrudes into the barrel sweep at $p", hypot(p.y, p.z) > limit + 0.0005f)
        }
        val tips = stand.getValue(SaloonMaterial.STEEL).points().map { it - pivot }
            .filter { it.y > -0.022f }.map { it.x }.distinct().sorted()
        val heads = moving.getValue(SaloonMaterial.BRASS).points()
            .filter { abs(it.x) < 0.239f && hypot(it.y, it.z) > pins - 0.0001f }
        assertEquals(56, tips.size)
        for ((lo, hi) in tips.chunked(2)) assertTrue(heads.any { it.x in lo..hi })
    }

    @Test
    fun `the rotating assembly uses two batches within the drum deck budget`() {
        assertEquals(setOf(SaloonMaterial.COPPER, SaloonMaterial.BRASS), moving.keys)
        assertTrue(moving.values.sumOf { it.indexCount / 3 } < 7000)
        assertTrue(stand.values.sumOf { it.indexCount / 3 } < 9000)
    }
}
