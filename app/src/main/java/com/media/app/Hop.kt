package com.media.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ============================================================================
//  HOP - the orb, and the tiles it comes down on
//
//  A level's chart, played as a path: every note is a tile the orb lands on
//  at the note's own time, so every landing is on the music by itself; the
//  player steers the orb across (four columns) to come down on it. A hold is
//  a slab the orb rides to its end. Two notes at once are two tiles side by
//  side: either one counts. A landing is judged by how near the middle of the
//  tile it is (Run.land); off the tile, the orb dives under the path and
//  comes back up for the next one. Nothing ends a run.
//
//  HopPath turns the authored chart into the path: tiles no closer than
//  MIN_GAP_MS, a slab ending in time to leave it for the next tile, and no
//  jump across more columns than a thumb can make in the time it has. It
//  hands Run a chart of its own, one note per tile, so the score, the combo
//  and the stars are the hop's.
//
//  Pure Kotlin, no Android: the JVM tests play it too.
// ============================================================================

/** One place the orb comes down: a tile, or a slab it rides to [endMs]. */
class Pad(
    /** Its note in the path's own chart, and in Run. */
    val index: Int,
    val timeMs: Float,
    val endMs: Float,
    /** Its column, 0..3, and where that is: -1.5..1.5 tile widths. */
    val column: Int,
    /** A second tile at the same time, -1 if none: landing on either counts. */
    val twin: Int,
    val voice: Voice,
    val power: Float
) {
    val slab: Boolean get() = endMs > timeMs
    val x: Float get() = columnX(column)
    val twinX: Float get() = if (twin >= 0) columnX(twin) else Float.NaN

    companion object {
        fun columnX(c: Int): Float = c - 1.5f
    }
}

class HopPath(val pads: List<Pad>, val chart: Chart) {

    /** How high the orb goes on a hop of [gapMs], in tile widths. */
    fun arcHeight(gapMs: Float): Float = (0.22f + gapMs / 1000f * 1.5f).coerceIn(0.32f, 1.5f)

    companion object {
        /** Tiles closer than this become one. */
        const val MIN_GAP_MS = 110f
        /** A slab ends this long before the next landing, so the orb can leave it. */
        const val SLAB_LEAVE_MS = 170f
        /** A slab shorter than this is a plain tile. */
        const val MIN_SLAB_MS = 240f

        /** Columns a thumb can cross per second, by difficulty. */
        fun columnsPerSecond(d: Difficulty): Float = when (d) {
            Difficulty.EASY -> 5f
            Difficulty.NORMAL -> 7f
            Difficulty.HARD -> 9f
        }

        fun of(chart: Chart, diff: Difficulty): HopPath {
            // The authored notes, as moments: those at the same time together.
            val groups = ArrayList<MutableList<Note>>()
            for (n in chart.notes) {
                val g = groups.lastOrNull()
                if (g != null && abs(g[0].timeMs - n.timeMs) < 1f) g.add(n) else groups.add(mutableListOf(n))
            }
            class Draft(var time: Float, var end: Float, var column: Int, var twin: Int, val voice: Voice, val power: Float)
            val drafts = ArrayList<Draft>()
            var column = 1
            var leftAt = Float.NEGATIVE_INFINITY
            for (g in groups) {
                val t = g[0].timeMs
                val prev = drafts.lastOrNull()
                if (prev != null) {
                    if (t - prev.time < MIN_GAP_MS) continue
                    // A slab still going ends in time to leave it for this tile; too short, it is a tile.
                    if (prev.end > t - SLAB_LEAVE_MS) {
                        prev.end = t - SLAB_LEAVE_MS
                        if (prev.end - prev.time < MIN_SLAB_MS) prev.end = prev.time
                    }
                    leftAt = prev.end
                }
                val main = g.firstOrNull { it.hold } ?: g[0]
                val gap = if (prev == null) 1000f else t - leftAt
                // No further across than a thumb can go in the time there is.
                val reach = floor(columnsPerSecond(diff) * gap / 1000f).toInt().coerceIn(1, 3)
                val want = main.lane
                column = if (prev == null) want else (column + (want - column).coerceIn(-reach, reach)).coerceIn(0, 3)
                var twin = -1
                val other = g.firstOrNull { it !== main && it.lane != main.lane }
                if (other != null) {
                    twin = if (other.lane > main.lane) column + 1 else column - 1
                    if (twin !in 0..3) twin = if (column + 1 <= 3) column + 1 else column - 1
                }
                val end = if (main.hold) main.endMs else t
                drafts.add(Draft(t, end, column, twin, main.voice, main.power))
            }
            // A last slab cannot run past the song.
            drafts.lastOrNull()?.let { if (it.end > chart.durationMs - 200f) it.end = max(it.time, chart.durationMs - 200f) }
            val pads = drafts.mapIndexed { i, d -> Pad(i, d.time, d.end, d.column, d.twin, d.voice, d.power) }
            val notes = pads.map { Note(it.timeMs, it.column, it.voice, it.power, it.endMs) }
            return HopPath(pads, Chart(notes, chart.beatsMs, chart.beatMs, chart.durationMs, chart.barPhase))
        }
    }
}

/** How far from a tile's middle a landing still counts, in tile widths. */
class Reach(val perfect: Float, val great: Float, val good: Float) {
    fun judge(d: Float): Judgement = when {
        d <= perfect -> Judgement.PERFECT
        d <= great -> Judgement.GREAT
        d <= good -> Judgement.GOOD
        else -> Judgement.MISS
    }

    companion object {
        fun forDifficulty(d: Difficulty): Reach {
            val k = if (d == Difficulty.EASY) 1.2f else 1f
            return Reach(0.17f * k, 0.30f * k, 0.50f * k)
        }
    }
}

/**
 * One run of the hop: the orb's place across the path, and its landings,
 * judged through [run] (which must be made from [path].chart).
 */
class Hopper(val path: HopPath, val run: Run, diff: Difficulty) {
    val pads = path.pads
    val reach = Reach.forDifficulty(diff)

    /** The orb across the path, tile widths: -1.5 is the left column's middle. */
    var x = 0f
        private set
    /** The next tile to land on. */
    var next = 0
        private set
    /** The slab being ridden, -1 if none. */
    var riding = -1
        private set
    /** Per tile: the song time the orb went under the path after it (a miss, or slipping off its slab); NaN if it did not. */
    private val diveAt = FloatArray(pads.size) { Float.NaN }
    /** Per tile: which of its two it came down on: 0 the tile, 1 its twin. */
    val onTwin = BooleanArray(pads.size)

    /** A landing, for the screen: the tile and how it went. */
    var onLand: ((Pad, Judgement) -> Unit)? = null

    fun steer(dx: Float) { x = (x + dx).coerceIn(-LIMIT, LIMIT) }

    /**
     * A move of the finger made at song time [atMs]: the tiles due before
     * it land first, where the orb was, so a landing never counts a move
     * made after it (the frames between can be long on a slow phone).
     */
    fun steer(dx: Float, atMs: Float) {
        step(atMs)
        steer(dx)
    }

    fun place(x: Float) { this.x = x.coerceIn(-LIMIT, LIMIT) }

    /** Every frame, before Run.update: the landings that are due, the slab under the orb. */
    fun step(now: Float) {
        while (next < pads.size && pads[next].timeMs <= now) {
            val p = pads[next]
            if (riding >= 0) leaveSlab(riding, p.timeMs)
            val d0 = abs(x - p.x)
            val d1 = if (p.twin >= 0) abs(x - p.twinX) else Float.MAX_VALUE
            onTwin[p.index] = d1 < d0
            val j = reach.judge(min(d0, d1))
            run.land(p.index, j, p.timeMs)
            if (j == Judgement.MISS) diveAt[p.index] = p.timeMs
            else if (p.slab) riding = p.index
            onLand?.invoke(p, j)
            next++
        }
        val r = riding
        if (r >= 0) {
            val p = pads[r]
            val at = if (onTwin[r]) p.twinX else p.x
            if (now >= p.endMs) leaveSlab(r, p.endMs)
            else if (abs(x - at) > SLIP) {
                // Steered off the slab: under it goes.
                diveAt[r] = now
                leaveSlab(r, now)
            }
        }
    }

    private fun leaveSlab(i: Int, at: Float) {
        run.leave(i, at)
        riding = -1
    }

    /**
     * The orb's height over the path at [now], in tile widths: the hops between
     * tiles, 0 on a tile or a slab, below 0 diving under the path after a miss.
     * Before the first tile it bounces on the beat on the start platform.
     */
    fun height(now: Float, beats: FloatArray): Float {
        val i = lastAt(now)
        if (i < 0) {
            val first = pads.firstOrNull() ?: return 0f
            val take = takeoff(beats)
            if (now >= take) return hop(now, take, first.timeMs, 0f)
            return bounce(now, beats)
        }
        val p = pads[i]
        val dive = diveAt[i]
        val nextT = pads.getOrNull(i + 1)?.timeMs ?: return if (!dive.isNaN()) -DIVE * sin(min(1f, (now - dive) / 600f) * PI.toFloat() / 2f) else 0f
        if (!dive.isNaN() && now >= dive) {
            val q = ((now - dive) / max(1f, nextT - dive)).coerceIn(0f, 1f)
            return -DIVE * sin(q * PI.toFloat())
        }
        if (now < p.endMs) return 0f
        return hop(now, p.endMs, nextT, 0f)
    }

    /** Where the orb would be across at [now] coming down perfectly: for autoplay. */
    fun ideal(now: Float): Float {
        val i = lastAt(now)
        val nxt = pads.getOrNull(i + 1) ?: return pads.getOrNull(i)?.x ?: 0f
        if (i < 0) return nxt.x
        val p = pads[i]
        val from = p.endMs
        if (now <= from) return p.x
        val q = ((now - from) / max(1f, nxt.timeMs - from)).coerceIn(0f, 1f)
        val s = q * q * (3f - 2f * q)
        return p.x + (nxt.x - p.x) * s
    }

    /** The orb leaves the start platform for the first tile at this time. */
    fun takeoff(beats: FloatArray): Float {
        val first = pads.firstOrNull()?.timeMs ?: return 0f
        var t = first - 520f
        for (b in beats) if (b <= first - 300f) t = b else break
        return max(t, first - 900f)
    }

    /** The last tile landed on at [now], -1 before the first. */
    fun lastAt(now: Float): Int {
        var lo = 0; var hi = pads.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (pads[m].timeMs <= now) lo = m + 1 else hi = m }
        return lo - 1
    }

    private fun hop(now: Float, from: Float, to: Float, base: Float): Float {
        val q = ((now - from) / max(1f, to - from)).coerceIn(0f, 1f)
        return base + 4f * path.arcHeight(to - from) * q * (1f - q)
    }

    private fun bounce(now: Float, beats: FloatArray): Float {
        var prev = Float.NaN; var nxt = Float.NaN
        for (b in beats) { if (b <= now) prev = b else { nxt = b; break } }
        if (prev.isNaN() || nxt.isNaN()) return 0f
        val q = ((now - prev) / (nxt - prev)).coerceIn(0f, 1f)
        return 0.28f * 4f * q * (1f - q)
    }

    companion object {
        /** How far across the orb can go: half a tile past the outer columns. */
        const val LIMIT = 2.1f
        /** Off a slab's middle by more than this, the orb slips off. */
        const val SLIP = 0.58f
        /** How deep the orb dives under the path after a miss, tile widths. */
        const val DIVE = 1.6f
    }
}

/**
 * Steers like a player who always comes down dead centre: debug autoplay,
 * and the tests. Each tile due by [now] lands at its own time, on its
 * middle, however long the frame was.
 */
class AutoSteer(private val hopper: Hopper) {
    fun play(now: Float) {
        while (hopper.next < hopper.pads.size && hopper.pads[hopper.next].timeMs <= now) {
            val t = hopper.pads[hopper.next].timeMs
            hopper.place(hopper.ideal(t))
            hopper.step(t)
        }
        hopper.place(hopper.ideal(now))
    }
}
