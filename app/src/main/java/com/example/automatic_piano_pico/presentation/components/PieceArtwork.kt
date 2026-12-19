package com.example.automatic_piano_pico.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.automatic_piano_pico.R
import com.example.automatic_piano_pico.library.LibraryPiece

@Composable
internal fun PieceArtwork(
    piece: LibraryPiece?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
) {
    Image(
        painter = painterResource(pieceArtworkResource(piece)),
        contentDescription = null,
        modifier = modifier.clip(RoundedCornerShape(cornerRadius)),
        contentScale = ContentScale.Crop,
    )
}

@DrawableRes
internal fun pieceArtworkResource(piece: LibraryPiece?): Int {
    if (piece == null) return R.drawable.artwork_clockwork
    val identity = "${piece.id} ${piece.title}".lowercase()
    return when {
        NOCTURNE_HINTS.any(identity::contains) -> R.drawable.artwork_nocturne
        MORNING_HINTS.any(identity::contains) -> R.drawable.artwork_morning
        CLOCKWORK_HINTS.any(identity::contains) -> R.drawable.artwork_clockwork
        else ->
            when (Math.floorMod(identity.hashCode(), ARTWORK_VARIANT_COUNT)) {
                0 -> R.drawable.artwork_clockwork
                1 -> R.drawable.artwork_nocturne
                else -> R.drawable.artwork_morning
            }
    }
}

private const val ARTWORK_VARIANT_COUNT = 3

private val NOCTURNE_HINTS =
    listOf(
        "nocturne",
        "last train",
        "pathétique sonata",
        "ballade no. 1",
        "moon",
        "night",
        "clair de lune",
        "gymnop",
        "swan lake",
        "夜",
        "月",
        "静谧",
    )

private val MORNING_HINTS =
    listOf(
        "morning",
        "songbie",
        "twelve variations",
        "sunrise",
        "dawn",
        "spring",
        "warm",
        "morning mood",
        "ode to joy",
        "für elise",
        "prelude in c",
        "晨",
        "曙光",
        "暖光",
    )

private val CLOCKWORK_HINTS =
    listOf(
        "clockwork",
        "unity · thefatrat",
        "wellerman",
        "entertainer",
        "maple leaf rag",
        "bumblebee",
        "turca",
        "toccata and fugue",
        "canon in d",
        "frontier",
        "mechanical",
        "automatic",
        "pedal",
        "发条",
        "机械",
        "自动",
    )
