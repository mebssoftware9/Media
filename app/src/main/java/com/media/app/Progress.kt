package com.media.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.TimeZone
import kotlin.math.min
import kotlin.math.roundToInt

// ============================================================================
//  PROGRESS - what keeps a player coming back, kept on the phone
//
//  Bests per song and difficulty (with the run's pace, so the next try can
//  race it), experience and level, and a daily streak that forgives: a
//  freeze is earned every seven days in a row and covers one missed day.
//  Nothing leaves the phone.
// ============================================================================

class Best(
    val score: Long,
    val accuracy: Float,
    val grade: Grade,
    val fullCombo: Boolean,
    val allPerfect: Boolean,
    val pace: LongArray?
)

class GameSettings(
    /** Added to every press: positive when the music reaches you late (Bluetooth). */
    val offsetMs: Int = 0,
    /** Note speed 1..10; 5 is each difficulty's own. */
    val speed: Int = 5,
    val haptics: Boolean = true,
    /** Sparks, rings and the world's full detail. Off for older phones. */
    val effects: Boolean = true,
    val difficulty: Difficulty = Difficulty.NORMAL
) {
    fun lookMs(d: Difficulty): Float = d.lookMs * 5f / speed.coerceIn(1, 10)
}

class Profile(
    val xp: Long,
    val streak: Int,
    val lastDay: Long,
    val freezes: Int,
    val dailyDay: Long,
    val plays: Int,
    val seenHowTo: Boolean
)

class Reward(
    val xp: Int,
    val newBest: Boolean,
    val previous: Best?,
    val levelBefore: Int,
    val levelAfter: Int,
    val streak: Int,
    val streakGrew: Boolean,
    val usedFreeze: Boolean,
    val earnedFreeze: Boolean,
    val daily: Boolean
)

/** BPM and how busy each difficulty is, once a song has been charted. */
class LevelMeta(val bpm: Int, val levels: IntArray)

object Leveling {
    /** XP to go from [level] to the next. */
    fun need(level: Int): Long = 300L + 120L * (level - 1)

    fun levelOf(xp: Long): Int {
        var l = 1
        var left = xp
        while (left >= need(l)) { left -= need(l); l++ }
        return l
    }

    /** XP into the current level, and what the level needs. */
    fun within(xp: Long): Pair<Long, Long> {
        var l = 1
        var left = xp
        while (left >= need(l)) { left -= need(l); l++ }
        return left to need(l)
    }
}

class Progress private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("via_game", Context.MODE_PRIVATE)

    var settings by mutableStateOf(loadSettings())
        private set
    var profile by mutableStateOf(loadProfile())
        private set
    /** Bumped on every saved best: reading it makes a screen follow the bests. */
    var bests by mutableIntStateOf(0)
        private set

    fun today(): Long {
        val now = System.currentTimeMillis()
        return (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L
    }

    /** The streak as it stands today: gone if a day was missed with no freeze to cover it. */
    fun streakNow(): Int {
        val p = profile
        val gap = today() - p.lastDay
        return when {
            gap <= 1 -> p.streak
            gap == 2L && p.freezes > 0 -> p.streak
            else -> 0
        }
    }

    fun playedToday(): Boolean = profile.lastDay == today()
    fun dailyDone(): Boolean = profile.dailyDay == today()

    fun update(s: GameSettings) {
        settings = s
        prefs.edit()
            .putInt("offset", s.offsetMs).putInt("speed", s.speed)
            .putBoolean("haptics", s.haptics).putBoolean("effects", s.effects)
            .putString("difficulty", s.difficulty.name)
            .apply()
    }

    fun sawHowTo() {
        if (profile.seenHowTo) return
        prefs.edit().putBoolean("howto", true).apply()
        profile = loadProfile()
    }

    fun best(song: Song, d: Difficulty): Best? {
        @Suppress("UNUSED_VARIABLE") val follow = bests
        val raw = prefs.getString("b|${song.key}|${d.name}", null) ?: return null
        return runCatching {
            val f = raw.split(';')
            Best(
                score = f[0].toLong(),
                accuracy = f[1].toInt() / 10000f,
                grade = Grade.valueOf(f[2]),
                fullCombo = f[3] == "1",
                allPerfect = f[4] == "1",
                pace = f.getOrNull(5)?.takeIf { it.isNotEmpty() }?.split(',')?.map { it.toLong() }?.toLongArray()
            )
        }.getOrNull()
    }

    fun meta(song: Song): LevelMeta? {
        @Suppress("UNUSED_VARIABLE") val follow = bests
        val raw = prefs.getString("m|${song.key}", null) ?: return null
        return runCatching {
            val f = raw.split(',').map { it.toInt() }
            LevelMeta(f[0], intArrayOf(f[1], f[2], f[3]))
        }.getOrNull()
    }

    fun noteLevel(song: Song, d: Difficulty, chart: Chart) {
        val old = meta(song)
        val levels = old?.levels?.copyOf() ?: IntArray(3)
        if (old?.bpm == chart.bpm && levels[d.ordinal] == chart.level) return
        levels[d.ordinal] = chart.level
        prefs.edit().putString("m|${song.key}", "${chart.bpm},${levels[0]},${levels[1]},${levels[2]}").apply()
        bests++
    }

    /** A finished run: its best, its XP, the day's streak. */
    fun record(song: Song, run: Run, d: Difficulty, daily: Boolean): Reward {
        val before = profile
        val prev = best(song, d)
        val acc = run.finalAccuracy
        val grade = Grade.of(acc)
        val newBest = !run.failed && (prev == null || run.score > prev.score)
        val e = prefs.edit()
        if (newBest) {
            e.putString(
                "b|${song.key}|${d.name}",
                listOf(
                    run.score.toString(), (acc * 10000).roundToInt().toString(), grade.name,
                    if (run.fullCombo || prev?.fullCombo == true) "1" else "0",
                    if (run.allPerfect || prev?.allPerfect == true) "1" else "0",
                    run.pace.joinToString(",")
                ).joinToString(";")
            )
        } else if (prev != null && !run.failed && (run.fullCombo && !prev.fullCombo)) {
            // A full combo is kept even when the score was not a best.
            e.putString(
                "b|${song.key}|${d.name}",
                listOf(
                    prev.score.toString(), (prev.accuracy * 10000).roundToInt().toString(), prev.grade.name, "1",
                    if (prev.allPerfect || run.allPerfect) "1" else "0", prev.pace?.joinToString(",") ?: ""
                ).joinToString(";")
            )
        }

        // Experience: accuracy and length, more for harder, half for a fall.
        val minutes = (run.chart.lastMs / 60000f).coerceIn(0.6f, 2.5f)
        var xp = (40f + 160f * acc) * d.xp * minutes
        if (run.failed) xp *= 0.5f
        if (newBest && prev != null) xp += 50f
        if (run.fullCombo && prev?.fullCombo != true) xp += 100f
        val isDaily = daily && before.dailyDay != today() && !run.failed
        if (isDaily) xp *= 2f
        val gained = xp.roundToInt()

        // The streak: one day more, a freeze over one missed day, else a fresh start.
        val t = today()
        var streak = before.streak
        var freezes = before.freezes
        var usedFreeze = false
        var earned = false
        val grew = before.lastDay != t
        if (grew) {
            val gap = t - before.lastDay
            streak = when {
                gap == 1L -> streak + 1
                gap == 2L && freezes > 0 -> { freezes--; usedFreeze = true; streak + 1 }
                else -> 1
            }
            if (streak % 7 == 0 && freezes < 2) { freezes++; earned = true }
        }
        val xpAfter = before.xp + gained
        e.putLong("xp", xpAfter).putInt("streak", streak).putLong("lastDay", t).putInt("freezes", freezes)
            .putInt("plays", before.plays + 1)
        if (isDaily) e.putLong("dailyDay", t)
        e.apply()
        profile = loadProfile()
        bests++
        return Reward(
            xp = gained, newBest = newBest, previous = prev,
            levelBefore = Leveling.levelOf(before.xp), levelAfter = Leveling.levelOf(xpAfter),
            streak = streak, streakGrew = grew, usedFreeze = usedFreeze, earnedFreeze = earned, daily = isDaily
        )
    }

    /** The pace a best run kept, at [progress] 0..1 of the chart. */
    fun paceAt(best: Best?, progress: Float): Long? {
        val p = best?.pace ?: return null
        if (p.size < 2) return null
        val x = progress.coerceIn(0f, 1f) * (p.size - 1)
        val i = min(p.size - 2, x.toInt())
        val f = x - i
        return (p[i] + (p[i + 1] - p[i]) * f).toLong()
    }

    private fun loadSettings() = GameSettings(
        offsetMs = prefs.getInt("offset", 0),
        speed = prefs.getInt("speed", 5),
        haptics = prefs.getBoolean("haptics", true),
        effects = prefs.getBoolean("effects", true),
        difficulty = runCatching { Difficulty.valueOf(prefs.getString("difficulty", null) ?: "") }.getOrDefault(Difficulty.NORMAL)
    )

    private fun loadProfile() = Profile(
        xp = prefs.getLong("xp", 0L),
        streak = prefs.getInt("streak", 0),
        lastDay = prefs.getLong("lastDay", -10L),
        freezes = prefs.getInt("freezes", 0),
        dailyDay = prefs.getLong("dailyDay", -10L),
        plays = prefs.getInt("plays", 0),
        seenHowTo = prefs.getBoolean("howto", false)
    )

    /** Today's song: chosen the first time it is asked for today, then the same all day. */
    fun daily(songs: List<Song>): Song? {
        val t = today()
        if (prefs.getLong("dailyPickDay", -1L) == t) {
            val kept = prefs.getString("dailyPickKey", null)
            songs.firstOrNull { it.key == kept }?.let { return it }
        }
        val s = dailyPick(songs, t) ?: return null
        prefs.edit().putLong("dailyPickDay", t).putString("dailyPickKey", s.key).apply()
        return s
    }

    companion object {
        @Volatile private var instance: Progress? = null
        fun get(context: Context): Progress =
            instance ?: synchronized(this) { instance ?: Progress(context.applicationContext).also { instance = it } }

        /** A song for [day], from a hash of it: a different one tomorrow. */
        fun dailyPick(songs: List<Song>, day: Long): Song? {
            if (songs.isEmpty()) return null
            val h = ((day * 2654435761L) xor (day ushr 3)) and 0x7fffffff
            return songs[(h % songs.size).toInt()]
        }
    }
}
