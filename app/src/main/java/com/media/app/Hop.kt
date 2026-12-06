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
//  The orb lands on the beat. HopPath lays a tile on every beat the music
//  can be heard on (the level's Hard chart marks them, on every difficulty),
//  so each kick is a landing and the tiles come on as steadily as the song.
//  Where the music drops away the orb hops every other beat, on the bar's
//  halves; a held sound is a slab the orb rides for whole beats and leaves on
//  a beat. Hard adds the chart's eighth notes: quick double hops. The
//  difficulty's own chart says which way the path turns: Easy drifts one
//  column at a time, Hard swings as far as a thumb can go.
//
//  The player steers the orb across (four columns) to come down on each
//  tile. Two notes at once are two tiles side by side: either one counts. A
//  landing is judged by how near the middle of the tile it is (Run.land);
//  off the tile, the orb dives under the path and comes back up for the next
//  one. Nothing ends a run. HopPath hands Run a chart of its own, one note
//  per tile, so the score, the combo and the stars are the hop's.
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
        /** Without a beat grid: a slab ends this long before the next landing, so the orb can leave it. */
        const val SLAB_LEAVE_MS = 170f
        /** A slab shorter than this is a plain tile. */
        const val MIN_SLAB_MS = 240f
        /** How far off a beat (in beats) a note can be and still be on it. */
        const val ON_BEAT = 0.2f

        /** Columns a thumb can cross per second, by difficulty. */
        fun columnsPerSecond(d: Difficulty): Float = when (d) {
            Difficulty.EASY -> 5f
            Difficulty.NORMAL -> 7f
            Difficulty.HARD -> 9f
        }

        /** The path for [diff] from all of a level's charts: the Hard one says where the beat can be heard. */
        fun of(charts: Map<Difficulty, Chart>, diff: Difficulty): HopPath {
            val chart = charts.getValue(diff)
            return of(chart, diff, charts[Difficulty.HARD] ?: chart)
        }

        /**
         * The path for [chart], played on [diff]: a tile on every beat of
         * [chart]'s grid that [pulse] has a note on (the music can be heard
         * there), from the chart's first note to its last.
         */
        fun of(chart: Chart, diff: Difficulty, pulse: Chart = chart): HopPath {
            val b = chart.beatsMs
            if (b.size < 8 || chart.notes.isEmpty()) return fromNotes(chart, diff)
            val grid = Grid(b)
            val n = b.size

            // The chart's moments, on the grid: on a beat, or between two (an eighth).
            val onBeat = HashMap<Int, List<Note>>()
            class Between(val time: Float, val notes: List<Note>)
            val between = ArrayList<Between>()
            var first = Int.MAX_VALUE
            var last = Int.MIN_VALUE
            for (g in moments(chart.notes)) {
                val x = grid.at(g[0].timeMs)
                val r = Math.round(x)
                if (abs(x - r) < ON_BEAT && r in 0 until n) {
                    if (r !in onBeat) onBeat[r] = g
                    first = min(first, r); last = max(last, r)
                } else {
                    between.add(Between(g[0].timeMs, g))
                    first = min(first, ceilIndex(x)); last = max(last, floor(x).toInt())
                }
            }
            first = first.coerceIn(0, n - 1); last = last.coerceIn(first, n - 1)
            // Where the beat can be heard.
            val heard = HashMap<Int, Note>()
            for (g in moments(pulse.notes)) {
                val x = grid.at(g[0].timeMs)
                val r = Math.round(x)
                if (abs(x - r) < ON_BEAT && r in 0 until n && r !in heard) heard[r] = g[0]
            }

            // A landing on every beat that can be heard; a lone silent beat is kept, so the hops stay steady;
            // a longer silence is hopped every other beat, on the bar's halves.
            val land = BooleanArray(n)
            for (i in first..last) land[i] = i in heard || i in onBeat
            var i = first
            while (i <= last) {
                if (land[i]) { i++; continue }
                var j = i
                while (j <= last && !land[j]) j++
                if (j - i == 1) land[i] = true
                else for (k in i until j) if (Math.floorMod(k - chart.barPhase, 2) == 0) land[k] = true
                i = j
            }

            // A held note that still sounds on the next beat is a slab, ridden to the last beat it
            // sounds on: the orb leaves it on that beat and comes down on the one after.
            val rideTo = IntArray(n) { -1 }
            var busyTo = -1
            for (r in onBeat.keys.sorted()) {
                if (r <= busyTo || r !in first..last) continue
                val hold = onBeat.getValue(r).firstOrNull { it.hold } ?: continue
                val end = min(floor(grid.at(hold.endMs) + 0.1f).toInt(), n - 1)
                if (end < r + 1) continue
                land[r] = true
                for (m in r + 1..end) land[m] = false
                rideTo[r] = end
                if (end + 1 < n) land[end + 1] = true
                last = max(last, min(end + 1, n - 1))
                busyTo = end
            }

            // The landings, in time order: the beats, and on Hard the eighths between them.
            class Draft(val time: Float, val end: Float, val notes: List<Note>?, val beat: Int)
            val drafts = ArrayList<Draft>()
            for (r in first..last) if (land[r]) {
                val g = onBeat[r]
                val t = g?.get(0)?.timeMs ?: b[r]
                drafts.add(Draft(t, if (rideTo[r] >= 0) b[rideTo[r]] else t, g, r))
            }
            if (diff == Difficulty.HARD) {
                for (e in between) {
                    val a = floor(grid.at(e.time)).toInt()
                    // Not while riding a slab (leaving one on its last beat is fine).
                    val ridden = drafts.any { it.end > it.time && e.time > it.time && e.time < it.end }
                    if (!ridden && a >= first && a <= last) drafts.add(Draft(e.time, e.time, e.notes, -1))
                }
            }
            drafts.sortBy { it.time }
            val kept = ArrayList<Draft>()
            for (d in drafts) {
                val prev = kept.lastOrNull()
                if (prev != null && d.time - max(prev.time, prev.end) < MIN_GAP_MS) continue
                kept.add(d)
            }

            // Which way the path turns: towards the lanes of this difficulty's chart, as far as the difficulty lets it.
            val pads = ArrayList<Pad>()
            var column = kept.firstOrNull()?.notes?.let { main(it).lane } ?: 1
            var sinceTurn = 99
            var leftAt = Float.NEGATIVE_INFINITY
            for ((idx, d) in kept.withIndex()) {
                val g = d.notes
                val m = g?.let { main(it) }
                if (idx > 0 && m != null && m.lane != column) {
                    val gap = d.time - leftAt
                    val byTime = floor(columnsPerSecond(diff) * gap / 1000f).toInt().coerceIn(1, 3)
                    val reach = when (diff) {
                        Difficulty.EASY -> if (sinceTurn >= 2) 1 else 0
                        Difficulty.NORMAL -> min(2, byTime)
                        Difficulty.HARD -> byTime
                    }
                    val step = (m.lane - column).coerceIn(-reach, reach)
                    if (step != 0) { column = (column + step).coerceIn(0, 3); sinceTurn = 0 }
                }
                sinceTurn++
                var twin = -1
                if (diff != Difficulty.EASY && g != null && m != null) {
                    val other = g.firstOrNull { it !== m && it.lane != m.lane }
                    if (other != null) {
                        twin = if (other.lane > m.lane) column + 1 else column - 1
                        if (twin !in 0..3) twin = if (column + 1 <= 3) column + 1 else column - 1
                    }
                }
                val sound = m ?: heard[d.beat]
                val power = sound?.power ?: if (d.beat >= 0 && Math.floorMod(d.beat - chart.barPhase, 4) == 0) 0.8f else 0.5f
                var end = d.end
                if (idx == kept.lastIndex && end > chart.durationMs - 200f) end = max(d.time, chart.durationMs - 200f)
                if (end - d.time < MIN_SLAB_MS) end = d.time
                pads.add(Pad(idx, d.time, end, column, twin, sound?.voice ?: Voice.KICK, power))
                leftAt = end
            }
            val notes = pads.map { Note(it.timeMs, it.column, it.voice, it.power, it.endMs) }
            return HopPath(pads, Chart(notes, chart.beatsMs, chart.beatMs, chart.durationMs, chart.barPhase))
        }

        private fun main(g: List<Note>): Note = g.firstOrNull { it.hold } ?: g[0]

        private fun ceilIndex(x: Float): Int = kotlin.math.ceil(x).toInt()

        /** Notes at the same time, together, in time order. */
        private fun moments(notes: List<Note>): List<List<Note>> {
            val groups = ArrayList<MutableList<Note>>()
            for (nt in notes) {
                val g = groups.lastOrNull()
                if (g != null && abs(g[0].timeMs - nt.timeMs) < 1f) g.add(nt) else groups.add(mutableListOf(nt))
            }
            return groups
        }

        /** Without a beat grid: a tile for every moment of the chart. */
        private fun fromNotes(chart: Chart, diff: Difficulty): HopPath {
            class Draft(var time: Float, var end: Float, var column: Int, var twin: Int, val voice: Voice, val power: Float)
            val drafts = ArrayList<Draft>()
            var column = 1
            var leftAt = Float.NEGATIVE_INFINITY
            for (g in moments(chart.notes)) {
                val t = g[0].timeMs
                val prev = drafts.lastOrNull()
                if (prev != null) {
                    if (t - prev.time < MIN_GAP_MS) continue
                    if (prev.end > t - SLAB_LEAVE_MS) {
                        prev.end = t - SLAB_LEAVE_MS
                        if (prev.end - prev.time < MIN_SLAB_MS) prev.end = prev.time
                    }
                    leftAt = prev.end
                }
                val m = main(g)
                val gap = if (prev == null) 1000f else t - leftAt
                val reach = floor(columnsPerSecond(diff) * gap / 1000f).toInt().coerceIn(1, 3)
                column = if (prev == null) m.lane else (column + (m.lane - column).coerceIn(-reach, reach)).coerceIn(0, 3)
                var twin = -1
                val other = g.firstOrNull { it !== m && it.lane != m.lane }
                if (other != null) {
                    twin = if (other.lane > m.lane) column + 1 else column - 1
                    if (twin !in 0..3) twin = if (column + 1 <= 3) column + 1 else column - 1
                }
                drafts.add(Draft(t, if (m.hold) m.endMs else t, column, twin, m.voice, m.power))
            }
            drafts.lastOrNull()?.let { if (it.end > chart.durationMs - 200f) it.end = max(it.time, chart.durationMs - 200f) }
            val pads = drafts.mapIndexed { i, d -> Pad(i, d.time, d.end, d.column, d.twin, d.voice, d.power) }
            val notes = pads.map { Note(it.timeMs, it.column, it.voice, it.power, it.endMs) }
            return HopPath(pads, Chart(notes, chart.beatsMs, chart.beatMs, chart.durationMs, chart.barPhase))
        }
    }
}

/** A song's beats, to say where a time falls among them. */
class Grid(private val b: FloatArray) {
    /** [t] in beats: 3.5 is halfway from the fourth beat to the fifth; before the first and after the last, at the nearest beat's pace. */
    fun at(t: Float): Float {
        val n = b.size
        if (n < 2) return 0f
        if (t <= b[0]) return (t - b[0]) / (b[1] - b[0])
        if (t >= b[n - 1]) return (n - 1) + (t - b[n - 1]) / (b[n - 1] - b[n - 2])
        var lo = 0
        var hi = n - 1
        while (hi - lo > 1) { val m = (lo + hi) ushr 1; if (b[m] <= t) lo = m else hi = m }
        return lo + (t - b[lo]) / (b[lo + 1] - b[lo])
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

    /** The song time the orb fell for good (the run was lost); NaN if it has not. */
    var fellAt = Float.NaN
        private set
    /** After a lost run is taken up again: until this song time the orb is carried along the tiles, the player's finger ignored. */
    var carryUntil = Float.NaN
        private set

    fun steer(dx: Float) {
        if (!carryUntil.isNaN()) return
        x = (x + dx).coerceIn(-LIMIT, LIMIT)
    }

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

    /** The run is lost at [atMs]: the orb drops through the path and keeps falling. */
    fun fall(atMs: Float) {
        if (fellAt.isNaN()) fellAt = atMs
        riding = -1
    }

    /**
     * Takes the run up again at tile [r] (at least 1): the tiles before it
     * are behind, the orb is carried along them dead centre until it comes
     * down on tile r - 1, then the finger has it again.
     */
    fun resumeAt(r: Int) {
        val k = r.coerceIn(1, pads.size)
        next = k
        riding = -1
        fellAt = Float.NaN
        for (i in max(0, k - 16) until pads.size) diveAt[i] = Float.NaN
        for (i in k until pads.size) onTwin[i] = false
        carryUntil = pads[k - 1].timeMs
        x = pads[k - 1].x
    }

    /** The tiles a lost run can be taken up again at: every one but the first that does not follow a slab. */
    fun resumable(r: Int): Boolean = r in 1 until pads.size && !pads[r - 1].slab

    /** Where a run lost at [lostAtMs] can be taken up again: the resumable tiles it had reached, in order. */
    fun takeUpPoints(lostAtMs: Float): IntArray {
        val out = ArrayList<Int>()
        for (r in 1 until pads.size) {
            if (pads[r].timeMs > lostAtMs) break
            if (resumable(r)) out.add(r)
        }
        return out.toIntArray()
    }

    /** The point offered first: some seconds before the fall, so there is a run-up to it. */
    fun takeUpDefault(points: IntArray, lostAtMs: Float): Int =
        points.lastOrNull { pads[it].timeMs <= lostAtMs - TAKE_UP_BACK_MS } ?: points.firstOrNull() ?: -1

    /** Every frame, before Run.update: the landings that are due, the slab under the orb. */
    fun step(now: Float) {
        // Fallen: nothing more lands until the run is taken up again.
        if (!fellAt.isNaN()) return
        val carry = carryUntil
        if (!carry.isNaN()) {
            if (now < carry) x = ideal(now).coerceIn(-LIMIT, LIMIT)
            else { x = pads[next - 1].x; carryUntil = Float.NaN }
        }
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
        val fell = fellAt
        if (!fell.isNaN() && now >= fell) {
            // Down through the path and on into the dark, faster and faster.
            val s = (now - fell) / 1000f
            return -(DIVE * 0.6f * s / 0.25f).coerceAtMost(DIVE * 0.6f) - 9f * s * s
        }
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
        /** How far before the fall a lost run is offered back first, ms. */
        const val TAKE_UP_BACK_MS = 5000f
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
