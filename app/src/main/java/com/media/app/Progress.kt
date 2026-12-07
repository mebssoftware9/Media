package com.media.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.roundToInt

// ============================================================================
//  PROGRESS - the player's records, kept on the phone
//
//  A record per level and difficulty (each difficulty's best is its own),
//  stars, experience and level, a daily streak that forgives one missed day
//  a week, the day's challenges and the achievements. Works offline; a
//  later account can sync it.
// ============================================================================

class GameSettings(
    /** Added to every press: positive when the music reaches you late (Bluetooth). */
    val offsetMs: Int = 0,
    /** Note speed 1..10; 5 is each difficulty's own. */
    val speed: Int = 5,
    val haptics: Boolean = true,
    /** Sparks, haze and the arena's full detail. Off for older phones. */
    val effects: Boolean = true,
    /** Softer bursts and no strobing beams. */
    val reducedFlash: Boolean = false,
    val difficulty: Difficulty = Difficulty.NORMAL,
    /** The menus' music (the last level's song), 0..1; 0 is off. */
    val musicVolume: Float = 0.6f,
    /** The game's sounds, 0..1. */
    val effectsVolume: Float = 0.8f
) {
    fun lookMs(d: Difficulty): Float = d.lookMs * 5f / speed.coerceIn(1, 10)

    fun copy(
        offsetMs: Int = this.offsetMs, speed: Int = this.speed, haptics: Boolean = this.haptics,
        effects: Boolean = this.effects, reducedFlash: Boolean = this.reducedFlash, difficulty: Difficulty = this.difficulty,
        musicVolume: Float = this.musicVolume, effectsVolume: Float = this.effectsVolume
    ) = GameSettings(offsetMs, speed, haptics, effects, reducedFlash, difficulty, musicVolume, effectsVolume)
}

/** A level's best on one difficulty. */
class LevelRecord(
    val score: Long,
    val accuracy: Float,
    val stars: Int,
    val maxCombo: Int,
    val fullCombo: Boolean,
    val plays: Int
)

class Profile(
    val xp: Long,
    val streak: Int,
    val lastDay: Long,
    val freezes: Int,
    val plays: Int,
    val seenHowTo: Boolean,
    val bestCombo: Int,
    val perfects: Long,
    /** Earned by playing, spent on orbs. */
    val coins: Int
) {
    val level: Int get() = Leveling.levelOf(xp)
}

/** What a finished run earned, for the results. */
class Reward(
    val summary: RunSummary,
    val xp: Int,
    val levelBefore: Int,
    val levelAfter: Int,
    val newRecord: Boolean,
    val previous: LevelRecord?,
    val starsBefore: Int,
    val challengesDone: List<Challenge>,
    val achievements: List<Achievement>,
    val unlocked: List<CampaignLevel>,
    val streak: Int,
    val streakGrew: Boolean,
    /** Coins earned: the run, its challenges and achievements. */
    val coins: Int
)

class Progress private constructor(context: Context) : Records {
    private val prefs = context.getSharedPreferences("via_campaign", Context.MODE_PRIVATE)

    var settings by mutableStateOf(loadSettings())
        private set
    var profile by mutableStateOf(loadProfile())
        private set
    /** Bumped on every save: reading it makes a screen follow the records. */
    var version by mutableIntStateOf(0)
        private set

    init {
        // Coins came in 8.5.0: everyone starts with some, and a player from
        // before them with what their stars would have earned.
        if (!prefs.getBoolean("coinsGiven", false)) {
            prefs.edit().putInt("coins", prefs.getInt("coins", 0) + Coins.welcome(Campaign.totalStars(this))).putBoolean("coinsGiven", true).commit()
            profile = loadProfile()
        }
    }

    fun today(): Long {
        val now = System.currentTimeMillis()
        return (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L
    }

    /** Milliseconds until the day's challenges change. */
    fun msToNextDay(): Long {
        val now = System.currentTimeMillis()
        val local = now + TimeZone.getDefault().getOffset(now)
        return 86_400_000L - Math.floorMod(local, 86_400_000L)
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

    fun update(s: GameSettings) {
        settings = s
        prefs.edit()
            .putInt("offset", s.offsetMs).putInt("speed", s.speed)
            .putBoolean("haptics", s.haptics).putBoolean("effects", s.effects)
            .putBoolean("reducedFlash", s.reducedFlash)
            .putString("difficulty", s.difficulty.name)
            .putFloat("musicVolume", s.musicVolume).putFloat("effectsVolume", s.effectsVolume)
            .apply()
        Sfx.apply(s)
    }

    /** The level whose song plays in the menus: the one played last (Level 01 to begin with). */
    var lastLevel by mutableIntStateOf(prefs.getInt("lastLevel", 1))
        private set

    fun played(level: Int) {
        if (lastLevel == level) return
        lastLevel = level
        prefs.edit().putInt("lastLevel", level).apply()
    }

    // --------------------------------------------------------------- orbs --

    /** The orb the player hops with. */
    var orb by mutableStateOf(runCatching { OrbSkin.valueOf(prefs.getString("orb", "MIDNIGHT")!!) }.getOrDefault(OrbSkin.MIDNIGHT))
        private set

    fun owns(s: OrbSkin): Boolean {
        @Suppress("UNUSED_VARIABLE") val follow = version
        return s.free || s.name in (prefs.getStringSet("orbs", emptySet()) ?: emptySet())
    }

    /** Buys [s] with coins, and hops with it. False if it cannot be bought yet. */
    fun buy(s: OrbSkin): Boolean {
        val p = profile
        if (owns(s) || Coins.missing(s, p.coins, p.level) != null) return false
        val owned = HashSet(prefs.getStringSet("orbs", emptySet()) ?: emptySet()).apply { add(s.name) }
        prefs.edit().putStringSet("orbs", owned).putInt("coins", p.coins - s.price).putString("orb", s.name).commit()
        orb = s
        profile = loadProfile()
        version++
        return true
    }

    /** Coins given outside a run: a doubled reward or a coin video. */
    /** A rewarded video was watched for "Start with 2 shields": the next run starts with both. */
    val shieldBoost: Boolean get() { @Suppress("UNUSED_VARIABLE") val f = version; return prefs.getBoolean("shieldBoost", false) }
    fun giveShieldBoost() { prefs.edit().putBoolean("shieldBoost", true).commit(); version++ }
    /** A run starts: true (and spent) if it has the shields. */
    fun takeShieldBoost(): Boolean {
        if (!prefs.getBoolean("shieldBoost", false)) return false
        prefs.edit().putBoolean("shieldBoost", false).commit(); version++
        return true
    }

    fun addCoins(n: Int) {
        if (n <= 0) return
        prefs.edit().putInt("coins", profile.coins + n).commit()
        profile = loadProfile()
        version++
    }

    /** Coin videos left today in the orb shop. */
    fun coinVideosLeft(): Int {
        @Suppress("UNUSED_VARIABLE") val follow = version
        val used = if (prefs.getLong("coinVideoDay", -1L) == today()) prefs.getInt("coinVideos", 0) else 0
        return (Coins.ADS_PER_DAY - used).coerceAtLeast(0)
    }

    /** A coin video watched to its reward: its coins, one fewer left today. */
    fun coinVideoWatched() {
        val day = today()
        val used = if (prefs.getLong("coinVideoDay", -1L) == day) prefs.getInt("coinVideos", 0) else 0
        prefs.edit().putLong("coinVideoDay", day).putInt("coinVideos", used + 1).putInt("coins", profile.coins + Coins.PER_AD).commit()
        profile = loadProfile()
        version++
    }

    fun select(s: OrbSkin) {
        if (!owns(s) || orb == s) return
        prefs.edit().putString("orb", s.name).apply()
        orb = s
    }

    fun sawHowTo() {
        if (profile.seenHowTo) return
        prefs.edit().putBoolean("howto", true).apply()
        profile = loadProfile()
    }

    // ------------------------------------------------------------ records --

    fun record(level: Int, d: Difficulty): LevelRecord? {
        @Suppress("UNUSED_VARIABLE") val follow = version
        val raw = prefs.getString("r|$level|${d.name}", null) ?: return null
        return runCatching {
            val f = raw.split(';')
            LevelRecord(f[0].toLong(), f[1].toInt() / 10000f, f[2].toInt(), f[3].toInt(), f[4] == "1", f[5].toInt())
        }.getOrNull()
    }

    override fun stars(level: Int): Int = Difficulty.entries.maxOf { record(level, it)?.stars ?: 0 }
    override fun completed(level: Int): Boolean = Difficulty.entries.any { record(level, it) != null }

    fun levelsCompleted(): Int = Campaign.levels.count { completed(it.number) }

    // -------------------------------------------------------- challenges --

    /** Today's three challenges, each with its progress. */
    fun challenges(): List<Pair<Challenge, Int>> {
        @Suppress("UNUSED_VARIABLE") val follow = version
        val day = today()
        val fresh = prefs.getLong("chDay", -1L) != day
        return Challenge.forDay(day).map { it to if (fresh) 0 else prefs.getInt("ch|${it.name}", 0) }
    }

    fun achievement(a: Achievement): Int {
        @Suppress("UNUSED_VARIABLE") val follow = version
        return prefs.getInt("ach|${a.name}", 0)
    }

    fun achievementsDone(): Int = Achievement.entries.count { achievement(it) >= it.target }

    // ------------------------------------------------------- a finished run --

    fun record(level: Int, run: Run, d: Difficulty, completed: Boolean): Reward {
        val summary = RunSummary(level, d, run.score, run.finalAccuracy, run.maxCombo, run.perfect, run.great, run.good, run.miss, completed)
        val before = profile
        val prev = record(level, d)
        val starsBefore = stars(level)
        val unlockedBefore = Campaign.levels.filter { Campaign.unlocked(it, this) }.map { it.number }.toSet()
        val e = prefs.edit()

        // The record: the best score keeps its run; stars and full combo are kept at their best.
        val newRecord = completed && (prev == null || run.score > prev.score)
        if (completed) {
            val keep = if (newRecord || prev == null) summary.let { LevelRecord(it.score, it.accuracy, it.stars, it.maxCombo, it.noMiss, 0) } else prev
            val rec = LevelRecord(
                keep.score, keep.accuracy, max(summary.stars, prev?.stars ?: 0), max(summary.maxCombo, prev?.maxCombo ?: 0),
                summary.noMiss || prev?.fullCombo == true, (prev?.plays ?: 0) + 1
            )
            e.putString("r|$level|${d.name}", listOf(
                rec.score, (rec.accuracy * 10000).roundToInt(), rec.stars, rec.maxCombo, if (rec.fullCombo) 1 else 0, rec.plays
            ).joinToString(";"))
        }
        e.commit()
        version++

        // The day's challenges.
        val day = today()
        if (prefs.getLong("chDay", -1L) != day) {
            val c = prefs.edit().putLong("chDay", day)
            for (ch in Challenge.entries) c.remove("ch|${ch.name}")
            c.commit()
        }
        val done = ArrayList<Challenge>()
        var challengeXp = 0
        val ce = prefs.edit()
        for (ch in Challenge.forDay(day)) {
            val was = prefs.getInt("ch|${ch.name}", 0)
            val now = (if (ch.adds) was + ch.progressOf(summary) else max(was, ch.progressOf(summary))).coerceAtMost(ch.target)
            ce.putInt("ch|${ch.name}", now)
            if (was < ch.target && now >= ch.target) { done.add(ch); challengeXp += ch.xp }
        }
        ce.commit()

        // Achievements.
        val levelsDone = levelsCompleted()
        val unlockedNow = ArrayList<Achievement>()
        val ae = prefs.edit()
        for (a in Achievement.entries) {
            val was = prefs.getInt("ach|${a.name}", 0)
            val now = a.progress(was, summary, levelsDone)
            if (now != was) ae.putInt("ach|${a.name}", now)
            if (was < a.target && now >= a.target) unlockedNow.add(a)
        }
        ae.commit()

        // Experience, coins and the streak.
        val newStars = max(0, stars(level) - starsBefore)
        val xp = Leveling.xpFor(summary, newStars) + challengeXp
        val coins = Coins.forRun(summary, newStars) + done.sumOf { Coins.forChallenge(it) } + Coins.ACHIEVEMENT * unlockedNow.size
        val t = day
        val streakBefore = streakNow()
        var streak = before.streak
        var freezes = before.freezes
        var grew = false
        if (completed && before.lastDay != t) {
            val gap = t - before.lastDay
            streak = when {
                gap == 1L -> streak + 1
                gap == 2L && freezes > 0 -> { freezes--; streak + 1 }
                else -> 1
            }
            grew = streak > streakBefore
            if (streak % 7 == 0) freezes = (freezes + 1).coerceAtMost(2)
        }
        prefs.edit()
            .putLong("xp", before.xp + xp)
            .putInt("streak", streak).putLong("lastDay", if (completed) t else before.lastDay).putInt("freezes", freezes)
            .putInt("plays", before.plays + 1)
            .putInt("bestCombo", max(before.bestCombo, run.maxCombo))
            .putLong("perfects", before.perfects + run.perfect)
            .putInt("coins", before.coins + coins)
            .commit()
        profile = loadProfile()
        version++

        val unlocked = Campaign.levels.filter { it.number !in unlockedBefore && Campaign.unlocked(it, this) }
        return Reward(
            summary, xp, Leveling.levelOf(before.xp), Leveling.levelOf(before.xp + xp), newRecord, prev, starsBefore,
            done, unlockedNow, unlocked, streak, grew, coins
        )
    }

    private fun loadSettings() = GameSettings(
        prefs.getInt("offset", 0), prefs.getInt("speed", 5), prefs.getBoolean("haptics", true),
        prefs.getBoolean("effects", true), prefs.getBoolean("reducedFlash", false),
        runCatching { Difficulty.valueOf(prefs.getString("difficulty", "NORMAL")!!) }.getOrDefault(Difficulty.NORMAL),
        prefs.getFloat("musicVolume", 0.6f), prefs.getFloat("effectsVolume", 0.8f)
    )

    private fun loadProfile() = Profile(
        prefs.getLong("xp", 0L), prefs.getInt("streak", 0), prefs.getLong("lastDay", -10L), prefs.getInt("freezes", 0),
        prefs.getInt("plays", 0), prefs.getBoolean("howto", false), prefs.getInt("bestCombo", 0), prefs.getLong("perfects", 0L),
        prefs.getInt("coins", 0)
    )

    companion object {
        @Volatile private var instance: Progress? = null
        fun get(context: Context): Progress = instance ?: synchronized(this) {
            instance ?: Progress(context.applicationContext).also { instance = it }
        }
    }
}
