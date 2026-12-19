package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.BandClockwork
import com.example.automatic_piano_pico.presentation.fullspace.saloon.DrumMachineDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MachineDrive
import com.example.automatic_piano_pico.presentation.fullspace.saloon.MachineDrives
import com.example.automatic_piano_pico.presentation.fullspace.saloon.SaloonRoomDesign
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import com.example.automatic_piano_pico.presentation.fullspace.saloon.XylophoneAutomatonDesign

/** Flywheels see the floor and cabinet trim. Strikers see the instruments from above the deck. */
enum class SaloonProbe(val id: String, val width: Int = 512, val exposureOffset: Float = 0f) {
    ROOM("room", 1024),
    PIANO("piano"),
    DRUMS("drums"),
    XYLO("xylo"),
    LEFT_DRIVE("left_drive", 256, -1.55f),
    RIGHT_DRIVE("right_drive", 256, -1.55f),
    PERCUSSION("percussion", 256),
    MALLETS("mallets", 256, -0.35f);

    val drive: MachineDrive?
        get() = when (this) {
            LEFT_DRIVE -> MachineDrives.DRUMS
            RIGHT_DRIVE -> MachineDrives.XYLOPHONE
            else -> null
        }

    val asset get() = "saloon/bake/probe_${id}.png"

    val position: V3
        get() = when (this) {
            ROOM -> V3(0f, 1.35f, -0.38f)
            PIANO -> SaloonRoomDesign.PIANO_POSITION + V3(0f, 1.11f, 0.32f)
            DRUMS -> at(BandClockwork.DRUMS)
            XYLO -> at(BandClockwork.XYLOPHONE)
            PERCUSSION -> with(DrumMachineDesign) {
                PLACEMENT.place((SNARE + CYMBAL) * 0.5f + V3(0f, 0f, 0.14f))
            }
            MALLETS -> with(XylophoneAutomatonDesign) {
                PLACEMENT.place((FRONT_RAIL + BACK_RAIL) * 0.5f + V3(0f, 0.08f, 0f))
            }
            LEFT_DRIVE, RIGHT_DRIVE -> requireNotNull(drive).let { d ->
                // Just ahead of the highest wheel, between the cheek and the outboard post.
                V3(d.x((MachineDrives.FIRST_LAYER_X + MachineDrives.OUTER_X) * 0.5f),
                    d.drum.y + 0.045f, d.drum.z + d.drum.wheels.first().radius + 0.025f)
            }
        }

    private fun at(bank: BandClockwork) = bank.placement.place(bank.centre.pivot + V3(0f, 0f, 0.085f))
}
