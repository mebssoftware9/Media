package com.media.app

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
//  THE ARENA - each level's world, drawn live behind the lanes
//
//  Deep Impact is a dark blue futuristic arena: a stage silhouette on the
//  horizon under a great equalizer arch, blue energy lines, beams that
//  strike on the beat, a floor that rolls towards you in time, a crowd at
//  the front. It answers the actual song: the arch is the song's bands, the
//  beams its beats, the floor its bars.
//
//  And it answers the player: the light of the run (Run.light) is how lit
//  the arena is; combo milestones add to the stage (50 the background
//  wakes, 100 the lights intensify, 200 a wave through the arch, 500 gold,
//  1,000 everything); the last note sets off one impact before the results.
//  Bright effects stay brief and behind the lanes; nothing flashes the
//  whole screen.
//
//  The other worlds share the room and change its centrepiece and colours:
//  Void's floating geometry, Overload's turbine, Frostline's crystals,
//  Aftershock's broken rings.
// ============================================================================

/** What the arena hears and sees, set every frame. Levels are 0..1. */
class ArenaSignal {
    var low = 0f
    var mid = 0f
    var high = 0f
    /** The beat: 1 on it, falling away. */
    var beat = 0f
    /** The bar's first beat: 1 on it, falling away. */
    var bar = 0f
    /** Beats since the start: the floor rolls by it. */
    var beatPos = 0f
    /** How lit the arena is: the run's light. */
    var light = 1f
    /** The opening: from almost dark (0) to the full stage (1). */
    var reveal = 1f
    /** The highest combo milestone held now, 0 (none) to 7 (1,000). */
    var tier = 0
    /** Seconds since a milestone was reached, and which. */
    var burstAge = 9f
    var burstTier = 0
    /** Seconds since the finale impact; negative before it. */
    var impactAge = -1f
    /** A note just played: 1, falling away. */
    var hit = 0f
}

/** A soft white light, 64 px, made once: every glow is this sprite, tinted. */
internal val lightSprite: ImageBitmap by lazy {
    val n = 64
    val px = IntArray(n * n)
    val c = (n - 1) / 2f
    for (y in 0 until n) for (x in 0 until n) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val d2 = dx * dx + dy * dy
        val a = if (d2 >= 1f) 0f else exp(-d2 * 3.2f) * (1f - d2)
        px[y * n + x] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or 0x00FFFFFF
    }
    Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Glows drawn as the light sprite, tinted and added: cheap enough for every frame. */
internal class Glows {
    private val tints = HashMap<Int, ColorFilter>()

    fun draw(ds: DrawScope, x: Float, y: Float, rx: Float, ry: Float, argb: Int, alpha: Float) {
        val a = alpha.coerceIn(0f, 1f)
        if (a < 0.004f || rx < 0.5f || ry < 0.5f) return
        if (tints.size > 64) tints.clear()
        val f = tints.getOrPut(argb) { ColorFilter.tint(Color(argb or 0xFF000000.toInt()), BlendMode.SrcIn) }
        ds.drawImage(
            image = lightSprite,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(lightSprite.width, lightSprite.height),
            dstOffset = IntOffset((x - rx).toInt(), (y - ry).toInt()),
            dstSize = IntSize((rx * 2f).toInt().coerceAtLeast(2), (ry * 2f).toInt().coerceAtLeast(2)),
            alpha = a,
            colorFilter = f,
            blendMode = BlendMode.Plus,
            filterQuality = FilterQuality.Low
        )
    }

    fun draw(ds: DrawScope, x: Float, y: Float, r: Float, argb: Int, alpha: Float) = draw(ds, x, y, r, r, argb, alpha)
}

class Arena(val world: World, private val density: Float, seed: Long = 11L, private val rich: Boolean = true) {
    private val glows = Glows()
    private val path = Path()
    private val rnd = java.util.Random(seed)
    private fun dp(v: Float) = v * density

    /** Draw the beating core inside Deep Impact's arch. Off where a title sits there. */
    var core = true

    private val primary = Color(world.primary)
    private val secondary = Color(world.secondary)
    private val deep = Color(world.deep)
    private val gold = Ink.Gold

    // The equalizer arch: each bar's level, eased.
    private val barsN = 44
    private val bars = FloatArray(barsN)
    private val barPhase = FloatArray(barsN) { rnd.nextFloat() * 6.28f }

    // Haze in the beams.
    private val motesN = if (rich) 46 else 18
    private val mx = FloatArray(motesN) { rnd.nextFloat() }
    private val my = FloatArray(motesN) { rnd.nextFloat() }
    private val ms = FloatArray(motesN) { 0.3f + rnd.nextFloat() * 0.7f }

    // The crowd: x (0..1 of the width), height, phase, hands up.
    private val crowdN = 26
    private val cx = FloatArray(crowdN)
    private val ch = FloatArray(crowdN) { 0.75f + rnd.nextFloat() * 0.5f }
    private val cph = FloatArray(crowdN) { rnd.nextFloat() * 6.28f }
    private val chand = BooleanArray(crowdN) { rnd.nextFloat() < 0.35f }

    init {
        for (i in 0 until crowdN) {
            val side = if (i % 2 == 0) -1f else 1f
            val k = (i / 2) / (crowdN / 2f - 1f)
            cx[i] = 0.5f + side * (0.30f + k * 0.26f) + (rnd.nextFloat() - 0.5f) * 0.03f
        }
    }

    private var t = 0f
    private var sweep = 0f
    private var shown = 0.6f
    private var tierShown = 0f

    fun step(dt: Float, s: ArenaSignal) {
        t += dt
        sweep += dt * (0.35f + 0.25f * s.mid)
        val target = s.reveal * (0.38f + 0.62f * s.light)
        shown += (target - shown) * (1f - exp(-dt / 0.4f))
        tierShown += (s.tier - tierShown) * (1f - exp(-dt / 0.6f))
        for (i in 0 until barsN) {
            val v = spectrum(i, s)
            bars[i] = if (v > bars[i]) bars[i] + (v - bars[i]) * min(1f, dt * 22f) else bars[i] + (v - bars[i]) * min(1f, dt * 5f)
        }
        for (i in 0 until motesN) {
            my[i] -= dt * 0.012f * ms[i]
            mx[i] += dt * 0.004f * sin(t * 0.3f + i)
            if (my[i] < 0f) { my[i] = 1f; mx[i] = rnd.nextFloat() }
        }
    }

    /** One arch bar's level: the bass at its feet, the mids up its sides, the hats at the top. */
    private fun spectrum(i: Int, s: ArenaSignal): Float {
        val u = i / (barsN - 1f)
        val c = abs(u - 0.5f) * 2f // 1 at the feet, 0 at the top
        val band = s.low * c.pow(1.5f) + s.mid * (1f - abs(c - 0.5f) * 2f).coerceAtLeast(0f) + s.high * (1f - c).pow(2f)
        val wob = 0.5f + 0.5f * sin(t * (2.2f + (i % 5) * 0.4f) + barPhase[i])
        return (band * (0.65f + 0.35f * wob) + 0.18f * s.beat * c).coerceIn(0f, 1f)
    }

    // ---------------------------------------------------------------- draw --

    /**
     * The whole arena in [w] x [h], its stage centred at ([vx], [vy]): the
     * point the lanes run to.
     */
    fun draw(ds: DrawScope, w: Float, h: Float, vx: Float, vy: Float, s: ArenaSignal) {
        val L = shown
        drawSky(ds, w, h, vy, s, L)
        drawRoof(ds, w, vy, s, L)
        when (world) {
            World.DEEP_IMPACT -> drawArch(ds, w, vx, vy, s, L)
            World.VOID -> drawVoid(ds, w, vx, vy, s, L)
            World.OVERLOAD -> drawTurbine(ds, w, vx, vy, s, L)
            World.FROSTLINE -> drawCrystals(ds, w, vx, vy, s, L)
            World.AFTERSHOCK -> drawShards(ds, w, vx, vy, s, L)
            World.MIRAGE -> drawSun(ds, w, vx, vy, s, L)
            World.REACTOR -> drawReactor(ds, w, vx, vy, s, L)
            World.ECLIPSE -> drawEclipse(ds, w, vx, vy, s, L)
        }
        drawBeams(ds, w, h, vx, vy, s, L)
        drawStage(ds, w, vx, vy, s, L)
        drawFloor(ds, w, h, vx, vy, s, L)
        drawMotes(ds, w, h, vy, L)
        drawImpact(ds, w, vx, vy, s)
        drawCrowd(ds, w, h, s, L)
    }

    private fun drawSky(ds: DrawScope, w: Float, h: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        drawRect(
            Brush.verticalGradient(
                0f to Color(0xFF010208),
                (vy / h * 0.55f) to lerp(Color(0xFF010208), deep, 0.8f),
                (vy / h) to lerp(deep, primary, 0.10f + 0.06f * L),
                min(1f, vy / h + 0.02f) to Color(0xFF02040C),
                1f to Color(0xFF010208)
            ),
            size = Size(w, h)
        )
        // The stage's glow on the haze: the bass breathes it.
        val r = w * (0.75f + 0.08f * s.low)
        glows.draw(this, w / 2f, vy, r, r * 0.62f, world.primary, (0.16f + 0.22f * s.low + 0.10f * min(tierShown, 3f) / 3f) * L)
        glows.draw(this, w / 2f, vy - w * 0.2f, w * 0.55f, w * 0.4f, world.secondary, (0.06f + 0.05f * s.mid) * L)
    }

    /** Roof trusses, far above: the size of the room. */
    private fun drawRoof(ds: DrawScope, w: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val c = primary.copy(alpha = (0.07f + 0.05f * s.bar) * (0.4f + 0.6f * L))
        for (k in 0 until 5) {
            val y0 = vy * (0.05f + k * 0.11f)
            path.reset()
            path.moveTo(-w * 0.1f, y0 + vy * 0.25f)
            path.quadraticTo(w / 2f, y0 - vy * 0.08f, w * 1.1f, y0 + vy * 0.25f)
            drawPath(path, c, style = Stroke(dp(1f)))
        }
        for (k in -4..4) {
            val x = w / 2f + k * w * 0.16f
            drawLine(c, Offset(x * 1.6f - w * 0.3f, 0f), Offset(w / 2f + k * w * 0.06f, vy * 0.62f), strokeWidth = dp(1f))
        }
    }

    // ------------------------------------------------------- centrepieces --

    private fun drawArch(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.40f, vy * 0.80f)
        val inner = R * 0.56f
        val len = R - inner
        val wave = if (s.burstAge < 1.2f && s.burstTier >= 5) s.burstAge / 1.2f else -1f
        // Behind the arch: its own light.
        glows.draw(this, vx, vy - R * 0.35f, R * 1.25f, R * 0.95f, world.primary, (0.12f + 0.18f * s.low) * L)
        // The bars.
        val stroke = max(dp(2.2f), (PI * inner / barsN).toFloat() * 0.55f)
        for (i in 0 until barsN) {
            val a = PI + PI * (i + 0.5) / barsN
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            var v = bars[i]
            if (wave >= 0f) {
                val u = abs(i / (barsN - 1f) - 0.5f) * 2f
                v = max(v, (1f - abs(u - wave) * 5f).coerceIn(0f, 1f))
            }
            val x0 = vx + ca * inner; val y0 = vy + sa * inner
            val l = len * (0.12f + 0.88f * v)
            val x1 = vx + ca * (inner + l); val y1 = vy + sa * (inner + l)
            val goldK = if (tierShown >= 5.5f) min(1f, tierShown - 5.5f) else 0f
            val col = lerp(lerp(primary, secondary, (i % 7) / 14f + v * 0.35f), gold, goldK * 0.7f)
            drawLine(col.copy(alpha = (0.22f + 0.55f * v) * L), Offset(x0, y0), Offset(x1, y1), strokeWidth = stroke, cap = StrokeCap.Round)
            if (v > 0.55f) glows.draw(this, x1, y1, stroke * 3.2f, col.toArgbInt(), (v - 0.5f) * 0.9f * L)
        }
        // The inner ring: a blue energy line.
        path.reset()
        path.addArc(androidx.compose.ui.geometry.Rect(vx - inner * 0.93f, vy - inner * 0.93f, vx + inner * 0.93f, vy + inner * 0.93f), 180f, 180f)
        drawPath(path, primary.copy(alpha = (0.35f + 0.5f * s.beat) * L), style = Stroke(dp(2f)))
        path.reset()
        path.addArc(androidx.compose.ui.geometry.Rect(vx - R * 1.04f, vy - R * 1.04f, vx + R * 1.04f, vy + R * 1.04f), 180f, 180f)
        drawPath(path, secondary.copy(alpha = (0.10f + 0.20f * s.bar) * L), style = Stroke(dp(1.2f)))
        // A screen inside the arch: the core, beating (or, on Home, the
        // light behind the game's name).
        glows.draw(this, vx, vy - inner * 0.42f, inner * 0.75f, inner * 0.5f, world.primary, (0.10f + 0.35f * s.beat + 0.12f * s.hit) * L)
        if (!core) return@with
        diamond(this, vx, vy - inner * 0.42f, inner * (0.18f + 0.03f * s.beat), primary.copy(alpha = (0.55f + 0.4f * s.beat) * L), dp(2f))
        diamond(this, vx, vy - inner * 0.42f, inner * 0.08f, Ink.LanesBright[0].copy(alpha = (0.6f + 0.4f * s.beat) * L), 0f)
    }

    private fun diamond(ds: DrawScope, x: Float, y: Float, r: Float, c: Color, stroke: Float) = with(ds) {
        path.reset()
        path.moveTo(x, y - r); path.lineTo(x + r * 0.8f, y); path.lineTo(x, y + r); path.lineTo(x - r * 0.8f, y); path.close()
        if (stroke > 0f) drawPath(path, c, style = Stroke(stroke)) else drawPath(path, c)
    }

    private fun drawVoid(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.38f, vy * 0.8f)
        glows.draw(this, vx, vy - R * 0.4f, R * 1.3f, R, world.primary, (0.16f + 0.2f * s.low) * L)
        for (k in 0 until 7) {
            val a = t * (0.15f + k * 0.03f) + k * 0.9f
            val px = vx + cos(a) * R * (0.35f + 0.09f * k)
            val py = vy - R * 0.45f + sin(a * 1.3f) * R * 0.32f
            val r = R * (0.09f + 0.03f * (k % 3)) * (1f + 0.15f * s.beat)
            polygon(this, px, py, r, 3 + k % 3, a * 1.7f, lerp(primary, secondary, k / 7f).copy(alpha = (0.4f + 0.4f * s.mid) * L), dp(1.6f))
        }
        polygon(this, vx, vy - R * 0.45f, R * (0.3f + 0.04f * s.beat), 6, t * 0.2f, primary.copy(alpha = 0.7f * L), dp(2f))
    }

    private fun drawTurbine(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.36f, vy * 0.78f)
        val cy = vy - R * 0.42f
        glows.draw(this, vx, cy, R * 1.3f, R * 1.05f, world.primary, (0.16f + 0.25f * s.low) * L)
        val teeth = 18
        for (i in 0 until teeth) {
            val a = t * 0.6f + i * 2f * PI.toFloat() / teeth
            val r0 = R * 0.55f; val r1 = R * (0.78f + 0.1f * s.low)
            drawLine(lerp(primary, secondary, (i % 3) / 3f).copy(alpha = 0.65f * L), Offset(vx + cos(a) * r0, cy + sin(a) * r0), Offset(vx + cos(a) * r1, cy + sin(a) * r1), strokeWidth = dp(5f), cap = StrokeCap.Round)
        }
        drawCircle(primary.copy(alpha = 0.6f * L), R * 0.5f, Offset(vx, cy), style = Stroke(dp(3f)))
        drawCircle(secondary.copy(alpha = (0.4f + 0.5f * s.beat) * L), R * 0.22f, Offset(vx, cy), style = Stroke(dp(2f)))
    }

    private fun drawCrystals(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.40f, vy * 0.82f)
        glows.draw(this, vx, vy - R * 0.35f, R * 1.3f, R, world.primary, (0.14f + 0.2f * s.low) * L)
        val n = 9
        for (i in 0 until n) {
            val u = i / (n - 1f) - 0.5f
            val hgt = R * (0.5f + 0.5f * (1f - abs(u) * 1.6f).coerceAtLeast(0.1f)) * (0.9f + 0.1f * s.beat)
            val x = vx + u * R * 1.7f
            val bw = R * 0.09f
            path.reset()
            path.moveTo(x - bw, vy); path.lineTo(x, vy - hgt); path.lineTo(x + bw, vy); path.close()
            drawPath(path, Brush.verticalGradient(listOf(secondary.copy(alpha = 0.55f * L), primary.copy(alpha = 0.12f * L)), startY = vy - hgt, endY = vy))
            drawPath(path, secondary.copy(alpha = 0.7f * L), style = Stroke(dp(1.2f)))
        }
    }

    private fun drawShards(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.38f, vy * 0.8f)
        val cy = vy - R * 0.4f
        glows.draw(this, vx, cy, R * 1.3f, R, world.primary, (0.16f + 0.22f * s.low) * L)
        for (k in 0 until 3) {
            val r = R * (0.35f + k * 0.2f)
            for (seg in 0 until 6) {
                val a0 = seg * 60f + k * 17f + t * (6f + k * 3f)
                path.reset()
                path.addArc(androidx.compose.ui.geometry.Rect(vx - r, cy - r, vx + r, cy + r), a0, 38f)
                drawPath(path, lerp(primary, secondary, k / 3f).copy(alpha = (0.5f + 0.3f * s.beat) * L), style = Stroke(dp(3f), cap = StrokeCap.Round))
            }
        }
    }

    /** Mirage: a low sun, solid above and slatted below, the slats drifting down. */
    private fun drawSun(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.40f, vy * 0.8f) * 0.62f
        val cy = vy - R * 0.42f
        glows.draw(this, vx, cy, R * 2.1f, R * 1.6f, world.secondary, (0.18f + 0.25f * s.low) * L)
        val r = R * (1f + 0.02f * s.beat)
        val brush = Brush.verticalGradient(listOf(secondary.copy(alpha = 0.95f * L), primary.copy(alpha = 0.9f * L)), startY = cy - R, endY = cy + R)
        clipRect(vx - r, cy - r, vx + r, cy) { drawCircle(brush, r, Offset(vx, cy)) }
        val n = 6
        val step = R / n
        val drift = (t * 0.35f) % 1f
        for (i in -1 until n) {
            val top = max(cy, cy + (i + drift) * step)
            val gap = step * (0.12f + 0.5f * max(0f, i + drift) / n)
            val bottom = min(cy + (i + 1 + drift) * step - gap, vy)
            if (bottom > top) clipRect(vx - r, top, vx + r, bottom) { drawCircle(brush, r, Offset(vx, cy)) }
        }
    }

    /** Reactor: a hexagonal core in three turning rings, beating. */
    private fun drawReactor(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.36f, vy * 0.78f)
        val cy = vy - R * 0.42f
        glows.draw(this, vx, cy, R * 1.3f, R * 1.05f, world.primary, (0.18f + 0.28f * s.low) * L)
        for (k in 0 until 3) {
            rotate(k * 60f + t * (8f + 5f * k), Offset(vx, cy)) {
                drawOval(
                    lerp(primary, secondary, k / 2f).copy(alpha = (0.45f + 0.35f * s.mid) * L),
                    Offset(vx - R * 0.8f, cy - R * 0.26f), Size(R * 1.6f, R * 0.52f), style = Stroke(dp(2.4f))
                )
            }
        }
        polygon(this, vx, cy, R * (0.26f + 0.05f * s.beat), 6, t * 0.4f, primary.copy(alpha = 0.85f * L), dp(2.6f))
        glows.draw(this, vx, cy, R * 0.42f, world.primary, (0.3f + 0.5f * s.beat + 0.2f * s.hit) * L)
        drawCircle(secondary.copy(alpha = (0.5f + 0.5f * s.beat) * L), R * 0.08f, Offset(vx, cy))
    }

    /** Eclipse: a black sun, its corona the song's bands all round it. */
    private fun drawEclipse(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val R = min(w * 0.38f, vy * 0.8f)
        val cy = vy - R * 0.45f
        val r0 = R * 0.34f
        glows.draw(this, vx, cy, R * 1.2f, R, world.primary, (0.16f + 0.22f * s.low) * L)
        val rays = barsN * 2
        for (i in 0 until rays) {
            val v = bars[i % barsN]
            val a = 2f * PI.toFloat() * i / rays + t * 0.05f
            val l = R * (0.08f + 0.42f * v)
            drawLine(
                lerp(primary, secondary, v).copy(alpha = (0.25f + 0.55f * v) * L),
                Offset(vx + cos(a) * r0 * 1.05f, cy + sin(a) * r0 * 1.05f), Offset(vx + cos(a) * (r0 + l), cy + sin(a) * (r0 + l)),
                strokeWidth = dp(2.4f), cap = StrokeCap.Round
            )
        }
        glows.draw(this, vx, cy, r0 * 1.6f, world.secondary, (0.35f + 0.4f * s.beat) * L)
        drawCircle(deep.copy(alpha = min(1f, 0.4f + L)), r0, Offset(vx, cy))
        drawCircle(secondary.copy(alpha = (0.6f + 0.4f * s.beat) * L), r0, Offset(vx, cy), style = Stroke(dp(2.2f)))
    }

    private fun polygon(ds: DrawScope, x: Float, y: Float, r: Float, n: Int, rot: Float, c: Color, stroke: Float) = with(ds) {
        path.reset()
        for (i in 0..n) {
            val a = rot + i * 2f * PI.toFloat() / n
            if (i == 0) path.moveTo(x + cos(a) * r, y + sin(a) * r) else path.lineTo(x + cos(a) * r, y + sin(a) * r)
        }
        drawPath(path, c, style = Stroke(stroke))
    }

    // -------------------------------------------------------------- beams --

    private fun drawBeams(ds: DrawScope, w: Float, h: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) {
        val n = if (tierShown >= 3.5f) 10 else 6
        val strike = s.beat * 0.6f + s.bar * 0.4f
        val reach = h * 0.95f
        for (i in 0 until n) {
            val side = if (i % 2 == 0) -1f else 1f
            val k = i / 2
            val baseX = vx + side * w * (0.10f + 0.11f * k)
            val swing = sin(sweep + k * 1.3f + (if (side < 0) 0f else 1.7f)) * 0.22f
            val ang = (-PI / 2).toFloat() + side * (0.18f + 0.16f * k) + swing
            val tipX = baseX + cos(ang) * reach
            val tipY = vy + sin(ang) * reach
            val spread = w * (0.05f + 0.02f * k)
            val nx = -sin(ang); val ny = cos(ang)
            val col = if (tierShown >= 5.5f && k == 0) gold else if (k % 2 == 0) primary else secondary
            val a = (0.05f + 0.16f * strike + 0.04f * s.hit) * L * (if (k >= 3) min(1f, tierShown - 3f) else 1f)
            if (a < 0.005f) continue
            path.reset()
            path.moveTo(baseX - nx * dp(3f), vy - ny * dp(3f))
            path.lineTo(tipX - nx * spread, tipY - ny * spread)
            path.lineTo(tipX + nx * spread, tipY + ny * spread)
            path.lineTo(baseX + nx * dp(3f), vy + ny * dp(3f))
            path.close()
            ds.drawPath(path, Brush.linearGradient(listOf(col.copy(alpha = a * 2.2f), col.copy(alpha = a), Color.Transparent), start = Offset(baseX, vy), end = Offset(tipX, tipY)), blendMode = BlendMode.Plus)
            glows.draw(ds, baseX, vy, dp(14f) + dp(10f) * strike, col.toArgbInt(), (0.35f + 0.6f * strike) * L)
        }
    }

    // -------------------------------------------------------------- stage --

    private fun drawStage(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val top = w * 0.30f
        val bottom = w * 0.46f
        val hgt = dp(16f)
        path.reset()
        path.moveTo(vx - top, vy - hgt * 0.2f); path.lineTo(vx + top, vy - hgt * 0.2f)
        path.lineTo(vx + bottom, vy + hgt); path.lineTo(vx - bottom, vy + hgt); path.close()
        drawPath(path, Color(0xFF02050F))
        // The stage's edge: blue energy lines.
        val edge = primary.copy(alpha = (0.55f + 0.4f * s.beat) * L)
        drawLine(edge, Offset(vx - top, vy - hgt * 0.2f), Offset(vx + top, vy - hgt * 0.2f), strokeWidth = dp(2f))
        drawLine(secondary.copy(alpha = 0.4f * L), Offset(vx - bottom, vy + hgt), Offset(vx + bottom, vy + hgt), strokeWidth = dp(1.2f))
        glows.draw(this, vx, vy, top * 1.1f, dp(16f), world.primary, (0.35f + 0.4f * s.beat) * L)
        // Towers either side.
        for (side in intArrayOf(-1, 1)) {
            val x = vx + side * w * 0.43f
            val th = vy * 0.42f
            drawRect(Color(0xFF02050F), Offset(x - dp(7f), vy - th), Size(dp(14f), th + hgt))
            for (j in 0 until 6) {
                val ly = vy - th + j * th / 6f + dp(6f)
                val on = ((j + (s.beatPos.toInt() and 3)) % 3 == 0)
                drawRect((if (on) primary else secondary).copy(alpha = (if (on) 0.85f else 0.25f) * L), Offset(x - dp(4f), ly), Size(dp(8f), dp(3f)))
            }
        }
    }

    // -------------------------------------------------------------- floor --

    private fun drawFloor(ds: DrawScope, w: Float, h: Float, vx: Float, vy: Float, s: ArenaSignal, L: Float) = with(ds) {
        val floorTop = vy + dp(16f)
        glows.draw(this, vx, floorTop, w * 0.65f, (h - vy) * 0.35f, world.primary, (0.18f + 0.22f * s.low) * L)
        // Lines across, rolling towards you a beat at a time.
        val roll = s.beatPos - kotlin.math.floor(s.beatPos)
        for (k in 0 until 10) {
            val z = (k + 1f - roll) / 10f // 1 far .. 0 near
            if (z <= 0f) continue
            val p = (1f - z).pow(2.2f)
            val y = floorTop + (h - floorTop) * p
            val a = (0.05f + 0.15f * p) * (0.5f + 0.5f * L) * (0.7f + 0.3f * s.bar)
            drawLine(primary.copy(alpha = a), Offset(0f, y), Offset(w, y), strokeWidth = dp(1f) + dp(1f) * p)
        }
        // Lines out, from the stage.
        for (k in -6..6) {
            val xb = vx + k * w * 0.16f
            drawLine(primary.copy(alpha = 0.07f * (0.5f + 0.5f * L)), Offset(vx + k * w * 0.03f, floorTop), Offset(xb, h), strokeWidth = dp(1f))
        }
    }

    private fun drawMotes(ds: DrawScope, w: Float, h: Float, vy: Float, L: Float) {
        for (i in 0 until motesN) {
            val y = my[i] * vy * 1.25f
            glows.draw(ds, mx[i] * w, y, dp(2.2f) * ms[i] + dp(1f), world.secondary, 0.35f * ms[i] * L)
        }
    }

    private fun drawImpact(ds: DrawScope, w: Float, vx: Float, vy: Float, s: ArenaSignal) = with(ds) {
        val a = s.impactAge
        if (a < 0f || a > 1.6f) return
        val p = a / 1.6f
        val r = w * (0.1f + 1.1f * sqrt(p))
        val fade = 1f - p
        drawCircle(Ink.LanesBright[0].copy(alpha = 0.75f * fade), r, Offset(vx, vy), style = Stroke(dp(6f) * fade + dp(1f)))
        drawCircle(secondary.copy(alpha = 0.5f * fade), r * 0.8f, Offset(vx, vy), style = Stroke(dp(3f) * fade + dp(1f)))
        glows.draw(this, vx, vy, w * 0.9f, w * 0.6f, world.primary, 0.5f * fade)
    }

    // -------------------------------------------------------------- crowd --

    private fun drawCrowd(ds: DrawScope, w: Float, h: Float, s: ArenaSignal, L: Float) = with(ds) {
        val base = h + dp(6f)
        val rim = primary.copy(alpha = (0.35f + 0.35f * s.beat) * L)
        val handsUp = s.tier >= 4 || (s.burstAge < 1.5f && s.burstTier >= 3)
        for (i in 0 until crowdN) {
            val x = cx[i] * w
            val sc = dp(1f) * (0.9f + ch[i] * 0.35f) * (if (abs(cx[i] - 0.5f) > 0.4f) 1.15f else 1f)
            val bob = (0.5f + 0.5f * sin(s.beatPos * 2f * PI.toFloat() + cph[i])) * s.beat * dp(5f)
            val headR = 10f * sc
            val shoulderW = 26f * sc
            val bodyTop = base - 46f * sc * ch[i] - bob
            val headY = bodyTop - headR * 1.25f
            if (chand[i] && handsUp) {
                val armX = x + (if (i % 2 == 0) shoulderW * 0.6f else -shoulderW * 0.6f)
                drawLine(Color(0xFF01030A), Offset(x, bodyTop + headR), Offset(armX, headY - headR * 2.2f), strokeWidth = 6f * sc, cap = StrokeCap.Round)
                drawLine(rim, Offset(armX, headY - headR * 2.2f), Offset(armX + sc, headY - headR * 2.0f), strokeWidth = 3f * sc, cap = StrokeCap.Round)
            }
            path.reset()
            path.moveTo(x - shoulderW, base)
            path.quadraticTo(x - shoulderW, bodyTop, x, bodyTop)
            path.quadraticTo(x + shoulderW, bodyTop, x + shoulderW, base)
            path.close()
            drawPath(path, Color(0xFF01030A))
            drawCircle(Color(0xFF01030A), headR, Offset(x, headY))
            // The stage's light on their edges.
            drawArcRim(this, x, headY, headR, rim)
        }
    }

    private fun drawArcRim(ds: DrawScope, x: Float, y: Float, r: Float, c: Color) = with(ds) {
        path.reset()
        path.addArc(androidx.compose.ui.geometry.Rect(x - r, y - r, x + r, y + r), 200f, 140f)
        drawPath(path, c, style = Stroke(r * 0.22f))
    }
}

internal fun lerp(a: Color, b: Color, t: Float): Color {
    val k = t.coerceIn(0f, 1f)
    return Color(a.red + (b.red - a.red) * k, a.green + (b.green - a.green) * k, a.blue + (b.blue - a.blue) * k, a.alpha + (b.alpha - a.alpha) * k)
}

internal fun Color.toArgbInt(): Int =
    ((alpha * 255f).toInt() shl 24) or ((red * 255f).toInt() shl 16) or ((green * 255f).toInt() shl 8) or (blue * 255f).toInt()

/** The arena with no song: a steady 126 BPM and a slow made-up groove, for the menus. */
class AttractSignal(private val bpm: Float = 126f) {
    val signal = ArenaSignal()
    private var time = 0f

    fun step(dt: Float) {
        time += dt
        val beatLen = 60f / bpm
        val pos = time / beatLen
        val inBeat = pos - kotlin.math.floor(pos)
        signal.beatPos = pos
        signal.beat = exp(-inBeat * beatLen / 0.16f)
        signal.bar = if ((pos.toInt() and 3) == 0) signal.beat else signal.bar * exp(-dt / 0.2f)
        signal.low = 0.45f + 0.4f * signal.beat
        signal.mid = 0.35f + 0.2f * sin(time * 1.3f) * sin(time * 0.37f)
        signal.high = 0.3f + 0.25f * (if ((pos * 2f).toInt() % 2 == 1) exp(-((pos * 2f) % 1f) * 4f) else 0f)
        signal.light = 0.85f
        signal.reveal = 1f
    }
}
