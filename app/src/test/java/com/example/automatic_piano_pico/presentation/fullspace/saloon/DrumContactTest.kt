package com.example.automatic_piano_pico.presentation.fullspace.saloon

import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrumContactTest {
    private val kit = DrumMachineDesign

    @Test
    fun beaterShadowTightensOnTheSkinAndFollowsTheReturn() {
        val rest = DrumContact.pose(0f)
        val hit = DrumContact.pose(1f)
        assertTrue(rest.radius > hit.radius)
        assertTrue(hit.centre.y > rest.centre.y)
        for (i in 0..100) {
            val shadow = DrumContact.pose(i / 100f)
            val delta = shadow.centre - kit.BASS_DRUM
            assertEquals(kit.BASS_DEPTH / 2f + 0.00255f, delta.z, 1e-5f)
            assertTrue(hypot(delta.x, delta.y) + 1.415f * shadow.radius < kit.BASS_RADIUS - 0.004f)
        }
        assertEquals(rest.centre, DrumContact.pose(strikeTravel(1L, 150_000_001L)).centre)
        assertEquals(hit.centre, DrumContact.pose(strikeTravel(1L, 25_000_001L)).centre)
    }

    @Test
    fun stationaryPatchesFitTheDeckAndCylinderBed() {
        val mesh = DrumContact.deck()
        val p = mesh.positionsArray()
        assertTrue(mesh.uvArray().all { it in 0f..1f })
        for (i in p.indices step 3) {
            assertTrue(p[i] in kit.DECK_X0..kit.DECK_X1)
            assertTrue(p[i + 2] in kit.DECK_Z0..kit.DECK_Z1)
            if (p[i + 1] > kit.DECK_TOP + 0.001f) {
                assertEquals(kit.DECK_TOP + 0.01705f, p[i + 1], 1e-5f)
                assertTrue(p[i + 2] in 0.111f..0.271f)
            }
        }
    }
}
