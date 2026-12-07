package com.media.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Power (Run.kt): the meter filled by landings, the shields it gives, the
 * miss a shield takes, and fever once both are held.
 */
class PowerTest {
    /** A plain chart: a note every 500 ms on lane 0. */
    private fun chart(n: Int) = Chart(
        List(n) { Note(1000f + it * 500f, 0, Voice.KICK, 1f) },
        FloatArray(n + 8) { 1000f + it * 500f }, 500f, 1000f + n * 500f + 2000f
    )

    private fun events(run: Run): MutableList<Power> = mutableListOf<Power>().also { l -> run.onPower = { l.add(it) } }

    @Test
    fun perfectsFillTheMeterWithShieldsThenFever() {
        val c = chart(200)
        val run = Run(c, Difficulty.NORMAL)
        val got = events(run)
        // 30 Perfects fill it: the first shield on the 30th landing.
        for (i in 0 until 29) run.land(i, Judgement.PERFECT, c.notes[i].timeMs)
        assertEquals(0, run.shields)
        assertTrue(run.charge > 0.9f)
        run.land(29, Judgement.PERFECT, c.notes[29].timeMs)
        assertEquals(1, run.shields)
        assertEquals(0f, run.charge, 1e-4f)
        for (i in 30 until 60) run.land(i, Judgement.PERFECT, c.notes[i].timeMs)
        assertEquals(Run.MAX_SHIELDS, run.shields)
        assertEquals(listOf(Power.SHIELD, Power.SHIELD), got)
        // Both held: the next full meter starts fever, eight seconds of double points.
        for (i in 60 until 90) run.land(i, Judgement.PERFECT, c.notes[i].timeMs)
        assertEquals(Power.FEVER, got.last())
        val at = c.notes[89].timeMs
        assertTrue(run.fever(at + 1f))
        assertFalse(run.fever(at + Run.FEVER_MS))
        assertEquals(1f, run.feverLeft(at), 1e-4f)
        // The meter rests in fever.
        assertEquals(0f, run.charge, 0f)
        val before = run.score
        val mult = run.multiplier
        run.land(90, Judgement.PERFECT, c.notes[90].timeMs)
        assertEquals(before + (1000 * Milestones.multiplier(run.combo) * 2f).toLong(), run.score)
        assertTrue(mult > 0f)
        assertEquals(0f, run.charge, 0f)
    }

    @Test
    fun aShieldTakesAMissKeepingLifeAndCombo() {
        val c = chart(100)
        val run = Run(c, Difficulty.HARD)
        val got = events(run)
        for (i in 0 until 30) run.land(i, Judgement.PERFECT, c.notes[i].timeMs)
        assertEquals(1, run.shields)
        val life = run.life
        val combo = run.combo
        run.land(30, Judgement.MISS, c.notes[30].timeMs)
        assertEquals(0, run.shields)
        assertEquals(1, run.saves)
        assertEquals(life, run.life, 0f)
        assertEquals(combo, run.combo)
        assertEquals(Power.SAVED, got.last())
        // It is still a miss: no full combo, the stars counted honestly.
        assertEquals(1, run.miss)
        assertFalse(run.fullCombo)
        // With no shield left the next miss costs as before.
        run.land(31, Judgement.MISS, c.notes[31].timeMs)
        assertEquals(0, run.combo)
        assertEquals(life - Run.drain(Difficulty.HARD), run.life, 1e-4f)
    }

    @Test
    fun aRewardedStartHoldsBothShields() {
        val c = chart(40)
        val run = Run(c, Difficulty.NORMAL)
        repeat(3) { run.giveShield() }
        assertEquals(Run.MAX_SHIELDS, run.shields)
        // Missing from the first tile: the shields take two, then the life drains as ever.
        for (i in 0 until 12) run.land(i, Judgement.MISS, c.notes[i].timeMs)
        assertEquals(2, run.saves)
        assertTrue(run.lost)
        assertEquals(c.notes[2 + Math.ceil((1.0 - 1e-4) / Run.drain(Difficulty.NORMAL)).toInt() - 1].timeMs, run.lostAtMs, 0.5f)
    }

    @Test
    fun easyChargesFaster() {
        assertTrue(Run.chargeFor(Judgement.PERFECT, Difficulty.EASY) > Run.chargeFor(Judgement.PERFECT, Difficulty.NORMAL))
        assertTrue(Run.chargeFor(Judgement.PERFECT, Difficulty.NORMAL) > Run.chargeFor(Judgement.GREAT, Difficulty.NORMAL))
        assertTrue(Run.chargeFor(Judgement.GREAT, Difficulty.NORMAL) > Run.chargeFor(Judgement.GOOD, Difficulty.NORMAL))
        assertEquals(0f, Run.chargeFor(Judgement.MISS, Difficulty.EASY), 0f)
    }

    @Test
    fun takenUpAgainTheMeterIsAsItWasThere() {
        val c = chart(120)
        val run = Run(c, Difficulty.NORMAL)
        for (i in 0 until 45) run.land(i, Judgement.PERFECT, c.notes[i].timeMs)
        val charge = run.charge
        val shields = run.shields
        for (i in 45 until 70) run.land(i, Judgement.MISS, c.notes[i].timeMs)
        assertTrue(run.lost)
        run.rewind(c.notes[45].timeMs)
        assertEquals(charge, run.charge, 1e-5f)
        assertEquals(shields, run.shields)
        assertEquals(0, run.saves)
        assertFalse(run.fever(c.notes[45].timeMs))
    }

    /** On the real levels: how many power-ups a good and a middling player see. */
    @Test
    fun onTheLevels() {
        val root = File("../app/src/main/assets/levels")
        for (dir in listOf(File(root, "level-01"), File(root, "level-02"), File("../online-levels/level-05"))) {
            val level = LevelManifest.parse(File(dir, "level.json").readText())
            val charts = level.charts.mapValues { (_, f) -> ChartFile.parse(File(dir, f.path).readText(), level) }
            for (d in Difficulty.entries) {
                val path = HopPath.of(charts, d)
                for ((who, every) in listOf("perfect" to Int.MAX_VALUE, "one in eight missed" to 8)) {
                    val run = Run(path.chart, d)
                    val got = events(run)
                    for ((i, p) in path.pads.withIndex()) {
                        val j = if (i % every == every - 1) Judgement.MISS else if (every < 99 && i % 3 == 0) Judgement.GOOD else Judgement.PERFECT
                        run.land(i, j, p.timeMs)
                    }
                    val sh = got.count { it == Power.SHIELD }
                    val fv = got.count { it == Power.FEVER }
                    println("${dir.name} ${d.label} $who: ${path.pads.size} tiles, $sh shields, $fv fevers, ${run.saves} saves, lost ${run.lost}")
                    assertTrue("${dir.name} ${d.label} $who: shields come", sh >= 2)
                    if (every == 8) assertTrue("${dir.name} ${d.label}: shields take misses", run.saves >= 2)
                }
            }
        }
    }
}
