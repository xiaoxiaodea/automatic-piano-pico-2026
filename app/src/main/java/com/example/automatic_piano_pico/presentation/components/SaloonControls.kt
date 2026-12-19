package com.example.automatic_piano_pico.presentation.components

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.automatic_piano_pico.R
import com.example.automatic_piano_pico.library.LibraryPiece
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object Cabinet {
    val Ivory = Color(0xFFF8EAD0)
    val Muted = Color(0xFFC7BEAB)
    val Brass = Color(0xFFF6D392)
    val Bronze = Color(0xFFC29F6B)
    val Ink = Color(0xFF2B190C)
    val Recess = Color(0xFF091416)
    val Enamel = Color(0xFF2C4040)
    val Inlay = Color(0x99DFB872)
    val Warning = Color(0xFFFFB19C)
    val Rails = Brush.linearGradient(listOf(Color(0xFF94612E), Color(0xFFF6D392), Color(0xFF906131)))
    val Face = Brush.linearGradient(listOf(Color(0xE010292B), Color(0xF5051619), Color(0xEB182828)))
    val Selection = Brush.horizontalGradient(listOf(Color(0xFF245255), Color(0xFF17363A)))
    val Button = Brush.horizontalGradient(
        0f to Color(0xFFB68748), .32f to Color(0xFFF9DC9F),
        .68f to Color(0xFFEABF77), 1f to Color(0xFFC69856),
    )
}

/** Reuse the case veneer at a quarter of its original resolution. No extra texture in the APK. */
@Composable
internal fun CabinetFrame(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val assets = LocalContext.current.assets
    val veneer by produceState<ImageBitmap?>(null, assets) {
        value = withContext(Dispatchers.IO) {
            assets.open("saloon/tex/rosewood_veneer1_diffuse.jpg").use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })
                    ?.asImageBitmap()
            }
        }
    }
    Box(modifier.clip(RoundedCornerShape(30.dp)).background(Color(0xFF391D0E))) {
        veneer?.let {
            Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = .46f)
        }
        Box(Modifier.matchParentSize().padding(7.dp).border(1.dp, Cabinet.Rails, RoundedCornerShape(24.dp)))
        val shape = RoundedCornerShape(19.dp)
        Box(Modifier.matchParentSize().padding(13.dp).background(Cabinet.Face, shape)
            .border(1.dp, Cabinet.Inlay, shape))
        content()
    }
}

@Composable
internal fun InlayRule(modifier: Modifier, ornate: Boolean = false) {
    val colors = remember { listOf(Color.Transparent, Cabinet.Bronze, Color.Transparent) }
    Canvas(modifier.height(18.dp)) {
        drawLine(Brush.horizontalGradient(colors), Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        rotate(45f) {
            fun square(edge: Dp, color: Color) {
                val side = edge.toPx()
                drawRect(color, center - Offset(side / 2, side / 2), androidx.compose.ui.geometry.Size(side, side))
            }
            if (ornate) {
                square(15.dp, Cabinet.Inlay)
                square(13.dp, Cabinet.Recess)
            }
            square(if (ornate) 7.dp else 4.dp, Cabinet.Brass)
        }
    }
}

@Composable
internal fun Lyre(size: Dp) {
    Image(painterResource(R.drawable.saloon_lyre), null, Modifier.size(size))
}

@Composable
internal fun CabinetButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
    compact: Boolean = false,
    danger: Boolean = false,
    @DrawableRes icon: Int? = null,
    @DrawableRes trailing: Int? = null,
) {
    val shape = if (trailing != null) RoundedCornerShape(16.dp) else CircleShape
    val metal = primary && enabled
    Button(
        modifier = if (metal) modifier.background(Cabinet.Button, shape).border(1.dp, Cabinet.Brass, shape) else modifier,
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        size = when {
            compact -> ButtonDefaults.Small
            primary -> ButtonDefaults.Max
            else -> ButtonDefaults.Regular
        },
        colors = ButtonDefaults.buttonColors(
            containerColor = when {
                metal -> Color.Transparent
                danger -> Color(0xFF863F30)
                else -> Cabinet.Enamel
            },
            contentColor = if (metal) Cabinet.Ink else Cabinet.Ivory,
        ),
        leadingIcon = icon?.let { { Icon(painterResource(it), null, Modifier.size(if (primary) 22.dp else 18.dp)) } },
        trailingIcon = trailing?.let { { Icon(painterResource(it), null, Modifier.size(22.dp)) } },
    ) { Text(text, maxLines = 1) }
}

@Composable
internal fun cabinetSegmentColors() = SegmentControlDefaults.colors(
    itemContentColor = Cabinet.Muted,
    selectedItemBackgroundColor = Color(0xFF345154),
    selectedItemContentColor = Cabinet.Brass,
)

/** A single selectable target. The brass lyre replaces the roll number on the current piece. */
@Composable
internal fun RollRow(
    piece: LibraryPiece,
    ordinal: Int,
    selected: Boolean,
    onSelect: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    rowHeight: Dp = 84.dp,
) {
    val caption = remember(piece) { piece.caption() }
    val shape = RoundedCornerShape(14.dp)
    val base = Modifier.fillMaxWidth().heightIn(min = rowHeight).clip(shape)
    val painted = if (selected) base.background(Cabinet.Selection).border(1.dp, Cabinet.Inlay, shape) else base
    Row(
        modifier = (if (enabled) painted.spatialHoverEffect() else painted)
            .selectable(selected, enabled, role = Role.RadioButton, onClick = onSelect)
            .semantics(mergeDescendants = true) {
                stateDescription = when {
                    loading -> "正在装入"
                    selected -> "当前曲目"
                    else -> "可选择"
                }
            }
            .padding(start = 12.dp, end = 22.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
            if (selected) Lyre(32.dp)
            else Text(
                ordinal.toString().padStart(2, '0'),
                style = PicoTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif),
                color = Cabinet.Bronze, textAlign = TextAlign.Center,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(caption.name, style = PicoTheme.typography.titleLarge,
                color = if (selected) Cabinet.Brass else Cabinet.Ivory,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(caption.byline, style = PicoTheme.typography.bodyLarge, color = Cabinet.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(if (loading) "装入中" else rollTime(piece.duration),
            color = if (selected) Cabinet.Brass else Cabinet.Muted,
            style = PicoTheme.typography.bodyLarge)
    }
}
