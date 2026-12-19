package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaloonRenderBudgetTest {
    @Test
    fun puffsDiscardOnlyBlackCornersAndKeepTheTextureInPlace() {
        val mesh = MeshBuilder().apply { puffSprite() }
        val pos = mesh.positionsArray()
        val uv = mesh.uvArray()
        var area = 0f
        for (i in 0 until mesh.vertexCount) {
            val j = (i + 1) % mesh.vertexCount
            val x = pos[3 * i]
            val y = pos[3 * i + 1]
            assertEquals(x + .5f, uv[2 * i], 0f)
            assertEquals(y + .5f, uv[2 * i + 1], 0f)
            val dx = pos[3 * j] - x
            val dy = pos[3 * j + 1] - y
            val cross = x * dy - y * dx
            area += cross * .5f
            assertTrue(cross / hypot(dx, dy) > .45f + 2f / 128)
        }
        assertTrue(area in 0.72f..0.75f)
        assertTrue(uv.all { it in 0f..1f })
    }

    @Test
    fun cabinetSourcesRemainInFrontOfTheirOwnPanesAndClearOfTheOtherTowers() {
        val plan = SaloonLightPlan
        val lamps = plan.CASE_LIGHTS.map(plan::liveCase)
        assertEquals(12, lamps.size + plan.LIVE.size)
        for (lamp in lamps) {
            val p = lamp.position
            val z = if (p.y < .7f) PlayerPianoDesign.LOWER_GLASS_Z else PlayerPianoDesign.GLASS_Z
            assertTrue(p.z > z)
            assertTrue(p.z - z < lamp.lightRadius * .75f)
            assertTrue(lamp.lightIntensity > 0f)
            assertTrue(lamp.lightRadius < abs(p.x) + .8f)
        }
    }
}
