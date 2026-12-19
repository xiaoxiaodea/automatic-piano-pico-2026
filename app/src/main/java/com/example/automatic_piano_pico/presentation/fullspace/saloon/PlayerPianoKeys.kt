package com.example.automatic_piano_pico.presentation.fullspace.saloon

import com.example.automatic_piano_pico.presentation.fullspace.PianoKeyboardGeometry

/**
 * One instance batch per cut. The long tail of a natural is mortised on the side of each
 * neighbouring sharp. The very last C has neither mortise. All five meshes use the same
 * key centres and hidden balance rail as the playback rig.
 */
enum class KeyProfile {
    LEFT, RIGHT, BOTH, FULL, SHARP;

    fun mesh(): MeshBuilder {
        val d = PlayerPianoDesign
        if (this == SHARP) return ebony()
        val size = d.WHITE_KEY_SIZE
        val half = size.x / 2f
        val shoulder = d.BLACK_LENGTH + 0.0015f - size.z / 2f
        val inside = (PianoKeyboardGeometry.WHITE_KEY_WIDTH - d.BLACK_WIDTH) / 2f - 0.00065f
        val left = if (this == LEFT || this == BOTH) -inside else -half
        val right = if (this == RIGHT || this == BOTH) inside else half
        return MeshBuilder(size.z, size.x).apply {
            // Separate head and tail pieces leave a fine seam in the ivory at the shoulders.
            roundedBox(
                V3((left + right) / 2f, 0f, (shoulder - size.z / 2f) / 2f),
                V3(right - left, size.y, shoulder + size.z / 2f),
                radius = 0.00045f, steps = 1,
            )
            roundedBox(
                V3(0f, 0f, (shoulder + size.z / 2f) / 2f),
                V3(size.x, size.y, size.z / 2f - shoulder),
                radius = 0.0009f, steps = 1,
            )
        }
    }

    /** Ebonised keys have a broad foot, a raked nose and a narrow polished crown. */
    private fun ebony(): MeshBuilder =
        MeshBuilder(0.32f, 0.12f).apply {
            val w = PlayerPianoDesign.BLACK_WIDTH / 2f
            val h = PlayerPianoDesign.WHITE_HEIGHT / 2f
            val d = PlayerPianoDesign.BLACK_LENGTH / 2f
            fun section(y: Float, width: Float, front: Float) =
                arrayOf(V3(-width, y, -d), V3(-width, y, front), V3(width, y, front), V3(width, y, -d))
            val foot = section(-h, w, d)
            val waist = section(h - 0.012f, w, d)
            val bevel = section(h - 0.001f, w - 0.00065f, d - 0.0035f)
            val top = section(h, w - 0.0015f, d - 0.0045f)
            fun join(a: Array<V3>, b: Array<V3>) {
                for (i in a.indices) {
                    val j = (i + 1) % 4
                    quad(a[i], a[j], b[j], b[i])
                }
            }
            join(foot, waist)
            join(waist, bevel)
            join(bevel, top)
            quad(foot[3], foot[2], foot[1], foot[0])
            quad(top[0], top[1], top[2], top[3])
        }

    companion object {
        fun forNote(midi: Int): KeyProfile {
            val keyboard = PianoKeyboardGeometry
            if (keyboard.isBlack(midi)) return SHARP
            val left = midi > keyboard.FIRST_MIDI && keyboard.isBlack(midi - 1)
            val right = midi < keyboard.LAST_MIDI && keyboard.isBlack(midi + 1)
            return when {
                left && right -> BOTH
                left -> LEFT
                right -> RIGHT
                else -> FULL
            }
        }
    }
}
