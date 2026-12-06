package com.media.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// ============================================================================
//  THE PARTS every screen is made of: buttons, panels, stars, the
//  difficulty picker, the player's level ring, a level's art
// ============================================================================

/**
 * A neon glow round a rounded box: strokes widening and fading outwards,
 * drawn behind it. Cheap, and the same on every Android version.
 */
fun Modifier.neonGlow(color: Color, corner: Dp, strength: Float = 1f, spread: Dp = 10.dp): Modifier = drawBehind {
    val r = corner.toPx()
    val sp = spread.toPx()
    val steps = 6
    for (i in 1..steps) {
        val e = sp * i / steps
        drawRoundRect(
            color.copy(alpha = (0.16f * strength * (1f - (i - 1f) / steps)).coerceIn(0f, 1f)),
            topLeft = Offset(-e, -e), size = Size(size.width + 2 * e, size.height + 2 * e),
            cornerRadius = CornerRadius(r + e), style = Stroke(sp / steps * 1.3f)
        )
    }
}

/** The big action: Play, Replay, Continue. Glossy blue into violet into magenta, glowing. */
@Composable
fun GlowButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    colors: List<Color> = Ink.Glossy,
    enabled: Boolean = true,
    height: Dp = 58.dp,
    sound: Sound = Sound.TAP,
    onClick: () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val shape = RoundedCornerShape(height / 2)
    Box(
        modifier
            .height(height)
            .scale(if (pressed) 0.97f else 1f)
            .then(if (enabled) Modifier.neonGlow(colors.last(), height / 2, 1.5f, 14.dp) else Modifier)
            .clip(shape)
            .background(if (enabled) Brush.horizontalGradient(colors) else Brush.horizontalGradient(listOf(Color(0xFF1C1A4A), Color(0xFF1C1A4A))))
            // The gloss: a lit upper half, a shaded lower edge.
            .drawBehind {
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.42f), 0.46f to Color.White.copy(alpha = 0.10f), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.18f)))
            }
            .border(1.5.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.75f), Color.White.copy(alpha = 0.12f))), shape)
            .clickable(interactionSource = src, indication = null, enabled = enabled) { Sfx.play(sound); onClick() }
            .padding(horizontal = 26.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = if (enabled) Color.White else Ink.Faint, modifier = Modifier.size(height * 0.52f))
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text.uppercase(),
                style = Type.Button.copy(fontSize = (height.value * 0.36f).coerceIn(16f, 28f).sp, color = if (enabled) Color.White else Ink.Faint),
                maxLines = 1
            )
        }
    }
}

/** A quieter action: glass, outlined. */
@Composable
fun GhostButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 52.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(height / 2)
    Box(
        modifier
            .height(height)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xCC1E1858), Color(0xCC0E0C33))))
            .border(1.5.dp, Brush.horizontalGradient(listOf(Ink.Cyan.copy(alpha = 0.7f), Ink.Violet.copy(alpha = 0.8f))), shape)
            .clickable(enabled = enabled) { Sfx.play(Sound.TAP); onClick() }
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = if (enabled) Ink.Text else Ink.Faint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text.uppercase(), style = Type.Button.copy(fontSize = 17.sp, color = if (enabled) Ink.Text else Ink.Faint), maxLines = 1)
        }
    }
}

/** A round icon button on glass: pause, back, settings. */
@Composable
fun RoundIcon(icon: ImageVector, description: String, modifier: Modifier = Modifier, size: Dp = 44.dp, tint: Color = Ink.Text, onClick: () -> Unit) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0xE61C1652), Color(0xF00A0928))))
            .border(1.5.dp, Brush.verticalGradient(listOf(Ink.Violet, Ink.Electric.copy(alpha = 0.6f))), CircleShape)
            .clickable { Sfx.play(Sound.TAP); onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/**
 * Glass over the world, rimmed in neon: cyan into violet into magenta (or
 * [accent] into violet), glowing softly round its edge.
 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    accent: Color = Ink.Electric,
    corner: Dp = 22.dp,
    padding: Dp = 16.dp,
    glow: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    val edge = if (accent == Ink.Electric) Ink.Edge else listOf(accent, Ink.Violet, accent)
    Box(
        modifier
            .then(if (glow) Modifier.neonGlow(edge[1], corner, 0.9f, 9.dp) else Modifier)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xF01D1557), Color(0xF20E0B35), Color(0xF7080724))))
            .drawBehind {
                drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.07f), 0.35f to Color.Transparent))
            }
            .border(1.5.dp, Brush.linearGradient(edge), shape)
            .padding(padding),
        content = content
    )
}

/** Upper-case, spaced: a heading over a group. */
@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Ink.Dim, style: TextStyle = Type.Label) {
    Text(text.uppercase(), style = style.copy(color = color), modifier = modifier, maxLines = 1)
}

private fun starPath(center: Offset, r: Float): Path {
    val p = Path()
    for (i in 0 until 10) {
        val a = -PI / 2 + i * PI / 5
        val rr = if (i % 2 == 0) r else r * 0.47f
        val x = center.x + (cos(a) * rr).toFloat()
        val y = center.y + (sin(a) * rr).toFloat()
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

/** A five-pointed star, filled or outlined. */
fun DrawScope.star(center: Offset, r: Float, color: Color, filled: Boolean, strokeWidth: Float = r * 0.14f) {
    val p = starPath(center, r)
    if (filled) drawPath(p, color) else drawPath(p, color, style = Stroke(strokeWidth))
}

/** A star earned: gold, lit from above, glowing; [k] 0..1 as it arrives. */
fun DrawScope.goldStar(center: Offset, r: Float, k: Float = 1f) {
    star(center, r * 1.45f * k, Ink.Gold.copy(alpha = 0.16f * k), true)
    star(center, r * 1.2f * k, Ink.Gold.copy(alpha = 0.22f * k), true)
    val rr = r * (0.7f + 0.3f * k)
    drawPath(starPath(center, rr), Brush.verticalGradient(listOf(Color(0xFFFFF3B0), Color(0xFFFFD23F), Color(0xFFFFA41B)), center.y - rr, center.y + rr))
    drawPath(starPath(center, rr), Color(0xFFB86A00).copy(alpha = 0.7f * k), style = Stroke(rr * 0.07f))
}

/** A star still to earn: deep navy, rimmed. */
fun DrawScope.emptyStar(center: Offset, r: Float) {
    val p = starPath(center, r * 0.95f)
    drawPath(p, Brush.verticalGradient(listOf(Color(0xFF353B92), Color(0xFF20245E)), center.y - r, center.y + r))
    drawPath(p, Color(0xFF5A60C8).copy(alpha = 0.8f), style = Stroke(r * 0.08f))
}

/** [earned] of [of] stars, gold; the rest deep navy. [lit] 0..1 per star animates their arrival. */
@Composable
fun Stars(earned: Int, size: Dp, modifier: Modifier = Modifier, of: Int = 3, gap: Dp = 4.dp, lit: FloatArray? = null) {
    Canvas(modifier.size(width = size * of + gap * (of - 1), height = size)) {
        val r = size.toPx() / 2f
        for (i in 0 until of) {
            val c = Offset(r + i * (size + gap).toPx(), r)
            val on = i < earned
            val k = lit?.getOrNull(i) ?: 1f
            if (on && k > 0f) goldStar(c, r, k) else emptyStar(c, r)
        }
    }
}

/** Easy, Normal, Hard: three buttons, the chosen one lit in neon cyan, with the stars earned on each. */
@Composable
fun DifficultyPicker(selected: Difficulty, onSelect: (Difficulty) -> Unit, modifier: Modifier = Modifier, stars: ((Difficulty) -> Int)? = null) {
    Row(modifier.height(64.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (d in Difficulty.entries) {
            val on = d == selected
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .then(if (on) Modifier.neonGlow(Ink.Cyan, 16.dp, 1.3f, 10.dp) else Modifier)
                    .clip(shape)
                    .background(
                        if (on) Brush.verticalGradient(listOf(Color(0xFF2F6BFF), Color(0xFF1A3FB0), Color(0xFF122A7A)))
                        else Brush.verticalGradient(listOf(Color(0xE61B1650), Color(0xF00C0A2E)))
                    )
                    .drawBehind { if (on) drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f), 0.5f to Color.Transparent)) }
                    .border(if (on) 2.dp else 1.5.dp, if (on) Brush.verticalGradient(listOf(Color(0xFF9EF2FF), Ink.Cyan)) else Brush.verticalGradient(listOf(Color(0xFF4A4AB0), Color(0xFF2C2C7A))), shape)
                    .clickable { if (d != selected) Sfx.play(Sound.TAP); onSelect(d) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(d.label.uppercase(), style = Type.LabelBig.copy(fontSize = 16.sp, color = if (on) Color.White else Ink.Dim))
                // A level's best on it; none where there is no level (Settings).
                if (stars != null) {
                    Spacer(Modifier.height(4.dp))
                    Stars(stars(d), 13.dp, gap = 2.dp)
                }
            }
        }
    }
}

/** A thin bar, filled to [fraction]. */
@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier, colors: List<Color> = Ink.Glossy, height: Dp = 6.dp) {
    Box(modifier.height(height).clip(RoundedCornerShape(height)).background(Color(0x332A2A80)).border(1.dp, Color(0x33A5A8FF), RoundedCornerShape(height))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(height)).background(Brush.horizontalGradient(colors)))
    }
}

/** The player's level, in a neon ring that fills with experience. */
@Composable
fun LevelRing(level: Int, fraction: Float, size: Dp = 48.dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 4.dp.toPx()
            val r = this.size.minDimension / 2f
            drawCircle(Brush.radialGradient(listOf(Ink.Violet.copy(alpha = 0.45f), Color.Transparent), radius = r * 1.25f), radius = r * 1.25f)
            drawCircle(Brush.verticalGradient(listOf(Color(0xFF241C66), Color(0xFF0B0A2C))), radius = r - sw / 2)
            drawArc(Color(0x40A5A8FF), 0f, 360f, false, topLeft = Offset(sw / 2, sw / 2), size = Size(this.size.width - sw, this.size.height - sw), style = Stroke(sw))
            drawArc(
                Brush.sweepGradient(listOf(Ink.Cyan, Ink.Violet, Ink.Magenta, Ink.Cyan)), -90f, 360f * fraction.coerceIn(0f, 1f), false,
                topLeft = Offset(sw / 2, sw / 2), size = Size(this.size.width - sw, this.size.height - sw), style = Stroke(sw, cap = StrokeCap.Round)
            )
        }
        Text("$level", style = Type.Title.copy(fontSize = (size.value * 0.42f).sp), textAlign = TextAlign.Center)
    }
}

/** A small icon and a value on glass: streak, stars. */
@Composable
fun StatChip(icon: ImageVector, text: String, tint: Color, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(Brush.verticalGradient(listOf(Color(0xE61D1756), Color(0xF00B0A2C))))
            .border(1.5.dp, Brush.horizontalGradient(listOf(Ink.Violet, Ink.Electric.copy(alpha = 0.7f))), RoundedCornerShape(19.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = Type.Number.copy(fontSize = 18.sp))
    }
}

/**
 * A level's world as a picture: its painted postcard (WorldArt), the
 * horizon at [horizon] of the height. [animated] keeps it alive: stars glint,
 * light drifts up, beams sweep to a steady beat (the featured level);
 * otherwise it is one still frame. [locked] darkens it under a lock.
 */
@Composable
fun LevelArt(world: World, modifier: Modifier = Modifier, animated: Boolean = false, locked: Boolean = false, horizon: Float = 0.62f, seed: Long = 3L, @Suppress("UNUSED_PARAMETER") core: Boolean = true) {
    val context = LocalContext.current
    var card by remember(world) { mutableStateOf(WorldArt.cachedPostcard(world)) }
    if (card == null) LaunchedEffect(world) { card = withContext(Dispatchers.IO) { WorldArt.postcard(context, world) } }
    val look = remember(world) { HopLook.of(world) }
    val glows = remember { Glows() }
    val rnd = remember(seed) { java.util.Random(seed) }
    val tw = remember(seed) { Array(24) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.6f + rnd.nextFloat() * 1.5f, rnd.nextFloat() * 6.28f) } }
    val motes = remember(seed) { Array(18) { floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.4f + rnd.nextFloat() * 0.8f) } }
    var tick by remember { mutableLongStateOf(0L) }
    var t by remember { mutableStateOf(1.3f) }
    if (animated) LaunchedEffect(world) {
        var last = 0L
        while (true) withFrameNanos { ns ->
            val dt = if (last == 0L) 0f else ((ns - last) / 1e9f).coerceIn(0f, 0.05f)
            last = ns
            t += dt
            tick = ns
        }
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            if (tick < 0L) return@Canvas
            val img = card
            if (img == null) {
                drawRect(Brush.verticalGradient(0f to Color(world.deep), horizon to look.haze, 1f to Color(world.deep)))
            } else {
                // Cover the box, the painting's horizon where it is asked for.
                val ph = WorldArt.HORIZON * 0.5f
                val s = maxOf(size.width / img.width, size.height * horizon / ph, size.height * (1f - horizon) / (img.height - ph))
                val dw = img.width * s
                val top = size.height * horizon - ph * s
                drawImage(
                    img, IntOffset.Zero, IntSize(img.width, img.height),
                    IntOffset(((size.width - dw) / 2f).toInt(), top.toInt()), IntSize(dw.toInt(), (img.height * s).toInt()),
                    filterQuality = FilterQuality.Medium
                )
            }
            val hy = size.height * horizon
            // Stars glinting above the horizon.
            for (p in tw) {
                val a = maxOf(0f, sin(t * p[2] + p[3])).let { it * it * it * it * it * it }
                if (a < 0.05f) continue
                val x = p[0] * size.width
                val y = p[1] * hy * 0.9f
                val r = 2.dp.toPx() + 4.dp.toPx() * a
                glows.draw(this, x, y, r * 2.2f, Color.White.toArgbInt(), a * 0.7f)
                drawLine(Color.White.copy(alpha = a * 0.8f), Offset(x - r, y), Offset(x + r, y), 1.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White.copy(alpha = a * 0.8f), Offset(x, y - r), Offset(x, y + r), 1.dp.toPx(), StrokeCap.Round)
            }
            if (animated) {
                // Light rising off the clouds.
                for ((i, m) in motes.withIndex()) {
                    val y = ((m[1] - t * 0.03f * m[2]) % 1f + 1f) % 1f
                    val yy = hy + (size.height - hy) * (1f - y) - size.height * 0.1f
                    val x = m[0] * size.width + sin(t * 0.7f + i) * 8.dp.toPx()
                    val a = (1f - abs(y - 0.5f) * 2f) * 0.8f
                    glows.draw(this, x, yy, (3.dp.toPx() + 3.dp.toPx() * m[2]), (if (i % 2 == 0) look.glow else look.accent).toArgbInt(), a)
                }
                // Beams from behind the horizon, swaying to a steady beat.
                val beat = ((t * 2.1f) % 1f).let { 1f - it }.let { it * it }
                for (i in 0 until 4) {
                    val u = i / 3f - 0.5f
                    val ang = u * 1.2f + sin(t * 0.35f + i) * 0.15f
                    val len = hy * 1.2f
                    val bx = size.width / 2f + u * size.width * 0.4f
                    val tx = bx + sin(ang) * len
                    val ty = hy - cos(ang) * len
                    val path = Path().apply { moveTo(bx - 4.dp.toPx(), hy); lineTo(tx - size.width * 0.03f, ty); lineTo(tx + size.width * 0.03f, ty); lineTo(bx + 4.dp.toPx(), hy); close() }
                    val c = if (i % 2 == 0) look.glow else look.accent
                    drawPath(path, Brush.linearGradient(listOf(c.copy(alpha = 0.10f + 0.18f * beat), c.copy(alpha = 0f)), Offset(bx, hy), Offset(tx, ty)), blendMode = BlendMode.Plus)
                }
            }
            if (locked) drawRect(Color(0xAA02040C))
        }
        if (locked) {
            Box(
                Modifier.align(Alignment.Center).size(min(44f, 999f).dp).clip(CircleShape).background(Color(0xCC050A1C)).border(1.dp, Ink.LineStrong, CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Lock, contentDescription = "Locked", tint = Ink.Dim, modifier = Modifier.size(20.dp)) }
        }
    }
}

fun durationText(ms: Long): String {
    val s = (ms / 1000).toInt().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

fun scoreText(v: Long): String = "%,d".format(v)

/**
 * A level's badge: its world's two lights in a rounded square, and the
 * arena's equalizer arch on its stage with the core inside. Small sizes (the
 * HUD), where a picture of the arena would be too fine to read.
 */
@Composable
fun LevelEmblem(level: CampaignLevel, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val w = level.world
    val a = Color(w.primary)
    val b = Color(w.secondary)
    val shape = RoundedCornerShape(size * 0.28f)
    Canvas(
        modifier.size(size).clip(shape)
            .background(Brush.linearGradient(listOf(Color(w.deep), a.copy(alpha = 0.55f), b.copy(alpha = 0.75f))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.5f), a.copy(alpha = 0.3f))), shape)
    ) {
        val s = this.size.width
        val cx = s / 2f
        val cy = s * 0.70f
        val r0 = s * 0.17f
        val r1 = s * 0.37f
        val bars = 13
        for (i in 0 until bars) {
            val t = i / (bars - 1f)
            val ang = PI * (1.0 - t)
            val c = cos(ang).toFloat()
            val sn = sin(ang).toFloat()
            val k = sin(t * PI).toFloat()
            val reach = r0 + (r1 - r0) * (0.65f + 0.35f * k)
            drawLine(
                Color.White.copy(alpha = 0.45f + 0.45f * k),
                Offset(cx + c * r0, cy - sn * r0), Offset(cx + c * reach, cy - sn * reach),
                strokeWidth = s * 0.042f, cap = StrokeCap.Round
            )
        }
        // The core: a small diamond in the arch.
        val d = s * 0.075f
        val core = Path().apply { moveTo(cx, cy - s * 0.09f - d); lineTo(cx + d, cy - s * 0.09f); lineTo(cx, cy - s * 0.09f + d); lineTo(cx - d, cy - s * 0.09f); close() }
        drawPath(core, Color.White)
        // The stage.
        drawLine(Color.White.copy(alpha = 0.85f), Offset(s * 0.16f, cy + s * 0.02f), Offset(s * 0.84f, cy + s * 0.02f), strokeWidth = s * 0.035f, cap = StrokeCap.Round)
    }
}

/** Four bars moving as music does: the menus' song is playing. */
@Composable
fun NowPlaying(color: Color, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "eq").animateFloat(0f, 1f, infiniteRepeatable(tween(1904, easing = LinearEasing)), label = "eq")
    Canvas(modifier.size(width = 28.dp, height = 22.dp)) {
        val w = size.width / 7f
        for (i in 0 until 4) {
            val ph = (t * 4f + i * 0.37f) * 2f * PI.toFloat()
            val h = size.height * (0.30f + 0.70f * (0.5f + 0.5f * sin(ph + i)).let { it * it })
            drawRoundRect(color, Offset(i * w * 2f, size.height - h), Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2f))
        }
    }
}
