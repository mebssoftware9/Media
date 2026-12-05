package com.media.app

import kotlin.math.max
import kotlin.math.roundToInt

// ============================================================================
//  CHART - the notes a level is played with
//
//  Authored per difficulty and shipped with the level (LevelData.kt reads
//  them): every note sits on something you can hear in the track. Holds are
//  judged on the press; held, they score as they go, and letting go early
//  only stops their points.
//
//  Pure Kotlin, no Android: the JVM tests compile it too.
// ============================================================================

enum class Difficulty(val label: String, val lookMs: Float, val maxPerSecond: Float, val xp: Float) {
    EASY("Easy", 1900f, 2.4f, 1.0f),
    NORMAL("Normal", 1550f, 4.2f, 1.3f),
    HARD("Hard", 1250f, 6.5f, 1.7f)
}

/** What the note is played on in the track: the kick, the snare or a rim, the hats. */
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
    /** The song's beats, in ms. */
    val beatsMs: FloatArray,
    /** One beat, in ms. */
    val beatMs: Float,
    val durationMs: Float,
    /** Which of [beatsMs] starts a bar: index % 4 == barPhase. */
    val barPhase: Int = 0
) {
    val lastMs: Float get() = notes.lastOrNull()?.let { max(it.timeMs, it.endMs) } ?: 0f
    val bpm: Int get() = (60000f / beatMs).roundToInt()

    /** How busy it is, 1..10: notes per second, holds counted half again. */
    val level: Int get() {
        if (notes.isEmpty()) return 1
        val span = max(10f, (lastMs - notes.first().timeMs) / 1000f)
        val weight = notes.sumOf { if (it.hold) 1.5 else 1.0 }.toFloat()
        return (weight / span * 1.6f + 0.5f).roundToInt().coerceIn(1, 10)
    }
}
