package com.media.app

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// ============================================================================
//  THE BOARD - four lanes running out of the arena's stage to the line
//
//  The lanes converge on the stage at the horizon. Each has its colour for
//  good (1 electric blue, 2 violet, 3 amber, 4 cyan), and so do its notes
//  and its target on the line. Notes are the brightest things on screen;
//  the arena behind stays below them.
//
//  The level opens almost dark: the lanes light one by one, the count-in
//  runs on the song's own beat, then the music. Every judgement is seen at
//  the lane that made it. Combo milestones answer at 10 (a burst at the
//  targets), 25 (the line pulses), 50 and 100 (the arena, Arena.kt), 200 (a
//  milestone), 500 (a rare streak), 1,000 (legendary). After the last note,
//  one impact, and the results.
//
//  Plain state and drawing: PlayScreen.kt runs it, the HUD is Compose.
// ============================================================================

/** How much sooner a count-in sound starts than its beat: a sound reaches the ear late. */
private const val COUNT_SOUND_LEAD_MS = 40f

class Board(
    val level: LevelManifest,
    val chart: Chart,
    val run: Run,
    private val bands: Bands,
    val settings: GameSettings,
    diff: Difficulty,
    private val density: Float,
    private val measurer: TextMeasurer,
    val showHowTo: Boolean
) {
    val lookMs = settings.lookMs(diff)
    private val rich = settings.effects

    /** The level's own world: Deep Impact's arena for Level 01, Void's for Level 02. */
    val arena = Arena(World.of(level.worldId), density, rich = rich)
    val signal = ArenaSignal()
    private val glows = Glows()
    private val path = Path()

    // ---- geometry, px ----
    var w = 1f; private set
    var h = 1f; private set
    var vx = 0f; private set
    var vy = 0f; private set
    private var top = 0f
    private var bottomInset = 0f
    private var pw = 1f
    private var topW = 1f
    var hitY = 0f; private set

    private fun dp(v: Float) = v * density

    fun laidOut(width: Float, height: Float, insetTop: Float, insetBottom: Float): Boolean =
        w == width && h == height && top == insetTop && bottomInset == insetBottom

    fun layout(width: Float, height: Float, insetTop: Float, insetBottom: Float) {
        w = width; h = height; top = insetTop; bottomInset = insetBottom
        vx = w / 2f
        vy = insetTop + max(dp(232f), (h - insetTop) * 0.33f)
        pw = min(w - dp(16f), dp(500f))
        topW = pw * 0.17f
        hitY = h - insetBottom - (h * 0.12f).coerceIn(dp(76f), dp(118f))
    }

    /** Which lane a finger at [x] plays: four equal columns under the line, the edges to the outer lanes. */
    fun laneAt(x: Float): Int = ((x - (vx - pw / 2f)) / (pw / 4f)).toInt().coerceIn(0, 3)

    // Perspective: u is 0 at the horizon, 1 on the line, past 1 below it.
    private var py = 0f
    private var pwid = 0f
    private var pp = 0f
    private fun proj(u: Float) {
        val p = if (u <= 1f) max(0f, u).pow(1.75f) else 1f + (u - 1f) * 1.75f
        pp = p
        py = vy + (hitY - vy) * p
        pwid = topW + (pw - topW) * p
    }

    private fun laneX(l: Int, width: Float) = vx + (l - 1.5f) * width / 4f

    // ---- the run's moments ----
    val down = BooleanArray(4)
    private val flash = FloatArray(4)
    private val missFx = FloatArray(4)
    private val sparkN = 120
    private val sx = FloatArray(sparkN); private val sy = FloatArray(sparkN)
    private val svx = FloatArray(sparkN); private val svy = FloatArray(sparkN)
    private val sAge = FloatArray(sparkN) { 9f }; private val sLane = IntArray(sparkN)
    private val sGold = BooleanArray(sparkN)
    private var sNext = 0
    private val ringN = 12
    private val ringLane = IntArray(ringN); private val ringAge = FloatArray(ringN) { 9f }
    private val ringGold = BooleanArray(ringN)
    private var ringNext = 0
    private var pop: Judgement? = null
    private var popAge = 9f
    private var popLate = 0
    private var milestone = -1
    private var milestoneAge = 9f
    private var linePulse = 9f
    private var lastBeatIdx = -1
    private var drawFrom = 0
    private val rnd = java.util.Random(7)
    /** Song time the last note was judged and the impact went off; NaN until then. */
    var impactAt = Float.NaN; private set

    /** The moments that have a sound: the count-in, milestones, the finale. */
    enum class Cue { COUNT, GO, MILESTONE, MILESTONE_BIG, FINALE, FULL_COMBO }
    var onCue: ((Cue) -> Unit)? = null
    private var lastCount = 0
    private var fullComboCued = false
    private val lastNoteMs = chart.notes.lastOrNull()?.timeMs ?: 0f

    /** When each lane lights, ms of song time: one by one, before the count. */
    private val firstBeat = level.beatsMs.firstOrNull() ?: 0f
    private val beat = level.beatMs
    val countStartMs = firstBeat - 4 * beat
    private val revealMs = FloatArray(4) { countStartMs - (4 - it) * 0.5f * beat - beat }

    fun press(lane: Int) {
        down[lane] = true
        flash[lane] = max(flash[lane], 0.55f)
    }

    fun release(lane: Int) { down[lane] = false }

    fun onEvent(e: HitEvent) {
        val l = e.lane
        if (e.judgement == Judgement.MISS) {
            missFx[l] = 1f
            pop = Judgement.MISS; popAge = 0f; popLate = 0
            return
        }
        flash[l] = 1f
        signal.hit = 1f
        val perfect = e.judgement == Judgement.PERFECT
        ringLane[ringNext] = l; ringAge[ringNext] = 0f; ringGold[ringNext] = perfect
        ringNext = (ringNext + 1) % ringN
        sparks(l, if (perfect) 12 else 7, perfect)
        if (e.hold) return
        pop = e.judgement; popAge = 0f
        popLate = if (perfect) 0 else if (e.offsetMs < 0f) -1 else 1
        val m = Milestones.reached(run.combo)
        if (m >= 0) {
            onCue?.invoke(if (Milestones.combos[m] >= 100) Cue.MILESTONE_BIG else Cue.MILESTONE)
            milestone = m; milestoneAge = 0f
            signal.burstAge = 0f; signal.burstTier = m + 1
            when (m) {
                0 -> for (k in 0 until 4) { sparks(k, 8, true); ringLane[ringNext] = k; ringAge[ringNext] = 0f; ringGold[ringNext] = true; ringNext = (ringNext + 1) % ringN }
                1 -> linePulse = 0f
                else -> linePulse = 0f
            }
        }
    }

    private fun sparks(l: Int, n: Int, gold: Boolean) {
        if (!rich && n > 4) return sparks(l, 4, gold)
        for (k in 0 until n) {
            sx[sNext] = (rnd.nextFloat() - 0.5f) * dp(20f); sy[sNext] = 0f
            svx[sNext] = (rnd.nextFloat() - 0.5f) * dp(240f)
            svy[sNext] = -dp(140f) - rnd.nextFloat() * dp(320f)
            sAge[sNext] = 0f; sLane[sNext] = l; sGold[sNext] = gold
            sNext = (sNext + 1) % sparkN
        }
    }

    /** Once a frame, before drawing: [now] is the song time this frame shows. */
    fun step(dt: Float, now: Float, playing: Boolean) {
        for (l in 0 until 4) {
            flash[l] = if (down[l]) max(flash[l] - dt * 2f, 0.45f) else max(0f, flash[l] - dt * 4f)
            missFx[l] = max(0f, missFx[l] - dt * 3f)
        }
        for (i in 0 until sparkN) if (sAge[i] < 1f) {
            sAge[i] += dt
            sx[i] += svx[i] * dt; sy[i] += svy[i] * dt; svy[i] += dp(760f) * dt
        }
        for (i in 0 until ringN) if (ringAge[i] < 1f) ringAge[i] += dt
        popAge += dt; milestoneAge += dt; linePulse += dt
        signal.burstAge += dt
        signal.hit = max(0f, signal.hit - dt * 3f)
        if (signal.impactAge >= 0f) signal.impactAge += dt

        // The song, as the arena hears it.
        val music = playing && now >= 0f
        val k = if (music) 1f else 0f
        signal.low = bands.low(now + 20f) * k
        signal.mid = bands.mid(now + 20f) * k
        signal.high = bands.high(now + 20f) * k
        val beats = level.beatsMs
        val bi = beatIndexAt(now)
        val since = if (bi >= 0) now - beats[bi] else now - (firstBeat + floor((now - firstBeat) / beat) * beat)
        val idx = if (bi >= 0) bi else floor((now - firstBeat) / beat).toInt()
        signal.beat = if (now >= countStartMs) exp(-max(0f, since) / 150f) else 0f
        signal.bar = if (Math.floorMod(idx - level.downbeatIndex, 4) == 0) signal.beat else 0f
        signal.beatPos = (now - firstBeat) / beat
        if (idx != lastBeatIdx) lastBeatIdx = idx
        signal.light = run.light
        signal.tier = run.combo.let { c -> var t = 0; for (m in Milestones.combos) if (c >= m) t++; t }
        // The opening: almost dark, the stage revealed by the end of the opening section.
        val openEnd = level.sections.firstOrNull { it.role == "opening" }?.endMs ?: 15000f
        signal.reveal = when {
            now < countStartMs -> 0.10f + 0.20f * ((now - revealMs[0] + beat) / (countStartMs - revealMs[0] + beat)).coerceIn(0f, 1f)
            now < 0f -> 0.30f + 0.15f * ((now - countStartMs) / -countStartMs).coerceIn(0f, 1f)
            else -> 0.45f + 0.55f * smooth((now / openEnd).coerceIn(0f, 1f))
        }
        // The count-in's sounds, on the beat: 3, 2, 1, GO. A little early,
        // for the time a sound takes to come out of the speaker.
        if (now > countStartMs - beat && now < firstBeat + beat) {
            val k = floor((now + COUNT_SOUND_LEAD_MS - countStartMs) / beat).toInt()
            if (k != lastCount && k in 1..4) onCue?.invoke(if (k == 4) Cue.GO else Cue.COUNT)
            lastCount = k
        }
        // The last note's impact.
        if (impactAt.isNaN() && now >= lastNoteMs && run.judged == run.total) {
            impactAt = now
            signal.impactAge = 0f
            for (l in 0 until 4) { flash[l] = 1f; sparks(l, 14, true) }
            linePulse = 0f
            onCue?.invoke(Cue.FINALE)
        }
        if (!impactAt.isNaN() && !fullComboCued && run.miss == 0 && now - impactAt > 450f) {
            fullComboCued = true
            onCue?.invoke(Cue.FULL_COMBO)
        }
        arena.step(dt, signal)
    }

    private fun smooth(x: Float) = x * x * (3f - 2f * x)

    private fun beatIndexAt(now: Float): Int {
        val a = level.beatsMs
        var lo = 0; var hi = a.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (a[m] <= now) lo = m + 1 else hi = m }
        return lo - 1
    }

    // ------------------------------------------------------------ draw --

    fun draw(ds: DrawScope, now: Float) {
        arena.draw(ds, w, h, vx, vy, signal)
        drawBed(ds, now)
        drawLine(ds, now)
        drawNotes(ds, now)
        drawFx(ds)
        drawWords(ds, now)
    }

    /** 0..1: how lit lane [l] is, by the reveal. */
    private fun lit(l: Int, now: Float): Float = ((now - revealMs[l]) / 260f).coerceIn(0f, 1f)

    private fun drawBed(ds: DrawScope, now: Float) = with(ds) {
        val pB = (h - vy) / (hitY - vy)
        val wB = topW + (pw - topW) * pB
        // The highway: darker than the arena, so notes read.
        path.reset()
        path.moveTo(vx - topW / 2f, vy); path.lineTo(vx + topW / 2f, vy)
        path.lineTo(vx + wB / 2f, h); path.lineTo(vx - wB / 2f, h); path.close()
        drawPath(path, Brush.verticalGradient(0f to Color(0x6602050F), 0.5f to Color(0xC402050F), 1f to Color(0xF002040C), startY = vy, endY = h))
        for (l in 0 until 4) {
            val on = lit(l, now)
            if (on <= 0f) continue
            val a = l / 4f - 0.5f
            val b = (l + 1) / 4f - 0.5f
            val c = Ink.Lanes[l]
            // Each lane's own colour, faint, all the way; brighter when pressed, red on a miss.
            val f = max(flash[l], missFx[l])
            val col = if (missFx[l] > flash[l]) Ink.Bad else c
            path.reset()
            path.moveTo(vx + a * topW, vy); path.lineTo(vx + b * topW, vy)
            path.lineTo(vx + b * pw, hitY); path.lineTo(vx + a * pw, hitY); path.close()
            val base = 0.05f * on
            drawPath(path, Brush.verticalGradient(listOf(col.copy(alpha = base * 0.3f), col.copy(alpha = base + 0.26f * f)), startY = vy, endY = hitY))
            // The reveal: a sweep of light up the lane as it comes on.
            val sweepAge = (now - revealMs[l]) / 500f
            if (sweepAge in 0f..1f) {
                val yy = hitY - (hitY - vy) * sweepAge
                glows.draw(this, vx + (a + b) / 2f * (topW + (pw - topW) * ((yy - vy) / (hitY - vy))), yy, dp(40f), dp(60f), c.toArgbInt(), 0.8f * (1f - sweepAge))
            }
        }
        // Lane edges: thin, cool lines.
        for (i in 0..4) {
            val f = i / 4f - 0.5f
            val edge = i == 0 || i == 4
            val on = if (i == 4) lit(3, now) else lit(i, now)
            drawLine(
                (if (edge) Ink.ElectricBright else Color(0xFF7C9BFF)).copy(alpha = (if (edge) 0.45f else 0.16f) * max(on, 0.15f)),
                Offset(vx + f * topW, vy), Offset(vx + f * wB, h), strokeWidth = dp(if (edge) 1.6f else 1f)
            )
        }
        // Gold edges for a 500 streak and up.
        if (signal.tier >= 6) {
            val c = if (signal.tier >= 7) Ink.Violet else Ink.Gold
            for (side in intArrayOf(-1, 1)) {
                drawLine(c.copy(alpha = 0.5f + 0.3f * signal.beat), Offset(vx + side * topW / 2f, vy), Offset(vx + side * pw / 2f, hitY), strokeWidth = dp(3f), cap = StrokeCap.Round)
            }
        }
        // Beat lines across, brighter on the bar.
        val beats = level.beatsMs
        var i = max(0, beatIndexAt(now - 80f))
        while (i < beats.size) {
            val u = 1f - (beats[i] - now) / lookMs
            if (u < 0f) break
            if (u <= 1f) {
                proj(u)
                val bar = Math.floorMod(i - level.downbeatIndex, 4) == 0
                val a = (if (bar) 0.16f else 0.06f) * min(1f, u * 3f)
                drawLine(Color(0xFFBFD3FF).copy(alpha = a), Offset(vx - pwid / 2f, py), Offset(vx + pwid / 2f, py), strokeWidth = dp(if (bar) 1.6f else 1f))
            }
            i++
        }
    }

    private fun drawLine(ds: DrawScope, now: Float) = with(ds) {
        val lw = pw / 4f
        val pulse = if (linePulse < 0.6f) 1f - linePulse / 0.6f else 0f
        val anyLit = lit(0, now)
        // The judgement line.
        glows.draw(this, vx, hitY, pw * 0.62f, dp(18f) + dp(26f) * pulse, Ink.Electric.toArgbInt(), (0.30f + 0.5f * pulse + 0.15f * signal.beat) * anyLit)
        drawLine(Color.White.copy(alpha = (0.55f + 0.4f * pulse) * anyLit), Offset(vx - pw / 2f, hitY), Offset(vx + pw / 2f, hitY), strokeWidth = dp(2f) + dp(2f) * pulse)
        // The targets.
        val rh = dp(26f) * (1f + 0.06f * signal.beat)
        for (l in 0 until 4) {
            val on = lit(l, now)
            if (on <= 0f) continue
            val x = laneX(l, pw)
            val c = Ink.Lanes[l]
            val f = flash[l]
            if (f > 0f) glows.draw(this, x, hitY, lw * 0.8f, lw * 0.55f, c.toArgbInt(), 0.7f * f)
            val tl = Offset(x - lw * 0.40f, hitY - rh / 2f)
            val sz = Size(lw * 0.80f, rh)
            drawRoundRect(c.copy(alpha = (0.10f + 0.35f * f) * on), tl, sz, CornerRadius(rh / 2f))
            drawRoundRect(c.copy(alpha = (0.75f + 0.25f * f) * on), tl, sz, CornerRadius(rh / 2f), style = Stroke(dp(2.5f)))
            drawRoundRect(Color.White.copy(alpha = (0.18f + 0.5f * f) * on), Offset(tl.x + rh * 0.4f, hitY - dp(1f)), Size(sz.width - rh * 0.8f, dp(2f)), CornerRadius(dp(1f)))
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
            if (n.hold) drawHold(ds, n, res, run.holdState[i].toInt(), now)
            if (res != null && res != Judgement.MISS) continue
            val u = 1f - (n.timeMs - now) / lookMs
            if (u < 0f || u > 1.3f) continue
            val twin = notes.getOrNull(i + 1)?.takeIf { it.timeMs == n.timeMs && run.results[i + 1] == null }
            drawNote(ds, n, u, if (res == Judgement.MISS) 0.25f else 1f, twin)
        }
    }

    private fun drawHold(ds: DrawScope, n: Note, res: Judgement?, hs: Int, now: Float) = with(ds) {
        if (hs == 2) return
        val held = hs == 1
        val headU = if (held) 1f else 1f - (n.timeMs - now) / lookMs
        val tailU = 1f - (n.endMs - now) / lookMs
        if (tailU > 1.3f || headU < 0f) return
        proj(max(0f, tailU)); val yT = py; val wT = pwid
        proj(min(headU, 1.3f)); val yH = py; val wH = pwid
        val xT = laneX(n.lane, wT); val xH = laneX(n.lane, wH)
        val c = Ink.Lanes[n.lane]
        val dim = res == Judgement.MISS || hs == 3
        val hwT = wT / 4f * 0.30f; val hwH = wH / 4f * 0.30f
        path.reset()
        path.moveTo(xT - hwT, yT); path.lineTo(xT + hwT, yT); path.lineTo(xH + hwH, yH); path.lineTo(xH - hwH, yH); path.close()
        val a = if (dim) 0.16f else if (held) 0.75f else 0.48f
        drawPath(path, Brush.verticalGradient(listOf(c.copy(alpha = a * 0.35f), c.copy(alpha = a)), startY = yT, endY = yH))
        // Energy flowing down the hold, faster while held.
        if (!dim && rich) {
            val speed = if (held) 2.6f else 1.2f
            val ph = (now / 1000f * speed) % 1f
            for (k in 0 until 4) {
                val q = ((k + ph) / 4f)
                val yy = yT + (yH - yT) * q
                val ww = hwT + (hwH - hwT) * q
                drawLine(Ink.LanesBright[n.lane].copy(alpha = 0.55f * a), Offset(laneX(n.lane, wT + (wH - wT) * q) - ww * 0.6f, yy), Offset(laneX(n.lane, wT + (wH - wT) * q) + ww * 0.6f, yy), strokeWidth = dp(2f))
            }
        }
        drawLine(Ink.LanesBright[n.lane].copy(alpha = if (dim) 0.2f else if (held) 0.95f else 0.6f), Offset(xT, yT), Offset(xH, yH), strokeWidth = dp(2.2f), cap = StrokeCap.Round)
        if (held) glows.draw(this, xH, yH, wH / 4f * 0.75f, c.toArgbInt(), 0.75f)
        drawRoundRect(c.copy(alpha = if (dim) 0.3f else 0.95f), Offset(xT - hwT, yT - dp(3f)), Size(hwT * 2f, dp(6f)), CornerRadius(dp(3f)))
    }

    private fun drawNote(ds: DrawScope, n: Note, u: Float, alpha: Float, twin: Note?) = with(ds) {
        proj(u)
        val w4 = pwid / 4f
        val x = laneX(n.lane, pwid)
        val y = py
        val s = 0.28f + 0.72f * min(1f, pp)
        val a = (u * 7f).coerceIn(0f, 1f) * alpha
        val c = Ink.Lanes[n.lane]
        val core = Ink.LanesBright[n.lane]
        val nw = w4 * 0.80f
        val nh = max(dp(6f), dp(20f) * s)
        if (twin != null) {
            drawLine(Color.White.copy(alpha = 0.55f * a), Offset(x, y), Offset(laneX(twin.lane, pwid), y), strokeWidth = dp(3f) * s, cap = StrokeCap.Round)
        }
        glows.draw(this, x, y, nw * 0.85f, nh * 1.8f, c.toArgbInt(), 0.55f * a)
        val tl = Offset(x - nw / 2f, y - nh / 2f)
        drawRoundRect(Brush.verticalGradient(listOf(core.copy(alpha = a), c.copy(alpha = a), lerp(c, Color.Black, 0.35f).copy(alpha = a)), startY = tl.y, endY = tl.y + nh), tl, Size(nw, nh), CornerRadius(nh / 2f))
        drawRoundRect(Color.White.copy(alpha = 0.8f * a), tl, Size(nw, nh), CornerRadius(nh / 2f), style = Stroke(dp(1.4f) * s + 0.4f))
        drawRoundRect(Color.White.copy(alpha = 0.85f * a), Offset(x - nw * 0.28f, y - nh * 0.22f), Size(nw * 0.56f, max(dp(1.5f), nh * 0.16f)), CornerRadius(dp(2f)))
    }

    private fun drawFx(ds: DrawScope) = with(ds) {
        val lw = pw / 4f
        for (i in 0 until ringN) {
            val age = ringAge[i]
            if (age >= 0.42f) continue
            val p = age / 0.42f
            val x = laneX(ringLane[i], pw)
            val ww = lw * (0.8f + p * 0.55f)
            val hh = dp(26f) + p * dp(40f)
            val c = if (ringGold[i]) Ink.Gold else Ink.Lanes[ringLane[i]]
            drawRoundRect(c.copy(alpha = (1f - p) * 0.9f), Offset(x - ww / 2f, hitY - hh / 2f - p * dp(8f)), Size(ww, hh), CornerRadius(hh / 2f), style = Stroke(dp(3f) * (1f - p) + dp(1f)))
        }
        for (i in 0 until sparkN) {
            val age = sAge[i]
            if (age >= 0.55f) continue
            val x = laneX(sLane[i], pw) + sx[i]
            val c = if (sGold[i]) Ink.Gold else Ink.LanesBright[sLane[i]]
            glows.draw(this, x, hitY + sy[i], dp(6f), c.toArgbInt(), 1f - age / 0.55f)
        }
    }

    // ------------------------------------------------------------ words --

    private val comboStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(900), fontSize = 58.sp, letterSpacing = (-0.02).em)
    private val labelStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(800), fontSize = 11.sp, letterSpacing = 0.25.em)
    private val popStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(900), fontSize = 26.sp, letterSpacing = 0.08.em)
    private val bigStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(900), fontSize = 34.sp, letterSpacing = 0.06.em)
    private val countStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(900), fontSize = 96.sp)
    private val howStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(600), fontSize = 14.sp)

    private fun DrawScope.label(s: String, style: TextStyle, x: Float, y: Float, color: Color, alpha: Float = 1f) {
        if (alpha <= 0.01f) return
        val r = measurer.measure(AnnotatedString(s), style)
        drawText(r, color = color, topLeft = Offset(x - r.size.width / 2f, y - r.size.height / 2f), alpha = alpha.coerceIn(0f, 1f))
    }

    private fun drawWords(ds: DrawScope, now: Float) = with(ds) {
        val mid = vy + (hitY - vy) * 0.40f
        // The combo, in the middle of the lanes, behind the notes' brightness.
        if (run.combo >= 5 && impactAt.isNaN()) {
            val m = run.multiplier
            label(run.combo.toString(), comboStyle, vx, mid, Color(0xFFC4D6FF), 0.34f)
            label(if (m > 1f) "COMBO  ×%.2f".format(m).replace(".00", "").trimEnd('0') else "COMBO", labelStyle, vx, mid + dp(40f), Ink.ElectricBright, 0.55f)
        }
        // A milestone.
        if (milestone >= 0 && milestoneAge < 1.4f) {
            val a = if (milestoneAge < 1f) min(1f, milestoneAge * 8f) else 1f - (milestoneAge - 1f) / 0.4f
            val n = Milestones.combos[milestone]
            val (text, col) = when {
                n >= 1000 -> "LEGENDARY  $n" to Ink.Gold
                n >= 500 -> "$n STREAK" to Ink.Gold
                n >= 200 -> "$n COMBO" to Ink.Gold
                n >= 100 -> "$n COMBO" to Ink.ElectricBright
                else -> "$n" to Ink.ElectricBright
            }
            if (n >= 50) label(text, bigStyle, vx, mid - dp(64f) - milestoneAge * dp(8f), col, a)
            if (n >= 200 && milestoneAge < 0.8f) {
                val p = milestoneAge / 0.8f
                drawCircle(col.copy(alpha = 0.6f * (1f - p)), dp(60f) + p * pw * 0.5f, Offset(vx, mid - dp(64f)), style = Stroke(dp(3f) * (1f - p) + dp(1f)))
            }
        }
        // The judgement.
        val j = pop
        if (j != null && popAge < 0.55f) {
            val a = if (popAge < 0.32f) 1f else 1f - (popAge - 0.32f) / 0.23f
            val scale = if (popAge < 0.08f) 1.12f - popAge else 1f
            val y = hitY - dp(70f) - popAge * dp(14f)
            label(j.label.uppercase(), popStyle.copy(fontSize = (26f * scale).sp), vx, y, Ink.judgement(j), a)
            if (popLate != 0) label(if (popLate < 0) "EARLY" else "LATE", labelStyle, vx, y + dp(22f), Ink.Dim, a)
        }
        // The count-in, on the song's beat.
        if (now < firstBeat + beat * 0.8f && now > countStartMs - beat) {
            val k = floor((now - countStartMs) / beat).toInt() // 0..3 = 3,2,1,GO? (4 beats before the first)
            val inBeat = ((now - countStartMs) / beat) - floor((now - countStartMs) / beat)
            val text = when (k) { 0 -> ""; 1 -> "3"; 2 -> "2"; 3 -> "1"; 4 -> "GO"; else -> "" }
            if (text.isNotEmpty()) {
                val a = (1f - inBeat).coerceIn(0f, 1f)
                label(text, countStyle.copy(fontSize = ((if (text == "GO") 80f else 96f) * (1.15f - 0.15f * inBeat)).sp), vx, mid, if (text == "GO") Ink.Gold else Color.White, a)
            }
        }
        if (now < countStartMs + beat) {
            val a = ((now - revealMs[0]) / 400f).coerceIn(0f, 1f) * (1f - ((now - countStartMs) / beat).coerceIn(0f, 1f))
            label("LEVEL %02d".format(level.number), labelStyle, vx, mid - dp(30f), Ink.ElectricBright, a)
            label(level.title.uppercase(), bigStyle, vx, mid, Color.White, a)
            if (showHowTo) {
                label("Tap a lane as its note crosses the line", howStyle, vx, mid + dp(40f), Ink.Dim, a)
                label("Hold the long ones to the end", howStyle, vx, mid + dp(62f), Ink.Dim, a)
            }
        }
        // The impact.
        if (!impactAt.isNaN()) {
            val age = (now - impactAt) / 1000f
            val a = (age * 4f).coerceIn(0f, 1f) * (1f - ((age - 1.3f) / 0.4f).coerceIn(0f, 1f))
            label("TRACK COMPLETE", bigStyle, vx, mid, Color.White, a)
            if (run.miss == 0) label("FULL COMBO", labelStyle.copy(fontSize = 14.sp), vx, mid + dp(34f), Ink.Gold, a)
        }
    }
}
