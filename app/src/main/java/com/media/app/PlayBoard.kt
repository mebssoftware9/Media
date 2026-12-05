package com.media.app

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// ============================================================================
//  THE BOARD - four lanes pouring out of the cover, over the song's world
//
//  The cover sits at the top, beating with the kick; the lanes come out of
//  it towards the line at the bottom where the notes are played. Behind it
//  all is the song's Living World, lit by how well it is being played.
//
//  Everything you see answers the music: beat lines cross the lanes on the
//  beat (brighter on the bar), the receptors pulse on the beat, the cover
//  on the kick. Every judgement is seen at once (a flash, a ring, sparks,
//  the word) and felt (a tick under the finger).
//
//  Plain state and drawing, no composition: PlayScreen.kt runs it.
// ============================================================================

class Board(
    val chart: Chart,
    val run: Run,
    val look: Look,
    private val shape: SoundShape?,
    val settings: GameSettings,
    diff: Difficulty,
    private val best: Best?,
    private val density: Float,
    private val measurer: TextMeasurer,
    val showHowTo: Boolean
) {
    val lookMs = settings.lookMs(diff)
    private val effects = settings.effects

    // ---- geometry, px ----
    var w = 1f; private set
    var h = 1f; private set
    private var top = 0f
    private var cx = 0f
    private var pw = 1f
    private var coverS = 1f
    private var coverY = 0f
    private var horizon = 0f
    var hitY = 0f; private set
    private var topW = 1f

    private fun dp(v: Float) = v * density

    private var bottomInset = 0f

    fun laidOut(width: Float, height: Float, insetTop: Float, insetBottom: Float): Boolean =
        w == width && h == height && top == insetTop && bottomInset == insetBottom

    fun layout(width: Float, height: Float, insetTop: Float, insetBottom: Float) {
        w = width; h = height; top = insetTop; bottomInset = insetBottom
        cx = w / 2f
        pw = min(w - dp(20f), dp(480f))
        coverS = (min(w, h) * 0.2f).coerceIn(dp(64f), dp(124f))
        coverY = top + dp(66f) + coverS / 2f
        horizon = coverY + coverS / 2f + dp(6f)
        hitY = h - insetBottom - (h * 0.13f).coerceIn(dp(72f), dp(116f))
        topW = coverS * 0.92f
        frame.w = w; frame.h = h; frame.density = density
        frame.coverCx = cx; frame.coverCy = coverY; frame.coverSize = coverS; frame.textTop = h
    }

    /** Which lane a finger at [x] plays: the columns under the line, the edges to the outer lanes. */
    fun laneAt(x: Float): Int = ((x - (cx - pw / 2f)) / (pw / 4f)).toInt().coerceIn(0, 3)

    private class Proj { var y = 0f; var w = 0f; var p = 0f }
    private val pr = Proj()

    private fun proj(u: Float): Proj {
        val p = if (u <= 1f) max(0f, u).pow(1.6f) else 1f + (u - 1f) * 1.6f
        pr.p = p
        pr.y = horizon + (hitY - horizon) * p
        pr.w = topW + (pw - topW) * p
        return pr
    }

    // ---- colours ----
    private val pal = look.palette
    private val kick = if (look.kind == WorldKind.MINIMAL) Ink.Accent.toArgb() else pal.main
    private val snare = pal.bright
    private val hat = pal.second
    private fun noteArgb(v: Voice) = when (v) { Voice.KICK -> kick; Voice.SNARE -> snare; Voice.HAT -> hat }
    private fun laneArgb(l: Int) = if (l == 1 || l == 2) kick else snare
    private val bad = Ink.Bad.toArgb()

    // ---- the world ----
    private val scene = WorldScene.create(look.kind, chart.notes.size.toLong() * 31 + chart.bpm, if (effects) 0.85f else 0.45f)
    private val signal = WorldSignal()
    private val frame = WorldFrame()
    private val painter = GamePainter()
    private var lightShown = run.light
    private var kickAge = 9f

    // ---- feedback ----
    val down = BooleanArray(4)
    private val flash = FloatArray(4)
    private val missFx = FloatArray(4)
    private val sN = 96
    private val sx = FloatArray(sN); private val sy = FloatArray(sN)
    private val svx = FloatArray(sN); private val svy = FloatArray(sN)
    private val sAge = FloatArray(sN) { 9f }; private val sCol = IntArray(sN)
    private val rLaneOfSpark = IntArray(sN)
    private var sNext = 0
    private val rN = 12
    private val rLane = IntArray(rN); private val rAge = FloatArray(rN) { 9f }; private val rCol = IntArray(rN)
    private var rNext = 0
    private var pop: Judgement? = null
    private var popAge = 9f
    private var popSub = ""
    private var milestone = 0
    private var milestoneAge = 9f
    private val coverRings = FloatArray(4) { 9f }
    private var coverRingNext = 0
    var failedAt = Float.NaN; private set
    private var drawFrom = 0
    private val rnd = java.util.Random(7)
    private val path = Path()

    fun press(lane: Int) {
        down[lane] = true
        flash[lane] = max(flash[lane], 0.5f)
    }

    fun release(lane: Int) {
        down[lane] = false
    }

    /** A judgement: seen at once. */
    fun onEvent(e: HitEvent) {
        val l = e.lane
        if (e.judgement == Judgement.MISS) {
            missFx[l] = 1f
            pop = Judgement.MISS; popAge = 0f; popSub = ""
            return
        }
        flash[l] = 1f
        // The player's hit is the world's hit.
        val p = when (e.judgement) { Judgement.PERFECT -> 1f; Judgement.GREAT -> 0.75f; else -> 0.5f } * (if (e.hold) 0.5f else 1f)
        if (e.voice == Voice.KICK) { signal.hitKick(p); kickAge = 0f } else signal.hitSnare(p)
        val c = noteArgb(e.voice)
        rLane[rNext] = l; rAge[rNext] = 0f; rCol[rNext] = c; rNext = (rNext + 1) % rN
        if (effects) {
            val n = if (e.judgement == Judgement.PERFECT) 10 else 6
            for (k in 0 until n) {
                sx[sNext] = 0f; sy[sNext] = 0f
                svx[sNext] = (rnd.nextFloat() - 0.5f) * dp(260f)
                svy[sNext] = -dp(120f) - rnd.nextFloat() * dp(300f)
                sAge[sNext] = 0f; sCol[sNext] = c
                rLaneOfSpark[sNext] = l
                sNext = (sNext + 1) % sN
            }
        }
        if (e.hold) return
        pop = e.judgement; popAge = 0f
        popSub = if (e.judgement == Judgement.PERFECT) "" else if (e.offsetMs < 0f) "early" else "late"
        val c2 = run.combo
        if (c2 == 25 || c2 == 50 || (c2 >= 100 && c2 % 100 == 0)) {
            milestone = c2; milestoneAge = 0f
            coverRings[coverRingNext] = 0f; coverRingNext = (coverRingNext + 1) % coverRings.size
        }
    }

    /** Once a frame, before drawing: [now] is the song time the frame shows. */
    fun step(dt: Float, now: Float, playing: Boolean) {
        for (l in 0 until 4) {
            flash[l] = if (down[l]) max(flash[l] - dt * 2f, 0.42f) else max(0f, flash[l] - dt * 4f)
            missFx[l] = max(0f, missFx[l] - dt * 3f)
        }
        for (i in 0 until sN) if (sAge[i] < 1f) {
            sAge[i] += dt
            sx[i] += svx[i] * dt; sy[i] += svy[i] * dt; svy[i] += dp(700f) * dt
        }
        for (i in 0 until rN) if (rAge[i] < 1f) rAge[i] += dt
        for (i in coverRings.indices) if (coverRings[i] < 2f) coverRings[i] += dt
        popAge += dt
        milestoneAge += dt
        val target = if (run.failed) 0f else run.light
        lightShown += (target - lightShown) * (1f - exp(-dt / 0.35f))
        if (run.failed && failedAt.isNaN()) failedAt = now
        listen(dt, now, playing && now >= 0f)
        kickAge += dt
        scene.advance(dt, signal)
    }

    /**
     * The world hears the song's bands as always, louder the more light
     * there is; but its hits are the player's: a note played strikes the
     * world, a note missed leaves it still. Played perfectly, it moves
     * exactly as the music alone would move it.
     */
    private fun listen(dt: Float, now: Float, playing: Boolean) {
        val target = if (playing) 1f else 0f
        signal.energy += (target - signal.energy) * (1f - exp(-dt / if (target > signal.energy) 0.35f else 0.9f))
        var bass = 0f
        var mid = 0f
        var hats = 0f
        if (shape != null && playing) {
            val k = 0.45f + 0.55f * lightShown
            val pos = now.toLong() + 30L
            bass = shape.low.levelAt(pos) * k
            mid = shape.mid.levelAt(pos) * k
            hats = shape.high.levelAt(pos) * k
        }
        signal.follow(dt, bass, mid, hats)
    }

    // ------------------------------------------------------------ draw --

    fun draw(ds: DrawScope, now: Float) {
        val surging = run.surgeOn(now)
        painter.scope = ds
        painter.additive = true
        painter.fade = if (surging) 1f else 0.2f + 0.8f * lightShown
        if (!failedAt.isNaN()) painter.fade *= max(0f, 1f - (now - failedAt) / 900f)
        scene.draw(painter, frame, signal, pal)
        painter.fade = 1f
        drawBed(ds, now, surging)
        drawCover(ds, now)
        drawReceptors(ds, now)
        drawNotes(ds, now)
        drawFx(ds)
        drawWords(ds, now, surging)
        drawHud(ds, now)
    }

    private fun drawBed(ds: DrawScope, now: Float, surging: Boolean) = with(ds) {
        val pB = (h - horizon) / (hitY - horizon)
        val wB = topW + (pw - topW) * pB
        path.reset()
        path.moveTo(cx - topW / 2f, horizon); path.lineTo(cx + topW / 2f, horizon)
        path.lineTo(cx + wB / 2f, h); path.lineTo(cx - wB / 2f, h); path.close()
        drawPath(path, Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.12f), Color.Black.copy(alpha = 0.66f)), startY = horizon, endY = h))
        // Pressed and missed lanes light up their whole length.
        for (l in 0 until 4) {
            val f = max(flash[l], missFx[l])
            if (f <= 0.01f) continue
            val c = Color(if (missFx[l] > flash[l]) bad else laneArgb(l))
            val a = (l - 2) / 4f
            val b = (l - 1) / 4f
            path.reset()
            path.moveTo(cx + a * topW, horizon); path.lineTo(cx + b * topW, horizon)
            path.lineTo(cx + b * pw, hitY); path.lineTo(cx + a * pw, hitY); path.close()
            drawPath(path, Brush.verticalGradient(listOf(c.copy(alpha = 0f), c.copy(alpha = 0.24f * f)), startY = horizon, endY = hitY))
        }
        val line = Color(pal.main).copy(alpha = 0.22f)
        for (i in 0..4) {
            val f = (i - 2) / 4f
            drawLine(line, Offset(cx + f * topW, horizon), Offset(cx + f * wB, h), strokeWidth = dp(1f))
        }
        // Beat lines, brighter on the bar.
        val beats = chart.beatsMs
        var i = firstAtOrAfter(beats, now - 100f)
        while (i < beats.size) {
            val u = 1f - (beats[i] - now) / lookMs
            if (u < 0f) break
            if (u <= 1f) {
                val p = proj(u)
                val bar = (i - chart.barPhase) % 4 == 0
                val a = (if (bar) 0.2f else 0.07f) * min(1f, u * 3f)
                drawLine(Color.White.copy(alpha = a), Offset(cx - p.w / 2f, p.y), Offset(cx + p.w / 2f, p.y), strokeWidth = dp(if (bar) 1.6f else 1f))
            }
            i++
        }
        // Surge: the lanes' edges fill from the line up; full, they burn.
        val s = run.surgeShown(now)
        if (s > 0.01f) {
            val c = Color(if (surging) Ink.Gold.toArgb() else pal.bright)
            val pulse = if (surging) 0.75f + 0.25f * sin(now / chart.beatMs * 2f * Math.PI.toFloat()) else 0.55f
            for (side in intArrayOf(-1, 1)) {
                val x0 = cx + side * pw / 2f
                val x1 = cx + side * topW / 2f
                val k = if (surging) 1f else s
                val xe = x0 + (x1 - x0) * k
                val ye = hitY + (horizon - hitY) * k
                drawLine(c.copy(alpha = pulse), Offset(x0, hitY), Offset(xe, ye), strokeWidth = dp(if (surging) 4f else 3f), cap = StrokeCap.Round)
                if (surging) painter.glow((x0 + xe) / 2f, (hitY + ye) / 2f, dp(90f), c.toArgb(), 0.18f)
            }
        }
    }

    private fun drawCover(ds: DrawScope, now: Float) = with(ds) {
        val decay = Pulse.decayFor(chart.beatMs / 1000f)
        val beat = if (now >= 0f) Pulse.at(kickAge, decay) * signal.kickPower else 0f
        val s = coverS * (1f + (if (effects) 0.07f else 0.03f) * beat)
        painter.glow(cx, coverY, s * 1.5f, pal.main, 0.3f + 0.45f * signal.kick)
        for (r in coverRings) {
            if (r >= 1.2f) continue
            val e = s / 2f + r * coverS * 1.1f
            val a = (1f - r / 1.2f) * 0.6f
            drawRoundRect(Color(pal.bright).copy(alpha = a), Offset(cx - e, coverY - e), Size(e * 2f, e * 2f), CornerRadius(dp(14f) + r * dp(30f)), style = Stroke(dp(2f)))
        }
        val rect = Rect(cx - s / 2f, coverY - s / 2f, cx + s / 2f, coverY + s / 2f)
        path.reset()
        path.addRoundRect(RoundRect(rect, CornerRadius(dp(14f))))
        clipPath(path) {
            drawImage(
                look.image, IntOffset.Zero, IntSize(look.image.width, look.image.height),
                IntOffset(rect.left.toInt(), rect.top.toInt()), IntSize(s.toInt(), s.toInt())
            )
        }
        drawRoundRect(Color.White.copy(alpha = 0.16f), rect.topLeft, rect.size, CornerRadius(dp(14f)), style = Stroke(dp(1f)))
    }

    private fun drawReceptors(ds: DrawScope, now: Float) = with(ds) {
        val beats = chart.beatsMs
        val bi = firstAtOrAfter(beats, now + 0.5f) - 1
        val beatPulse = if (bi >= 0 && now >= 0f) Pulse.at((now - beats[bi]) / 1000f, 0.12f) else 0f
        val lw = pw / 4f
        val rh = dp(22f) * (1f + 0.08f * beatPulse)
        for (l in 0 until 4) {
            val x = cx + (l - 1.5f) * lw
            val c = Color(laneArgb(l))
            val f = flash[l]
            if (f > 0f) painter.glow(x, hitY, lw * 0.75f, laneArgb(l), 0.55f * f)
            val tl = Offset(x - lw * 0.42f, hitY - rh / 2f)
            val sz = Size(lw * 0.84f, rh)
            drawRoundRect(c.copy(alpha = 0.08f + 0.3f * f + 0.06f * beatPulse), tl, sz, CornerRadius(rh / 2f))
            drawRoundRect(c.copy(alpha = 0.5f + 0.4f * f + 0.1f * beatPulse), tl, sz, CornerRadius(rh / 2f), style = Stroke(dp(2f)))
        }
    }

    private fun drawNotes(ds: DrawScope, now: Float) {
        val notes = chart.notes
        while (drawFrom < notes.size && max(notes[drawFrom].timeMs, notes[drawFrom].endMs) < now - lookMs * 0.5f) drawFrom++
        var last = drawFrom
        while (last < notes.size && notes[last].timeMs <= now + lookMs + 50f) last++
        for (i in last - 1 downTo drawFrom) {
            val n = notes[i]
            val res = run.results[i]
            val hs = run.holdState[i].toInt()
            if (n.hold) drawHold(ds, n, res, hs, now)
            if (res != null && res != Judgement.MISS) continue
            val u = 1f - (n.timeMs - now) / lookMs
            if (u < 0f || u > 1.35f) continue
            val miss = res == Judgement.MISS
            drawNote(ds, n, u, if (miss) 0.3f else 1f, notes.getOrNull(i + 1)?.takeIf { it.timeMs == n.timeMs && run.results[i + 1] == null })
        }
    }

    private fun drawHold(ds: DrawScope, n: Note, res: Judgement?, hs: Int, now: Float) {
        if (hs == 2) return
        val held = hs == 1
        val headU = if (held) 1f else 1f - (n.timeMs - now) / lookMs
        val tailU = 1f - (n.endMs - now) / lookMs
        if (tailU > 1.35f || headU < 0f) return
        val tu = max(0f, tailU)
        val p0 = proj(tu)
        val yT = p0.y; val wT = p0.w
        val p1 = proj(min(headU, 1.35f))
        val yH = p1.y; val wH = p1.w
        val xT = cx + (n.lane - 1.5f) * wT / 4f
        val xH = cx + (n.lane - 1.5f) * wH / 4f
        val c = noteArgb(n.voice)
        val dim = res == Judgement.MISS || hs == 3
        val a = if (dim) 0.18f else if (held) 0.62f else 0.38f
        val hwT = wT / 4f * 0.26f
        val hwH = wH / 4f * 0.26f
        painter.scope = ds
        painter.quad(xT - hwT, yT, xT + hwT, yT, xH + hwH, yH, xH - hwH, yH, c, a * 0.4f, a)
        if (held) {
            painter.glow(xH, yH, wH / 4f * 0.7f, c, 0.5f)
            ds.drawLine(Color(c).copy(alpha = 0.9f), Offset(xT, yT), Offset(xH, yH), strokeWidth = dp(2f), cap = StrokeCap.Round)
        }
        ds.drawCircle(Color(c).copy(alpha = if (dim) 0.3f else 0.9f), radius = max(dp(3f), hwT * 0.9f), center = Offset(xT, yT))
    }

    private fun drawNote(ds: DrawScope, n: Note, u: Float, alpha: Float, twin: Note?) = with(ds) {
        val p = proj(u)
        val w4 = p.w / 4f
        val x = cx + (n.lane - 1.5f) * w4
        val y = p.y
        val s = 0.3f + 0.7f * min(1f, p.p)
        val a = (u * 6f).coerceIn(0f, 1f) * alpha
        val c = Color(noteArgb(n.voice))
        val isHat = n.voice == Voice.HAT
        val nw = w4 * (if (isHat) 0.55f else 0.8f)
        val nh = max(dp(5f), dp(if (isHat) 9f else 16f) * s)
        if (twin != null) {
            drawLine(Color(pal.bright).copy(alpha = 0.5f * a), Offset(x, y), Offset(cx + (twin.lane - 1.5f) * w4, y), strokeWidth = dp(2f) * s)
        }
        painter.glow(x, y, nw * 0.75f, c.toArgb(), 0.45f * a)
        val tl = Offset(x - nw / 2f, y - nh / 2f)
        if (n.voice == Voice.SNARE) {
            drawRoundRect(lerp(c, Color.Black, 0.55f).copy(alpha = a), tl, Size(nw, nh), CornerRadius(nh / 2f))
            drawRoundRect(c.copy(alpha = a), tl, Size(nw, nh), CornerRadius(nh / 2f), style = Stroke(dp(2.5f) * s + 0.5f))
            drawCircle(Color(pal.bright).copy(alpha = a), radius = nh * 0.2f + 1f, center = Offset(x, y))
        } else {
            drawRoundRect(c.copy(alpha = a), tl, Size(nw, nh), CornerRadius(nh / 2f))
            drawRoundRect(
                Color.White.copy(alpha = 0.5f * a), Offset(x - nw / 2f + nh * 0.45f, y - nh / 2f + dp(1.5f) * s),
                Size(max(dp(2f), nw - nh * 0.9f), max(dp(1.5f), nh * 0.18f)), CornerRadius(dp(1f))
            )
        }
    }

    private fun drawFx(ds: DrawScope) = with(ds) {
        val lw = pw / 4f
        for (i in 0 until rN) {
            val age = rAge[i]
            if (age >= 0.4f) continue
            val p = age / 0.4f
            val x = cx + (rLane[i] - 1.5f) * lw
            val ww = lw * (0.84f + p * 0.5f)
            val hh = dp(22f) + p * dp(36f)
            drawRoundRect(
                Color(rCol[i]).copy(alpha = (1f - p) * 0.9f), Offset(x - ww / 2f, hitY - hh / 2f - p * dp(10f)),
                Size(ww, hh), CornerRadius(dp(14f)), style = Stroke(dp(3f) * (1f - p) + dp(1f))
            )
        }
        for (i in 0 until sN) {
            val age = sAge[i]
            if (age >= 0.55f) continue
            val x = cx + (rLaneOfSpark[i] - 1.5f) * lw + sx[i]
            painter.glow(x, hitY + sy[i], dp(7f), sCol[i], 1f - age / 0.55f)
        }
    }

    private val comboStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp)
    private val smallStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    private val popStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, letterSpacing = 0.5.sp)
    private val bigStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
    private val scoreStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 22.sp)
    private val hudStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)

    /** [align]: -1 from the left at [x], 0 centred, 1 ending at [x]. */
    private fun DrawScope.label(s: String, style: TextStyle, x: Float, y: Float, color: Color, alpha: Float = 1f, align: Int = 0) {
        if (alpha <= 0.01f) return
        val r = measurer.measure(AnnotatedString(s), style)
        val left = when (align) { -1 -> x; 1 -> x - r.size.width; else -> x - r.size.width / 2f }
        drawText(r, color = color, topLeft = Offset(left, y - r.size.height / 2f), alpha = alpha.coerceIn(0f, 1f))
    }

    private fun drawWords(ds: DrawScope, now: Float, surging: Boolean) = with(ds) {
        val mid = horizon + (hitY - horizon) * 0.42f
        if (run.combo >= 4) {
            label(run.combo.toString(), comboStyle, cx, mid, Color.White, 0.14f)
            label("combo", smallStyle, cx, mid + dp(44f), Color.White, 0.3f)
        }
        if (milestoneAge < 1.3f) {
            val a = if (milestoneAge < 0.9f) 1f else 1f - (milestoneAge - 0.9f) / 0.4f
            label("$milestone COMBO", bigStyle, cx, mid - dp(56f) - milestoneAge * dp(10f), Ink.Gold, a)
        }
        if (surging) label("SURGE  ×2", hudStyle, cx, horizon + dp(18f), Ink.Gold, 0.95f)
        val j = pop
        if (j != null && popAge < 0.6f) {
            val a = if (popAge < 0.35f) 1f else 1f - (popAge - 0.35f) / 0.25f
            val y = hitY - dp(62f) - popAge * dp(16f)
            val c = when (j) {
                Judgement.PERFECT -> Ink.Accent
                Judgement.GREAT -> Color(pal.bright)
                Judgement.GOOD -> Ink.Dim
                Judgement.MISS -> Ink.Bad
            }
            label(j.label.uppercase(), popStyle, cx, y, c, a)
            if (popSub.isNotEmpty()) label(popSub, smallStyle, cx, y + dp(22f), Ink.Dim, a)
        }
        if (now < 0f) {
            val a = min(1f, -now / 400f)
            label("Ready", bigStyle, cx, mid, Color.White, a)
            if (showHowTo) {
                label("Tap a lane as its note reaches the line", hudStyle, cx, mid + dp(40f), Ink.Dim, a)
                label("Hold the long ones", hudStyle, cx, mid + dp(62f), Ink.Dim, a)
            }
        }
        if (!failedAt.isNaN()) {
            label("The light went out", bigStyle, cx, mid, Color.White, min(1f, (now - failedAt) / 300f))
        }
    }

    private fun drawHud(ds: DrawScope, now: Float) = with(ds) {
        val y = top + dp(26f)
        label("%,d".format(run.score), scoreStyle, dp(18f), y, Color.White, align = -1)
        val pace = paceDelta(now)
        if (pace != null) {
            val ahead = pace >= 0
            label((if (ahead) "+" else "−") + "%,d".format(abs(pace)) + (if (ahead) " ahead" else " behind"), smallStyle, dp(18f), y + dp(22f), if (ahead) Ink.Good else Ink.Bad, 0.9f, -1)
        }
        val acc = run.accuracy * 100f
        label("%.1f%%".format(acc), hudStyle, w - dp(60f), y, Ink.Dim, align = 1)
        // The light: the run's health, the world's brightness.
        val bw = dp(84f)
        val bh = dp(4f)
        val bx = cx - bw / 2f
        val by = y + dp(20f)
        drawRoundRect(Color.White.copy(alpha = 0.12f), Offset(bx, by), Size(bw, bh), CornerRadius(bh))
        val lc = if (lightShown < 0.25f) Ink.Bad else Color(pal.bright)
        drawRoundRect(lc, Offset(bx, by), Size(bw * lightShown.coerceIn(0f, 1f), bh), CornerRadius(bh))
    }

    private fun paceDelta(now: Float): Long? {
        val b = best ?: return null
        val pace = b.pace ?: return null
        if (now <= 0f || pace.size < 2) return null
        val x = (now / max(1f, chart.lastMs)).coerceIn(0f, 1f) * (pace.size - 1)
        val i = min(pace.size - 2, x.toInt())
        val at = pace[i] + ((pace[i + 1] - pace[i]) * (x - i)).toLong()
        return run.score - at
    }

    private fun firstAtOrAfter(a: FloatArray, v: Float): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) {
            val m = (lo + hi) ushr 1
            if (a[m] < v) lo = m + 1 else hi = m
        }
        return lo
    }

    private fun lerp(a: Color, b: Color, t: Float) = Color(
        a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f
    )
}
