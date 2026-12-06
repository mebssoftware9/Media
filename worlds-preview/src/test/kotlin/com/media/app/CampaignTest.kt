package com.media.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The blueprint's rules: windows, points, milestones, stars, unlocks, challenges, achievements. */
class CampaignTest {

    private class Rec(val stars: Map<Int, Int> = emptyMap(), val done: Set<Int> = emptySet()) : Records {
        override fun stars(level: Int) = stars[level] ?: 0
        override fun completed(level: Int) = level in done
    }

    private fun open(r: Records) = Campaign.levels.filter { Campaign.unlocked(it, r) }.map { it.number }

    @Test
    fun unlocks() {
        assertEquals(listOf(1), open(Rec()))
        assertEquals(listOf(1, 2), open(Rec(done = setOf(1))))
        assertEquals(listOf(1, 2), open(Rec(mapOf(2 to 1), setOf(1, 2))))
        assertEquals(listOf(1, 2, 3), open(Rec(mapOf(2 to 2), setOf(1, 2))))
        assertEquals(listOf(1, 2, 3, 4), open(Rec(mapOf(2 to 2), setOf(1, 2, 3))))
        assertEquals(listOf(1, 2, 5), open(Rec(mapOf(1 to 3), setOf(1))))
        // Levels 01 and 02 have their files in the game; 02 opens once 01 is finished.
        assertTrue(Campaign.playable(Campaign.level(1), Rec()))
        assertFalse(Campaign.playable(Campaign.level(2), Rec()))
        assertTrue(Campaign.playable(Campaign.level(2), Rec(done = setOf(1))))
        assertFalse(Campaign.playable(Campaign.level(3), Rec(mapOf(2 to 3), setOf(1, 2))))
    }

    @Test
    fun featured() {
        // Home offers the level to play next: 01, then 02 once 01 is done, and 02 still when both are.
        assertEquals(1, Campaign.featured(Rec()).number)
        assertEquals(2, Campaign.featured(Rec(done = setOf(1))).number)
        assertEquals(2, Campaign.featured(Rec(mapOf(1 to 3, 2 to 1), setOf(1, 2))).number)
        // Each world's id finds it again; one we do not know is Deep Impact's.
        for (w in World.entries) assertEquals(w, World.of(w.id))
        assertEquals(World.DEEP_IMPACT, World.of("nowhere"))
    }

    @Test
    fun stars() {
        assertEquals(3, Stars.of(1f)); assertEquals(3, Stars.of(0.95f))
        assertEquals(2, Stars.of(0.9499f)); assertEquals(2, Stars.of(0.85f))
        assertEquals(1, Stars.of(0.8499f)); assertEquals(1, Stars.of(0.70f))
        assertEquals(0, Stars.of(0.6999f))
    }

    @Test
    fun windowsAndPoints() {
        val n = Note(1000f, 0, Voice.KICK, 1f)
        fun judge(d: Difficulty, at: Float): Judgement? {
            val run = Run(Chart(listOf(n), FloatArray(0), 476f, 3000f), d)
            run.press(0, at)
            run.update(2000f)
            return run.results[0]
        }
        assertEquals(Judgement.PERFECT, judge(Difficulty.NORMAL, 1040f))
        assertEquals(Judgement.GREAT, judge(Difficulty.NORMAL, 1041f))
        assertEquals(Judgement.GREAT, judge(Difficulty.HARD, 920f))
        assertEquals(Judgement.GOOD, judge(Difficulty.NORMAL, 1120f))
        assertEquals(Judgement.MISS, judge(Difficulty.NORMAL, 1121f))
        assertEquals(Judgement.PERFECT, judge(Difficulty.EASY, 1050f))
        assertEquals(Judgement.GOOD, judge(Difficulty.EASY, 1150f))
        assertEquals(1000, Judgement.PERFECT.points)
        assertEquals(700, Judgement.GREAT.points)
        assertEquals(400, Judgement.GOOD.points)
        assertEquals(1f, Milestones.multiplier(9))
        assertEquals(1.1f, Milestones.multiplier(10))
        assertEquals(1.5f, Milestones.multiplier(100))
        assertEquals(2f, Milestones.multiplier(1000))
        assertEquals(3, Milestones.reached(100))
        assertEquals(-1, Milestones.reached(101))
    }

    @Test
    fun challengesAndAchievements() {
        for (day in 0L until 40L) {
            val c = Challenge.forDay(day)
            assertEquals(3, c.toSet().size)
            assertEquals(c, Challenge.forDay(day))
        }
        assertTrue((0L until 10L).map { Challenge.forDay(it) }.toSet().size > 3)
        val clean = RunSummary(1, Difficulty.HARD, 500_000, 0.97f, 300, 280, 20, 0, 0, true)
        assertEquals(1, Challenge.CLEAN.progressOf(clean))
        assertEquals(1, Challenge.HARD.progressOf(clean))
        assertEquals(100, Challenge.COMBO.progressOf(clean))
        assertEquals(1, Achievement.FIRST_IMPACT.progress(0, clean, 1))
        assertEquals(250, Achievement.COMBO_HUNTER.progress(0, clean, 1))
        assertEquals(1, Achievement.PERFECTIONIST.progress(0, clean, 1))
        assertEquals(1, Achievement.MUSIC_EXPLORER.progress(0, clean, 1))
        val quit = RunSummary(1, Difficulty.EASY, 1000, 0.99f, 3, 3, 0, 0, 0, false)
        assertEquals(0, quit.stars)
        assertEquals(0, Challenge.ACCURACY.progressOf(quit))
        assertEquals(0, Achievement.FIRST_IMPACT.progress(0, quit, 0))
        assertTrue(Leveling.xpFor(clean, 3) > Leveling.xpFor(clean, 0))
        assertEquals(1, Leveling.levelOf(0)); assertEquals(2, Leveling.levelOf(Leveling.need(1)))
    }

    @Test
    fun json() {
        val v = Json.parse("""{"a": [1, -2.5e1, "x\"yA"], "b": {"c": true, "d": null}, "e": []}""") as Map<*, *>
        assertEquals(listOf(1.0, -25.0, "x\"yA"), v["a"])
        assertEquals(mapOf("c" to true, "d" to null), v["b"])
        assertEquals(emptyList<Any>(), v["e"])
    }

    private fun summary(d: Difficulty, accuracy: Float, miss: Int, completed: Boolean = true) =
        RunSummary(1, d, 0L, accuracy, 0, 0, 0, 0, miss, completed)

    @Test
    fun coins() {
        // A quit run earns nothing; harder charts, stars, new stars and a clean run earn more.
        assertEquals(0, Coins.forRun(summary(Difficulty.HARD, 1f, 0, completed = false), 3))
        assertEquals(15, Coins.forRun(summary(Difficulty.EASY, 0.5f, 4), 0))
        assertEquals(20 + 30 + 75 + 15, Coins.forRun(summary(Difficulty.NORMAL, 0.99f, 0), 3))
        assertEquals(30 + 20, Coins.forRun(summary(Difficulty.HARD, 0.9f, 2), 0))
        // A three-star Normal run is enough for the first orb that costs anything in a couple of tries.
        val first = OrbSkin.entries.first { !it.free }
        assertTrue(Coins.welcome(0) + Coins.forRun(summary(Difficulty.NORMAL, 0.96f, 1), 3) >= first.price)
        assertEquals(100 + 25 * 7, Coins.welcome(7))
    }

    @Test
    fun orbs() {
        // One free orb, the first; the rest dearer down the list, the last ones behind player levels.
        assertEquals(listOf(OrbSkin.MIDNIGHT), OrbSkin.entries.filter { it.free })
        assertEquals(OrbSkin.entries.map { it.price }.sorted(), OrbSkin.entries.map { it.price })
        assertEquals(null, Coins.missing(OrbSkin.SATURN, 150, 1))
        assertEquals("40 more coins", Coins.missing(OrbSkin.SATURN, 110, 1))
        assertEquals("Player level 3", Coins.missing(OrbSkin.DISCO, 5000, 2))
        assertEquals(null, Coins.missing(OrbSkin.DISCO, 650, 3))
        for (s in OrbSkin.entries) assertTrue(s.title.isNotBlank() && s.look.isNotBlank())
    }

    @Test
    fun breaks() {
        val m = 60_000L
        val s = 1_000L
        // Not at a new player's first break; after that at most one every 90 s of any full-screen ad.
        assertFalse(Breaks.due(1, 1, 10 * m, 10 * m))
        assertTrue(Breaks.due(2, 1, 90 * s, 10 * m))
        assertFalse(Breaks.due(9, 3, 89 * s, 10 * m))
        // Not in the app's first minute.
        assertFalse(Breaks.due(9, 3, 10 * m, 59 * s))
        // A coin video pays a fair share of an orb, and not without limit.
        assertTrue(Coins.PER_AD * Coins.ADS_PER_DAY < OrbSkin.GALAXY.price)
    }
}
