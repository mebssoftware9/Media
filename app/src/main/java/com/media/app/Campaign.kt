package com.media.app

// ============================================================================
//  CAMPAIGN - the levels, their worlds, how each one opens, and what a run
//  earns: stars, daily challenges, achievements, experience
//
//  The blueprint's rules, as data and plain functions. Levels 01 and 02 ship
//  in the app; the others are announced with their unlock rule and arrive
//  later as downloads.
//
//  Pure Kotlin, no Android: the JVM tests check the rules.
// ============================================================================

/** A level's world: its look, in ARGB. */
enum class World(
    val id: String,
    val title: String,
    val look: String,
    /** The world's main light. */
    val primary: Int,
    /** Its second light. */
    val secondary: Int,
    /** The deep colour of its sky. */
    val deep: Int
) {
    DEEP_IMPACT("deep-impact", "Deep Impact", "Dark blue futuristic arena", 0xFF2E7BFF.toInt(), 0xFF8B5CFF.toInt(), 0xFF040A22.toInt()),
    VOID("void", "Void", "Purple cosmic digital space", 0xFF9D5CFF.toInt(), 0xFF4D7CFF.toInt(), 0xFF0D0620.toInt()),
    OVERLOAD("overload", "Overload", "Amber industrial energy world", 0xFFFFA62B.toInt(), 0xFFFF5A36.toInt(), 0xFF1A0B04.toInt()),
    FROSTLINE("frostline", "Frostline", "Icy cyan crystalline environment", 0xFF3EE6FF.toInt(), 0xFFA9F3FF.toInt(), 0xFF031820.toInt()),
    AFTERSHOCK("aftershock", "Aftershock", "Shattered stage after the storm", 0xFFFF4D6D.toInt(), 0xFFFFC857.toInt(), 0xFF1A050B.toInt());

    companion object {
        /** The world a level's manifest names (its world_id); Deep Impact if it names none we know. */
        fun of(id: String): World = entries.firstOrNull { it.id == id } ?: DEEP_IMPACT
    }
}

/** How a level opens. */
sealed class Unlock(val text: String) {
    data object Bundled : Unlock("Available now")
    class Complete(val level: Int) : Unlock("Complete Level %02d".format(level))
    class StarsIn(val level: Int, val stars: Int) : Unlock("Earn $stars stars in Level %02d".format(level))
    class ThreeStarsAnywhere : Unlock("Earn 3 stars in any level")
}

class CampaignLevel(
    val number: Int,
    val title: String,
    val world: World,
    val unlock: Unlock,
    /** Where its files are in the app's assets; null until it can be downloaded. */
    val asset: String?
) {
    val code: String get() = "%02d".format(number)
}

/** What the campaign needs to know of a player's records. */
interface Records {
    /** The most stars earned in [level] on any difficulty, 0..3. */
    fun stars(level: Int): Int
    /** Finished at least once, on any difficulty. */
    fun completed(level: Int): Boolean
}

object Campaign {
    val levels = listOf(
        CampaignLevel(1, "Deep Impact", World.DEEP_IMPACT, Unlock.Bundled, "levels/level-01"),
        CampaignLevel(2, "Void", World.VOID, Unlock.Complete(1), "levels/level-02"),
        CampaignLevel(3, "Overload", World.OVERLOAD, Unlock.StarsIn(2, 2), null),
        CampaignLevel(4, "Frostline", World.FROSTLINE, Unlock.Complete(3), null),
        CampaignLevel(5, "Aftershock", World.AFTERSHOCK, Unlock.ThreeStarsAnywhere(), null)
    )

    fun level(n: Int): CampaignLevel = levels.first { it.number == n }

    fun unlocked(l: CampaignLevel, r: Records): Boolean = when (val u = l.unlock) {
        Unlock.Bundled -> true
        is Unlock.Complete -> r.completed(u.level)
        is Unlock.StarsIn -> r.stars(u.level) >= u.stars
        is Unlock.ThreeStarsAnywhere -> levels.any { r.stars(it.number) >= 3 }
    }

    /** Unlocked and its files are here: it can be played now. */
    fun playable(l: CampaignLevel, r: Records): Boolean = l.asset != null && unlocked(l, r)

    /**
     * The level to play next: the first one that can be played and is not
     * finished yet; when all are, the last one that can be played.
     */
    fun featured(r: Records): CampaignLevel =
        levels.firstOrNull { playable(it, r) && !r.completed(it.number) } ?: levels.lastOrNull { playable(it, r) } ?: levels.first()

    /** The next level after [n], if there is one. */
    fun next(n: Int): CampaignLevel? = levels.firstOrNull { it.number == n + 1 }

    fun totalStars(r: Records): Int = levels.sumOf { r.stars(it.number) }
}

/** The blueprint's thresholds: 95, 85 and 70 per cent accuracy. */
object Stars {
    fun of(accuracy: Float): Int = when {
        accuracy >= 0.95f -> 3
        accuracy >= 0.85f -> 2
        accuracy >= 0.70f -> 1
        else -> 0
    }

    /** The accuracy the next star needs, or null at three. */
    fun nextAt(stars: Int): Float? = when (stars) { 0 -> 0.70f; 1 -> 0.85f; 2 -> 0.95f; else -> null }
}

/** A finished run, as the campaign sees it. */
class RunSummary(
    val level: Int,
    val difficulty: Difficulty,
    val score: Long,
    val accuracy: Float,
    val maxCombo: Int,
    val perfect: Int,
    val great: Int,
    val good: Int,
    val miss: Int,
    /** Played to the end (not quit). */
    val completed: Boolean
) {
    val stars: Int get() = if (completed) Stars.of(accuracy) else 0
    val noMiss: Boolean get() = completed && miss == 0
}

// ----------------------------------------------------------- daily --------

enum class Challenge(val title: String, val text: String, val target: Int, val xp: Int) {
    ACCURACY("Precision run", "Complete any song with at least 90% accuracy", 1, 150),
    COMBO("Hundred streak", "Reach a 100-note combo", 100, 150),
    CLEAN("Clean sheet", "Complete a song without a miss", 1, 200),
    PERFECTS("Fifty perfect", "Hit 50 Perfect notes today", 50, 120),
    HARD("Go hard", "Complete a Hard chart", 1, 200);

    /** How far one run moves this challenge: added for PERFECTS, the best value otherwise. */
    fun progressOf(r: RunSummary): Int = when (this) {
        ACCURACY -> if (r.completed && r.accuracy >= 0.90f) 1 else 0
        COMBO -> r.maxCombo.coerceAtMost(target)
        CLEAN -> if (r.noMiss) 1 else 0
        PERFECTS -> r.perfect
        HARD -> if (r.completed && r.difficulty == Difficulty.HARD) 1 else 0
    }

    val adds: Boolean get() = this == PERFECTS

    companion object {
        /** The day's three, the same for every player on that day. */
        fun forDay(day: Long): List<Challenge> {
            val all = entries
            val start = Math.floorMod(day, all.size.toLong()).toInt()
            val step = 1 + Math.floorMod(day / all.size, (all.size - 1).toLong()).toInt()
            val picked = LinkedHashSet<Challenge>()
            var i = start
            while (picked.size < 3) { picked.add(all[i % all.size]); i += step }
            return picked.toList()
        }
    }
}

// ------------------------------------------------------ achievements -------

enum class Achievement(val title: String, val text: String, val target: Int) {
    FIRST_IMPACT("First Impact", "Finish Level 01", 1),
    RHYTHM_STARTER("Rhythm Starter", "Reach a 50-note combo", 50),
    PRECISION("Precision", "Achieve 95% accuracy", 1),
    UNBROKEN("Unbroken", "Complete a song without a miss", 1),
    COMBO_HUNTER("Combo Hunter", "Reach a 250-note combo", 250),
    PERFECTIONIST("Perfectionist", "Earn 3 stars", 1),
    MUSIC_EXPLORER("Music Explorer", "Complete five songs", 5);

    /** Progress towards it after [r], given the progress before and the levels completed so far (with this run's). */
    fun progress(before: Int, r: RunSummary, levelsCompleted: Int): Int = maxOf(before, when (this) {
        FIRST_IMPACT -> if (r.completed && r.level == 1) 1 else 0
        RHYTHM_STARTER, COMBO_HUNTER -> r.maxCombo
        PRECISION -> if (r.completed && r.accuracy >= 0.95f) 1 else 0
        UNBROKEN -> if (r.noMiss) 1 else 0
        PERFECTIONIST -> if (r.stars >= 3) 1 else 0
        MUSIC_EXPLORER -> levelsCompleted
    }).coerceAtMost(target)
}

// ---------------------------------------------------------- experience ----

object Leveling {
    /** XP to go from [level] to the next. */
    fun need(level: Int): Long = 400L + 150L * (level - 1)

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

    /** A run's experience: accuracy, difficulty, and a bonus for each new star. */
    fun xpFor(r: RunSummary, newStars: Int): Int {
        if (!r.completed) return 10
        val base = 60f + 240f * r.accuracy
        val k = when (r.difficulty) { Difficulty.EASY -> 1f; Difficulty.NORMAL -> 1.3f; Difficulty.HARD -> 1.7f }
        return (base * k).toInt() + 100 * newStars
    }
}
