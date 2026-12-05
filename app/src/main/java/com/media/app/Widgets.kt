package com.media.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun PillButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val bg = if (primary) Ink.Accent else Ink.FillStrong
    val fg = if (primary) Ink.OnAccent else Ink.Text
    Box(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(if (enabled) bg else Ink.Fill)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = Type.Strong.copy(color = if (enabled) fg else Ink.Faint), textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** One choice of a few, side by side. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Ink.Fill)
            .padding(4.dp)
    ) {
        for (o in options) {
            val on = o == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (on) Ink.Text else Color.Transparent)
                    .clickable { onSelect(o) },
                contentAlignment = Alignment.Center
            ) {
                Text(label(o), style = Type.Strong.copy(color = if (on) Ink.Ground else Ink.Dim))
            }
        }
    }
}

/** A song's small cover, loaded when shown. */
@Composable
fun Thumb(song: Song, size: Dp, corner: Dp = 10.dp) {
    val context = LocalContext.current
    // The state outlives a change of song (the daily card's song changes once
    // the phone's music is in): start from this song's picture, never the last one's.
    val img by produceState<ImageBitmap?>(Covers.cachedThumb(song), song.key) {
        value = Covers.cachedThumb(song)
        if (value == null) value = runCatching { Covers.thumb(context, song) }.getOrNull()
    }
    val m = Modifier.size(size).clip(RoundedCornerShape(corner))
    val i = img
    if (i != null) Image(i, contentDescription = null, contentScale = ContentScale.Crop, modifier = m)
    else Box(m.background(Ink.Card))
}

fun gradeColor(g: Grade): Color = when (g) {
    Grade.SS, Grade.S -> Ink.Gold
    Grade.A -> Ink.Accent
    Grade.B -> Color(0xFF7DB4FF)
    Grade.C -> Ink.Dim
    Grade.D -> Ink.Faint
}

/** A best's grade in a small badge; gold ring for a full combo. */
@Composable
fun GradeBadge(best: Best?, modifier: Modifier = Modifier) {
    if (best == null) return
    val c = gradeColor(best.grade)
    Box(
        modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.copy(alpha = 0.14f))
            .then(if (best.fullCombo) Modifier.border(1.5.dp, Ink.Gold, RoundedCornerShape(10.dp)) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(best.grade.label, style = Type.Strong.copy(color = c))
    }
}

fun durationText(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    Box(modifier.height(height).clip(RoundedCornerShape(height)).background(Ink.Fill)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(height).clip(RoundedCornerShape(height)).background(color))
    }
}
