package com.media.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ============================================================================
//  RUN - one play of one chart: judging, score, combo, the arena's light
//
//  Times are song milliseconds, already corrected for the player's own
//  timing offset. A tap that finds no note costs nothing: only a note that
//  passes unplayed is a miss.
//
//  The blueprint's windows and points: Perfect within 40 ms (1,000),
//  Great 80 (700), Good 120 (400); Easy gives a quarter more room. The
//  combo multiplies the points, a step at each milestone (10, 25, 50,
//  100, 200, 500), up to x2.
//
//  LIGHT is how alive the arena is: playing well lights it, misses dim it.
//
//  LIFE ends a run: a missed tile takes a step of it (an eighth on Easy, a
//  sixth on Normal, a fifth on Hard), every landing gives some back. Empty,
//  the orb falls and the run is lost: lostAtMs. Lost runs can be taken up
//  again (rewind): back to just before a chosen moment, the tiles from there
//  unplayed again, the score and the rest as they stood then, life full.
//
//  In the hop (Hop.kt) the orb comes down on the beat by itself: a note is
//  judged by where it lands (land), not when, so a hop run keeps no timing.
//
//  Pure Kotlin, no Android.
// ============================================================================

enum class Judgement(val label: String, val value: Float, val points: Int) {
    PERFECT("Perfect", 1f, 1000),
    GREAT("Great", 0.7f, 700),
    GOOD("Good", 0.4f, 400),
    MISS("Miss", 0f, 0)
}

/** How far from a note a press still counts, in ms either side. */
class Windows(val perfect: Float, val great: Float, val good: Float) {
    companion object {
        fun forDifficulty(d: Difficulty): Windows {
            val k = if (d == Difficulty.EASY) 1.25f else 1f
            return Windows(40f * k, 80f * k, 120f * k)
        }
    }
}

/** The combo milestones, and the multiplier each one reaches. */
object Milestones {
    val combos = intArrayOf(10, 25, 50, 100, 200, 500, 1000)
    private val mult = floatArrayOf(1.1f, 1.2f, 1.35f, 1.5f, 1.75f, 2f, 2f)

    fun multiplier(combo: Int): Float {
        var m = 1f
        for (i in combos.indices) if (combo >= combos[i]) m = mult[i]
        return m
    }

    /** The milestone index [combo] lands exactly on, or -1. */
    fun reached(combo: Int): Int = combos.indexOf(combo)
}

/** What the screen shows for a judgement: drawn, felt, then forgotten. */
class HitEvent(val lane: Int, val judgement: Judgement, val offsetMs: Float, val voice: Voice, val hold: Boolean)

class Run(val chart: Chart, val diff: Difficulty) {
    val notes: List<Note> = chart.notes
    val windows = Windows.forDifficulty(diff)

    /** Per note: null until judged. */
    val results = arrayOfNulls<Judgement>(notes.size)
    /** Per note: 0 not a hold or not started, 1 held now, 2 completed, 3 let go. */
    val holdState = ByteArray(notes.size)
    private val lanes: Array<IntArray> = Array(4) { l -> notes.indices.filter { notes[it].lane == l }.toIntArray() }
    private val ptr = IntArray(4)
    private val holding = IntArray(4) { -1 }
    private val holdTickMs = FloatArray(4)

    var score = 0L
        private set
    var combo = 0
        private set
    var maxCombo = 0
        private set
    val counts = IntArray(4)
    var early = 0
        private set
    var late = 0
        private set
    private val offsets = FloatArray(notes.size)
    private var offsetCount = 0
    private var valueSum = 0f

    var light = 0.6f
        private set
    var lastJudgedMs = 0f
        private set

    /** 1 full, 0 gone: misses drain it, landings fill it back. */
    var life = 1f
        private set
    /** The song time the run was lost (life ran out); NaN while it goes on. */
    var lostAtMs = Float.NaN
        private set
    val lost: Boolean get() = !lostAtMs.isNaN()
    /** How many times a lost run was taken up again. */
    var continues = 0
        private set

    /** The run as it stood before the first note at each note time: where a lost run can be taken up again. */
    private class Mark(
        val atMs: Float, val score: Long, val combo: Int, val maxCombo: Int, val counts: IntArray,
        val early: Int, val late: Int, val offsetCount: Int, val valueSum: Float, val light: Float, val paceNext: Int
    )
    private val marks = ArrayList<Mark>()

    /** The score at every 5% of the chart, for the next run's pace. */
    val pace = LongArray(PACE_POINTS)
    private var paceNext = 0

    var onEvent: ((HitEvent) -> Unit)? = null

    val judged: Int get() = counts.sum()
    val total: Int get() = notes.size

    /** 0..1 of every note judged so far, Perfect = 1. */
    val accuracy: Float get() = if (judged == 0) 1f else valueSum / judged

    /** At the end: the whole chart, unplayed notes counting as misses. */
    val finalAccuracy: Float get() = if (total == 0) 0f else valueSum / total

    val fullCombo: Boolean get() = counts[3] == 0 && judged == total && total > 0
    val allPerfect: Boolean get() = fullCombo && counts[0] == total

    /** Mean of the hits' offsets, ms: positive is late. */
    val meanOffsetMs: Float get() = if (offsetCount == 0) 0f else offsets.take(offsetCount).average().toFloat()

    /** The middle hit offset, outliers ignored: what timing adjustment would fix. */
    fun medianOffsetMs(): Float {
        if (offsetCount == 0) return 0f
        val s = offsets.copyOf(offsetCount).also { it.sort() }
        return s[offsetCount / 2]
    }
    val hitCount: Int get() = offsetCount

    /** A finger comes down on [lane] at [atMs]. */
    fun press(lane: Int, atMs: Float) {
        val list = lanes[lane]
        var i = ptr[lane]
        while (i < list.size && results[list[i]] != null) i++
        ptr[lane] = i
        if (i >= list.size) return
        val idx = list[i]
        val n = notes[idx]
        val d = atMs - n.timeMs
        if (abs(d) > windows.good) return
        val j = when {
            abs(d) <= windows.perfect -> Judgement.PERFECT
            abs(d) <= windows.great -> Judgement.GREAT
            else -> Judgement.GOOD
        }
        judge(idx, j, d, atMs)
        if (n.hold) {
            holdState[idx] = 1
            holding[lane] = idx
            holdTickMs[lane] = n.timeMs
        }
    }

    /** The finger on [lane] lifts. A hold let go near its end counts as complete. */
    fun release(lane: Int, atMs: Float) {
        val idx = holding[lane]
        if (idx < 0) return
        val n = notes[idx]
        // The ticks held since the last frame, up to the moment it was let go: whatever the frame rate.
        val until = min(atMs, n.endMs)
        while (holdTickMs[lane] + HOLD_TICK_MS <= until) {
            holdTickMs[lane] += HOLD_TICK_MS
            addPoints(HOLD_TICK_POINTS, until)
        }
        holding[lane] = -1
        if (atMs >= n.endMs - HOLD_GRACE_MS) completeHold(lane, idx) else holdState[idx] = 3
    }

    /** Every frame: notes passed unplayed are misses; held notes earn their points. */
    fun update(nowMs: Float) {
        for (l in 0 until 4) {
            val list = lanes[l]
            var i = ptr[l]
            while (i < list.size) {
                val idx = list[i]
                if (results[idx] != null) { i++; continue }
                if (nowMs - notes[idx].timeMs > windows.good) { judge(idx, Judgement.MISS, 0f, nowMs); i++ } else break
            }
            ptr[l] = i
            val h = holding[l]
            if (h >= 0) {
                val n = notes[h]
                val until = min(nowMs, n.endMs)
                while (holdTickMs[l] + HOLD_TICK_MS <= until) {
                    holdTickMs[l] += HOLD_TICK_MS
                    addPoints(HOLD_TICK_POINTS, nowMs)
                }
                if (nowMs >= n.endMs) { holding[l] = -1; completeHold(l, h) }
            }
        }
        val lastMs = max(1f, chart.lastMs)
        while (paceNext < PACE_POINTS && nowMs >= lastMs * paceNext / (PACE_POINTS - 1)) pace[paceNext++] = score
    }

    /** Fill the rest of the pace at the end, so a finished run has all of it. */
    fun finish() {
        while (paceNext < PACE_POINTS) pace[paceNext++] = score
    }

    /**
     * Hop: the orb comes down on note [idx] at [atMs], judged [j] by how near
     * the middle of its tile it landed. A slab (a hold) is ridden from here.
     */
    fun land(idx: Int, j: Judgement, atMs: Float) {
        if (results[idx] != null) return
        judge(idx, j, 0f, atMs, timed = false)
        val n = notes[idx]
        if (j != Judgement.MISS && n.hold) {
            holdState[idx] = 1
            holding[n.lane] = idx
            holdTickMs[n.lane] = n.timeMs
        }
    }

    /** Hop: the orb leaves the slab of note [idx] at [atMs]: complete if near its end. */
    fun leave(idx: Int, atMs: Float) {
        val lane = notes[idx].lane
        if (holding[lane] != idx) return
        release(lane, atMs)
    }

    /** 0..1: the judged notes' worth over the whole chart. It ends as [finalAccuracy]: the stars fill along it. */
    val earned: Float get() = if (total == 0) 0f else valueSum / total

    /** Is lane [lane] holding a note right now? */
    fun holdingNote(lane: Int): Int = holding[lane]

    private fun completeHold(lane: Int, idx: Int) {
        if (holdState[idx] == 2.toByte()) return
        holdState[idx] = 2
        addPoints(HOLD_DONE_POINTS, notes[idx].endMs)
        light = min(1f, light + 0.02f)
        life = min(1f, life + 0.02f)
        onEvent?.invoke(HitEvent(lane, Judgement.PERFECT, 0f, notes[idx].voice, true))
    }

    private fun judge(idx: Int, j: Judgement, offset: Float, nowMs: Float, timed: Boolean = true) {
        val at = notes[idx].timeMs
        if (marks.isEmpty() || marks.last().atMs < at) {
            marks.add(Mark(at, score, combo, maxCombo, counts.copyOf(), early, late, offsetCount, valueSum, light, paceNext))
        }
        results[idx] = j
        counts[j.ordinal]++
        valueSum += j.value
        lastJudgedMs = nowMs
        val n = notes[idx]
        if (j == Judgement.MISS) {
            combo = 0
            light = max(0f, light - when (diff) { Difficulty.EASY -> 0.04f; Difficulty.NORMAL -> 0.06f; Difficulty.HARD -> 0.085f })
            life = max(0f, life - drain(diff))
            if (life <= 0.0001f && !lost) { life = 0f; lostAtMs = at }
        } else {
            life = min(1f, life + when (j) { Judgement.PERFECT -> 0.05f; Judgement.GREAT -> 0.04f; else -> 0.02f })
            combo++
            if (combo > maxCombo) maxCombo = combo
            if (timed) {
                offsets[offsetCount++] = offset
                if (j != Judgement.PERFECT) { if (offset < 0f) early++ else late++ }
            }
            light = min(1f, light + when (j) { Judgement.PERFECT -> 0.025f; Judgement.GREAT -> 0.018f; else -> 0.008f })
            addPoints(j.points, nowMs)
        }
        onEvent?.invoke(HitEvent(n.lane, j, offset, n.voice, false))
    }

    /**
     * Takes a lost run up again from [atMs]: every note from the first at or
     * after it is unplayed again; the score, combo, counts and light are as
     * they stood just before it; life is full.
     */
    fun rewind(atMs: Float) {
        val k = marks.indexOfFirst { it.atMs >= atMs }
        if (k >= 0) {
            val m = marks[k]
            score = m.score; combo = m.combo; maxCombo = m.maxCombo
            m.counts.copyInto(counts)
            early = m.early; late = m.late; offsetCount = m.offsetCount; valueSum = m.valueSum
            light = m.light; paceNext = m.paceNext
            while (marks.size > k) marks.removeAt(marks.size - 1)
            for (i in notes.indices) if (notes[i].timeMs >= m.atMs) { results[i] = null; holdState[i] = 0 }
        }
        for (l in 0 until 4) {
            holding[l] = -1
            val list = lanes[l]
            var i = 0
            while (i < list.size && results[list[i]] != null) i++
            ptr[l] = i
        }
        lastJudgedMs = min(lastJudgedMs, atMs)
        life = 1f
        lostAtMs = Float.NaN
        continues++
    }

    /** The combo's multiplier now. */
    val multiplier: Float get() = Milestones.multiplier(combo)

    @Suppress("UNUSED_PARAMETER")
    private fun addPoints(p: Int, nowMs: Float) {
        score += (p * multiplier).toLong()
    }

    /** The judgement counts in the blueprint's order: Perfect, Great, Good, Miss. */
    val perfect: Int get() = counts[0]
    val great: Int get() = counts[1]
    val good: Int get() = counts[2]
    val miss: Int get() = counts[3]

    companion object {
        /** A miss's cost in life, from full: Easy survives eight tiles missed running, Normal six, Hard four. */
        fun drain(d: Difficulty): Float = when (d) { Difficulty.EASY -> 0.12f; Difficulty.NORMAL -> 0.16f; Difficulty.HARD -> 0.2f }

        const val PACE_POINTS = 21
        const val HOLD_GRACE_MS = 160f
        const val HOLD_TICK_MS = 100f
        const val HOLD_TICK_POINTS = 25
        const val HOLD_DONE_POINTS = 300
    }
}
