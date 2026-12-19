package com.example.automatic_piano_pico.presentation.fullspace.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.automatic_piano_pico.presentation.components.Cabinet
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollTimeline
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollWindowSpec

internal val LecternWindow = PianoRollWindowSpec(pastSeconds = 2.4, futureSeconds = 5.6)

/** A sideways view of the piano perforations. Only the playback clock advances the paper. */
@Composable
internal fun LecternRoll(roll: PianoRollTimeline, seconds: Double) {
    Canvas(Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(9.dp)).background(Cabinet.Recess)) {
        val window = LecternWindow
        val unit = size.width / window.totalSeconds
        val cursor = (unit * window.pastSeconds).toFloat()
        val height = size.height
        val edge = 10.dp.toPx()
        val tick = 1.dp.toPx()
        val radius = CornerRadius(tick)
        val lane = (height - edge * 2) / 60
        for (i in 0..48) {
            val offset = i * size.width / 48
            val extent = if (i % 4 == 0) edge * .72f else edge * .38f
            val brass = Color(0x668F774C)
            drawLine(brass, Offset(offset, 0f), Offset(offset, extent), tick)
            drawLine(brass, Offset(offset, height), Offset(offset, height - extent), tick)
        }
        roll.forEachVisible(seconds, window, limit = 384) { index ->
            val note = roll.notes[index]
            val start = cursor + ((note.start - seconds) * unit).toFloat()
            val end = cursor + ((note.end - seconds) * unit).toFloat()
            val y = edge + (96 - note.midi).coerceIn(0, 60) * lane
            val reading = note.start <= seconds && seconds < note.end
            val tint = when {
                reading -> Color(0xFFFFE5A5)
                note.end <= seconds -> Color(0xFF806641)
                else -> Color(0xFFC7AD78)
            }
            drawRoundRect(tint, Offset(start, y - tick), Size((end - start - tick).coerceAtLeast(tick * 2),
                if (reading) tick * 3.4f else tick * 2.5f), radius)
        }
        drawLine(Cabinet.Brass, Offset(cursor, 0f), Offset(cursor, height), tick * 1.5f)
        drawCircle(Cabinet.Brass, 3.dp.toPx(), Offset(cursor, tick))
    }
}
