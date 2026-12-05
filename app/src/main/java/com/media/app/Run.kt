package com.media.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ============================================================================
//  RUN - one play of one chart: judging, combo, Surge, the world's light
//
//  Times are song milliseconds, already corrected for the player's own
//  timing offset. A tap that finds no note costs nothing: only a note that
//  passes unplayed is a miss.
//
//  LIGHT is the run's health and the world's brightness at once: playing
//  well brings the song's world to life, misses dim it. On Hard an empty
//  light ends the run; on Easy and Normal the world only dims.
//
//  SURGE fills with Perfects and Greats. Full, it fires for eight beats:
//  double points, the world at full light.
//
//  Pure Kotlin, no Android.
// ============================================================================

enum class Judgement(val label: String, val value: Float, val points: Int) {
    PERFECT("Perfect", 1f, 300),
    GREAT("Great", 0.7f, 200),
    GOOD("Good", 0.4f, 100),
    MISS("Miss", 0f, 0)
}

/** How far from a note a press still counts, in ms either side. Touch screens get a little more than keys. */
class Windows(val perfect: Float, val great: Float, val good: Float) {
    companion object {
        fun forDifficulty(d: Difficulty): Windows {
            val k = if (d == Difficulty.EASY) 1.15f else 1f
            return Windows(50f * k, 100f * k, 150f * k)
        }
    }
}

enum class Grade(val label: String, val min: Float) {
    SS("SS", 0.98f), S("S", 0.95f), A("A", 0.90f), B("B", 0.80f), C("C", 0.70f), D("D", 0f);

    companion object {
        fun of(accuracy: Float): Grade = entries.first { accuracy >= it.min }
    }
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
    var surge = 0f
        private set
    var surgeUntilMs = -1f
        private set
    var surges = 0
        private set
    var failed = false
        private set
    var lastJudgedMs = 0f
        private set

    /** The score at every 5% of the chart, for the next run's pace. */
    val pace = LongArray(PACE_POINTS)
    private var paceNext = 0

    var onEvent: ((HitEvent) -> Unit)? = null

    val judged: Int get() = counts.sum()
    val total: Int get() = notes.size

    fun surgeOn(nowMs: Float): Boolean = surgeUntilMs > 0f && nowMs < surgeUntilMs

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
        if (failed) return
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
        holding[lane] = -1
        val n = notes[idx]
        if (atMs >= n.endMs - HOLD_GRACE_MS) completeHold(lane, idx) else holdState[idx] = 3
    }

    /** Every frame: notes passed unplayed are misses; held notes earn their points. */
    fun update(nowMs: Float) {
        if (surgeUntilMs > 0f && nowMs >= surgeUntilMs) { surge = 0f; surgeUntilMs = -1f }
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

    /** Is lane [lane] holding a note right now? */
    fun holdingNote(lane: Int): Int = holding[lane]

    private fun completeHold(lane: Int, idx: Int) {
        if (holdState[idx] == 2.toByte()) return
        holdState[idx] = 2
        addPoints(HOLD_DONE_POINTS, notes[idx].endMs)
        light = min(1f, light + 0.02f)
        onEvent?.invoke(HitEvent(lane, Judgement.PERFECT, 0f, notes[idx].voice, true))
    }

    private fun judge(idx: Int, j: Judgement, offset: Float, nowMs: Float) {
        results[idx] = j
        counts[j.ordinal]++
        valueSum += j.value
        lastJudgedMs = nowMs
        val n = notes[idx]
        if (j == Judgement.MISS) {
            combo = 0
            surge = max(0f, surge - 0.25f)
            light -= when (diff) { Difficulty.EASY -> 0.04f; Difficulty.NORMAL -> 0.06f; Difficulty.HARD -> 0.085f }
            if (light <= 0f) {
                light = 0f
                if (diff == Difficulty.HARD) failed = true
            }
        } else {
            combo++
            if (combo > maxCombo) maxCombo = combo
            offsets[offsetCount++] = offset
            if (j != Judgement.PERFECT) { if (offset < 0f) early++ else late++ }
            light = min(1f, light + when (j) { Judgement.PERFECT -> 0.025f; Judgement.GREAT -> 0.018f; else -> 0.008f })
            if (!surgeOn(nowMs)) {
                surge += when (j) { Judgement.PERFECT -> 0.05f; Judgement.GREAT -> 0.03f; else -> 0f }
                if (surge >= 1f) {
                    surge = 1f
                    surgeUntilMs = nowMs + SURGE_BEATS * chart.beatMs
                    surges++
                }
            }
            addPoints(j.points, nowMs)
        }
        if (surgeUntilMs > 0f && nowMs >= surgeUntilMs) { surge = 0f; surgeUntilMs = -1f }
        onEvent?.invoke(HitEvent(n.lane, j, offset, n.voice, false))
    }

    /** The surge meter as shown: draining while it runs. */
    fun surgeShown(nowMs: Float): Float {
        if (!surgeOn(nowMs)) return surge
        val len = SURGE_BEATS * chart.beatMs
        return ((surgeUntilMs - nowMs) / len).coerceIn(0f, 1f)
    }

    /** Combo multiplier: x1 up to x2 at a 50 combo. */
    fun multiplier(nowMs: Float): Float = (1f + min(combo, 50) / 50f) * if (surgeOn(nowMs)) 2f else 1f

    private fun addPoints(p: Int, nowMs: Float) {
        score += (p * multiplier(nowMs)).toLong()
    }

    companion object {
        const val PACE_POINTS = 21
        const val SURGE_BEATS = 8
        const val HOLD_GRACE_MS = 160f
        const val HOLD_TICK_MS = 100f
        const val HOLD_TICK_POINTS = 10
        const val HOLD_DONE_POINTS = 100
    }
}
