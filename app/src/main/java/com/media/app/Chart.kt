package com.media.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ============================================================================
//  CHART - the notes a song is played with
//
//  Made from the same analysis the cover moves to (SoundShape.kt and
//  BeatGrid.kt): every note is something you can hear. Kicks come down the
//  middle lanes, snares down the outside, hi-hats (Hard) wherever they fall.
//  Lanes follow the beat's place in the bar, so a groove that repeats in the
//  music repeats under your fingers: learn four beats and you can play the
//  chorus.
//
//  A sound that rings on after its hit, with room before the next note,
//  becomes a hold. Holds are judged on the press only; letting go early just
//  stops the hold's points, so a hold never punishes timing twice.
//
//  Pure Kotlin, no Android: the JVM previews compile it too.
// ============================================================================

enum class Difficulty(val label: String, val lookMs: Float, val maxPerSecond: Float, val xp: Float) {
    EASY("Easy", 1900f, 2.4f, 1.0f),
    NORMAL("Normal", 1550f, 4.2f, 1.3f),
    HARD("Hard", 1250f, 6.5f, 1.7f)
}

enum class Voice { KICK, SNARE, HAT }

/** One note. [endMs] > [timeMs] for a hold. */
class Note(
    val timeMs: Float,
    val lane: Int,
    val voice: Voice,
    val power: Float,
    val endMs: Float = timeMs
) {
    val hold: Boolean get() = endMs > timeMs
}

class Chart(
    /** In time order; notes at the same time are ordered by lane. */
    val notes: List<Note>,
    /** The tracked beats, in ms. Empty for a song with no steady beat. */
    val beatsMs: FloatArray,
    /** The beat, in ms; 500 when the song has none. */
    val beatMs: Float,
    val durationMs: Float,
    /** Which of [beatsMs] starts a bar: index % 4 == barPhase. */
    val barPhase: Int = 0
) {
    val lastMs: Float get() = notes.lastOrNull()?.let { max(it.timeMs, it.endMs) } ?: 0f
    val bpm: Int get() = if (beatsMs.size >= 8) (60000f / beatMs).roundToInt() else 0

    /** How busy it is, 1..10: notes per second, holds counted half again. */
    val level: Int get() {
        if (notes.isEmpty()) return 1
        val span = max(10f, (lastMs - notes.first().timeMs) / 1000f)
        val weight = notes.sumOf { if (it.hold) 1.5 else 1.0 }.toFloat()
        return (weight / span * 1.6f + 0.5f).roundToInt().coerceIn(1, 10)
    }
}

object ChartMaker {

    private class Cand(val f: Int, val p: Float, val voice: Voice) {
        var lane = 0
        var endF = -1
    }

    fun make(shape: SoundShape, durationMs: Float, diff: Difficulty): Chart {
        val hz = SoundShape.HZ.toFloat()
        val onset = BeatGrid.onsetStrength(shape.low, shape.mid, shape.high)
        val periodGuess = if (shape.low.size >= SoundShape.HZ * 4) BeatGrid.tempo(onset) else 0f
        val beats = if (periodGuess > 0f) BeatGrid.track(onset, periodGuess) else IntArray(0)
        val m = shape.moments
        val period = when {
            m.periodFrames > 0f -> m.periodFrames
            periodGuess > 0f -> periodGuess
            else -> 25f
        }
        var notes = ArrayList<Cand>(m.size)
        for (i in 0 until m.size) notes.add(Cand(m.frames[i], m.power[i], if (m.kick[i]) Voice.KICK else Voice.SNARE))

        when (diff) {
            Difficulty.EASY -> notes = thin(notes, 0.95f * period)
            Difficulty.NORMAL -> {}
            Difficulty.HARD -> if (beats.size > 8) addDetail(notes, shape, beats, period, durationMs)
        }
        notes = cap(notes, diff.maxPerSecond, durationMs)
        notes = ArrayList(backbeats(notes, shape))
        val phase = downbeatPhase(beats, shape)
        assignLanes(notes, beats, period, phase)
        makeHolds(notes, shape, period, diff)

        val out = ArrayList<Note>(notes.size + 16)
        for (c in notes) {
            val t = (c.f + 0.5f) * 1000f / hz
            val end = if (c.endF > c.f) (c.endF + 0.5f) * 1000f / hz else t
            out.add(Note(t, c.lane, c.voice, c.p, end))
        }
        if (diff == Difficulty.HARD) addChords(out, beats, period)
        out.sortWith(compareBy<Note>({ it.timeMs }, { it.lane }))
        val beatsMs = FloatArray(beats.size) { (beats[it] + 0.5f) * 1000f / hz }
        return Chart(out, beatsMs, period * 1000f / hz, durationMs, phase)
    }

    /** The strongest notes, never two within [gap] frames: kicks are worth more. */
    private fun thin(list: List<Cand>, gap: Float): ArrayList<Cand> {
        val order = list.sortedByDescending { it.p * if (it.voice == Voice.KICK) 1f else 0.7f }
        val kept = ArrayList<Cand>()
        val taken = java.util.TreeSet<Int>()
        for (n in order) {
            val below = taken.floor(n.f)
            if (below != null && n.f - below < gap) continue
            val above = taken.ceiling(n.f)
            if (above != null && above - n.f < gap) continue
            taken.add(n.f); kept.add(n)
        }
        kept.sortBy { it.f }
        return kept
    }

    /** Hard: the other kicks and snares, and the hi-hats, that land on a sixteenth. */
    private fun addDetail(notes: ArrayList<Cand>, shape: SoundShape, beats: IntArray, period: Float, durationMs: Float) {
        val nf = shape.low.size
        val g = max(3, kotlin.math.ceil(0.23f * period).toInt())
        val busy = BooleanArray(nf + 1)
        fun block(f: Int) { for (k in max(0, f - g)..min(nf, f + g)) busy[k] = true }
        for (n in notes) block(n.f)
        val extra = ArrayList<Cand>()
        val hats = Onsets.detect(shape.high, minGapFrames = 4)
        for (i in 0 until hats.size) if (hats.power[i] >= 0.5f) extra.add(Cand(hats.frames[i], hats.power[i] * 0.9f, Voice.HAT))
        for (i in 0 until shape.lowHits.size) if (shape.lowHits.power[i] >= 0.45f) extra.add(Cand(shape.lowHits.frames[i], shape.lowHits.power[i], Voice.KICK))
        for (i in 0 until shape.midHits.size) if (shape.midHits.power[i] >= 0.45f) extra.add(Cand(shape.midHits.frames[i], shape.midHits.power[i] * 0.95f, Voice.SNARE))
        extra.sortByDescending { it.p }
        var room = (durationMs / 1000f * Difficulty.HARD.maxPerSecond).toInt() - notes.size
        for (n in extra) {
            if (room <= 0) break
            if (n.f !in 0..nf || busy[n.f] || !nearGrid(beats, n.f)) continue
            notes.add(n); block(n.f); room--
        }
        notes.sortBy { it.f }
    }

    /** No more than [perSecond] notes in any two seconds: the weakest go first. */
    private fun cap(notes: ArrayList<Cand>, perSecond: Float, durationMs: Float): ArrayList<Cand> {
        if (notes.isEmpty()) return notes
        val win = 2 * SoundShape.HZ
        val limit = max(2, (perSecond * 2f).roundToInt())
        val keep = BooleanArray(notes.size) { true }
        var lo = 0
        for (hi in notes.indices) {
            while (notes[hi].f - notes[lo].f >= win) lo++
            var count = 0
            for (k in lo..hi) if (keep[k]) count++
            while (count > limit) {
                var weakest = -1
                for (k in lo..hi) if (keep[k] && (weakest < 0 || notes[k].p < notes[weakest].p)) weakest = k
                keep[weakest] = false
                count--
            }
        }
        return ArrayList(notes.filterIndexed { i, _ -> keep[i] })
    }

    /**
     * Which tracked beat starts a bar. Kicks fall on the bar's first and
     * third beats and snares on its second and fourth in most music, so the
     * pair of beats with the most bass over snare is the kicks' pair, and of
     * those two the one with more bass is the downbeat. A guess, but the
     * same guess all through a song, so its patterns still repeat.
     */
    private fun downbeatPhase(beats: IntArray, shape: SoundShape): Int {
        if (beats.size < 8) return 0
        fun peak(a: FloatArray, f: Int): Float {
            var v = 0f
            for (k in f - 1..f + 2) v = max(v, a.getOrElse(k) { 0f })
            return v
        }
        val pair = FloatArray(2)
        val quarter = FloatArray(4)
        for (k in beats.indices) {
            val lo = peak(shape.low, beats[k])
            val md = peak(shape.mid, beats[k])
            pair[k % 2] += lo - md
            quarter[k % 4] += lo
        }
        val p = if (pair[0] >= pair[1]) 0 else 1
        return if (quarter[p] >= quarter[p + 2]) p else p + 2
    }

    /**
     * A kick moment struck together with a snare is the backbeat: it shows
     * as a snare. Struck together means the mids rise there well above how
     * they rise under a kick alone (the quietest third of the kicks).
     */
    private fun backbeats(notes: List<Cand>, shape: SoundShape): List<Cand> {
        val mid = shape.mid
        fun rise(f: Int): Float {
            var r = 0f
            for (k in f - 2..f + 2) if (k in 1 until mid.size) r = max(r, mid[k] - mid[k - 1])
            return r
        }
        val kicks = notes.filter { it.voice == Voice.KICK }
        if (kicks.size < 8) return notes
        val rises = FloatArray(kicks.size) { rise(kicks[it].f) }.also { it.sort() }
        val base = rises[rises.size / 3]
        val bar = max(base * 1.8f, base + 0.08f)
        return notes.map { n ->
            if (n.voice == Voice.KICK && rise(n.f) > bar) Cand(n.f, n.p, Voice.SNARE) else n
        }
    }

    /**
     * Lanes from the beat's place in the bar, so a groove that repeats in
     * the music repeats under the fingers: a note on the bar's first beat
     * plays lane 2, the second lane 1, the third lane 3, the fourth lane 4,
     * and the next four bars answer in mirror.
     * Between the beats, a kick answers the kick before it in the middle,
     * a snare the snare before it on the outside, and hi-hats sweep.
     */
    private fun assignLanes(notes: List<Cand>, beats: IntArray, period: Float, phase: Int) {
        var last = -1
        var lastF = -1000
        var lastOuter = 3
        var hatStep = 0
        // Every other four bars the pattern is mirrored: a phrase, then its answer.
        val byBeat = arrayOf(intArrayOf(1, 0, 2, 3), intArrayOf(2, 3, 1, 0))
        val hatCycle = intArrayOf(3, 2, 1, 0, 1, 2)
        for (n in notes) {
            val beat = beatIndex(beats, n.f, period)
            val inBar = (((beat - phase) % 4) + 4) % 4
            val phrase = Math.floorDiv(beat - phase, 16)
            val on = beats.size < 8 || onBeat(beats, n.f)
            var lane = when {
                on -> byBeat[Math.floorMod(phrase, 2)][inBar]
                n.voice == Voice.KICK -> if (last == 1 || last == 2) 3 - last else 1 + (beat and 1)
                n.voice == Voice.SNARE -> 3 - lastOuter
                else -> hatCycle[hatStep++ % hatCycle.size]
            }
            // Never the same lane twice in a quarter of a second.
            if (lane == last && n.f - lastF < 11) lane = when (lane) { 0 -> 1; 3 -> 2; 1 -> 0; else -> 3 }
            n.lane = lane
            if (lane == 0 || lane == 3) lastOuter = lane
            last = lane
            lastF = n.f
        }
    }

    /**
     * A note becomes a hold when the sound rings on after it (its band stays
     * up) and the lane, and the next note, leave room: at least a beat and a
     * half before the next note. The hold ends half a beat before that note.
     */
    private fun makeHolds(notes: List<Cand>, shape: SoundShape, period: Float, diff: Difficulty) {
        if (notes.size < 4) return
        val minGap = 1.5f * period
        val budget = max(1, (notes.size * if (diff == Difficulty.EASY) 0.08f else 0.12f).toInt())
        var made = 0
        var lastHoldF = -100000
        for (i in 0 until notes.size - 1) {
            if (made >= budget) break
            val n = notes[i]
            val next = notes[i + 1].f
            if (next - n.f < minGap || n.p < 0.3f) continue
            if (n.f - lastHoldF < 4 * period) continue
            val end = (next - 0.5f * period).toInt()
            if (end - n.f < period) continue
            // Rings on: through the hold the bass or the mids (a held bass
            // note, a pad, a voice) stay above half of what they were at the
            // hit, sampled every few frames.
            if (!ringsOn(shape.low, n.f, end) && !ringsOn(shape.mid, n.f, end)) continue
            n.endF = end
            made++
            lastHoldF = n.f
        }
    }

    private fun ringsOn(band: FloatArray, from: Int, to: Int): Boolean {
        val atHit = levelNear(band, from)
        if (atHit < 0.25f) return false
        var k = from + 3
        while (k < to) {
            if (band.getOrElse(k) { 0f } < atHit * 0.5f) return false
            k += 3
        }
        return true
    }

    /** Hard: two lanes at once on the strongest downbeat kicks, two beats apart at least. */
    private fun addChords(out: ArrayList<Note>, beats: IntArray, period: Float) {
        if (beats.isEmpty()) return
        val hz = SoundShape.HZ.toFloat()
        val twins = ArrayList<Note>()
        var lastChord = -1e9f
        for (i in out.indices) {
            val n = out[i]
            if (n.voice != Voice.KICK || n.power < 0.85f || n.hold) continue
            val f = (n.timeMs / 1000f * hz - 0.5f).roundToInt()
            if (!onBeat(beats, f)) continue
            if (n.timeMs - lastChord < 2 * period * 1000f / hz - 40f) continue
            val prev = out.getOrNull(i - 1)
            val next = out.getOrNull(i + 1)
            if (prev != null && n.timeMs - prev.timeMs < 300f) continue
            if (next != null && next.timeMs - n.timeMs < 300f) continue
            lastChord = n.timeMs
            out[i] = Note(n.timeMs, 1, n.voice, n.power)
            twins.add(Note(n.timeMs, 2, n.voice, n.power))
        }
        out.addAll(twins)
    }

    private fun levelNear(a: FloatArray, f: Int): Float {
        var best = 0f
        for (k in f..f + 3) best = max(best, a.getOrElse(k) { 0f })
        return best
    }

    private fun upper(a: IntArray, v: Int): Int {
        var lo = 0
        var hi = a.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (a[mid] <= v) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Which beat [f] belongs to: the nearest tracked beat, or the period's count without a grid. */
    private fun beatIndex(beats: IntArray, f: Int, period: Float): Int {
        if (beats.size < 2) return (f / period).roundToInt()
        val i = upper(beats, f)
        return when {
            i == 0 -> 0
            i >= beats.size -> beats.size - 1 + ((f - beats.last()) / period).roundToInt()
            f - beats[i - 1] <= beats[i] - f -> i - 1
            else -> i
        }
    }

    private fun onBeat(beats: IntArray, f: Int): Boolean {
        val i = upper(beats, f)
        return (i > 0 && f - beats[i - 1] <= 2) || (i < beats.size && beats[i] - f <= 2)
    }

    /** On a quarter of a beat (a sixteenth note), within 3 frames. */
    private fun nearGrid(beats: IntArray, f: Int): Boolean {
        val i = upper(beats, f) - 1
        if (i < 0 || i >= beats.size - 1) return false
        val span = (beats[i + 1] - beats[i]).toFloat()
        val ph = (f - beats[i]) / span
        return abs(ph - (ph * 4).roundToInt() / 4f) * span <= 3f
    }
}
