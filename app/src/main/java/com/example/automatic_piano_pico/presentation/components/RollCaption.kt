package com.example.automatic_piano_pico.presentation.components

import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import com.example.automatic_piano_pico.library.LibraryPiece

internal data class RollCaption(val name: String, val byline: String)

internal fun LibraryPiece.caption(): RollCaption {
    // The catalog owns the separator only on its own bilingual entries. Imported titles are opaque.
    val label = BuiltInDemoCatalog.displayTitle(title)
    if (label != title && label.contains(" · ")) {
        return RollCaption(label.substringBefore(" · "), label.substringAfter(" · "))
    }
    return RollCaption(title, composer?.trim()?.takeIf(String::isNotEmpty) ?: "未知作曲家")
}

internal fun rollTime(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
}
