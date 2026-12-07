package com.media.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * The hop, on every level (bundled and online) and difficulty: a tile on every beat the
 * music can be heard on, slabs ridden in whole beats, jumps a thumb can make,
 * and the orb played perfectly, standing still, and a little off.
 */
class HopTest {
    private val root = File(System.getProperty("levels.dir") ?: "../app/src/main/assets/levels")

    private fun each(f: (String, Difficulty, Map<Difficulty, Chart>, HopPath) -> Unit) {
        for ((folder, dir) in listOf("level-01" to File(root, "level-01"), "level-02" to File(root, "level-02"), "level-03" to File("../online-levels/level-03"), "level-04" to File("../online-levels/level-04")) +
            (5..11).map { "level-%02d".format(it).let { f -> f to File("../online-levels/$f") } }) {
            val level = LevelManifest.parse(File(dir, "level.json").readText())
            val charts = level.charts.mapValues { (_, file) -> ChartFile.parse(File(dir, file.path).readText(), level) }
            for (d in Difficulty.entries) f("$folder ${d.label}", d, charts, HopPath.of(charts, d))
        }
    }

    /** Plays [path] at [fps] frames a second with [steer] choosing the orb's place each frame. */
    private fun play(path: HopPath, d: Difficulty, fps: Float = 60f, steer: (Hopper, Float) -> Unit): Run {
        val run = Run(path.chart, d)
        val hop = Hopper(path, run, d)
        var t = (path.pads.first().timeMs - 2000f)
        val end = path.chart.lastMs + 1000f
        while (t < end) {
            steer(hop, t)
            hop.step(t)
            run.update(t)
            t += 1000f / fps
        }
        run.finish()
        return run
    }

    @Test
    fun tilesComeDownOnTheBeat() = each { name, d, charts, path ->
        val pads = path.pads
        val chart = charts.getValue(d)
        val grid = Grid(chart.beatsMs)
        fun off(t: Float) = grid.at(t).let { abs(it - Math.round(it)) }
        val noteTimes = chart.notes.map { it.timeMs }.toSet()
        val eighths = pads.count { off(it.timeMs) >= HopPath.ON_BEAT }
        println("$name: ${pads.size} tiles, ${pads.count { it.slab }} slabs, ${pads.count { it.twin >= 0 }} twins, $eighths eighths")
        // Enough to play: a short song (Level 10, 1:30) has fewer, never sparser.
        val perSecond = pads.size * 1000f / (pads.last().timeMs - pads.first().timeMs)
        println("$name: %.2f tiles a second".format(perSecond))
        assertTrue("$name: tiles", pads.size > 150 && perSecond > 1.2f)
        assertEquals("$name: one note per tile", pads.size, path.chart.notes.size)
        for ((i, p) in pads.withIndex()) {
            assertEquals(i, p.index)
            assertTrue("$name: column", p.column in 0..3)
            if (p.twin >= 0) assertEquals("$name: twin beside its tile", 1, abs(p.twin - p.column))
            if (off(p.timeMs) >= HopPath.ON_BEAT) {
                assertEquals("$name: tile $i at ${p.timeMs} off the beat", Difficulty.HARD, d)
                assertTrue("$name: an eighth on one of the chart's notes", p.timeMs in noteTimes)
            }
            if (p.slab) {
                assertTrue("$name: slab $i long enough", p.endMs - p.timeMs >= HopPath.MIN_SLAB_MS)
                assertTrue("$name: slab $i left on a beat", off(p.endMs) < 0.01f)
            }
        }
        // Steady: never more than two beats between leaving one tile and coming down on the next.
        for ((a, b) in pads.zipWithNext()) {
            assertTrue("$name: ${a.endMs} then ${b.timeMs}", b.timeMs - a.endMs >= HopPath.MIN_GAP_MS)
            val beats = grid.at(b.timeMs) - grid.at(a.endMs)
            assertTrue("$name: ${"%.2f".format(beats)} beats from ${a.endMs} to ${b.timeMs}", beats <= 2f + HopPath.ON_BEAT)
            val jump = abs(b.column - a.column)
            val most = when (d) {
                Difficulty.EASY -> 1
                Difficulty.NORMAL -> 2
                Difficulty.HARD -> max(1, (HopPath.columnsPerSecond(d) * (b.timeMs - a.endMs) / 1000f).toInt())
            }
            assertTrue("$name: jump at ${b.timeMs} of $jump", jump <= most)
        }
        // Every beat the music can be heard on (a Hard note on it) is a landing, unless a slab is being ridden over it.
        val heard = charts.getValue(Difficulty.HARD).notes.map { grid.at(it.timeMs) }.filter { abs(it - Math.round(it)) < HopPath.ON_BEAT }
            .map { Math.round(it) }.toSortedSet()
        val landed = pads.map { Math.round(grid.at(it.timeMs)) }.toSet()
        val from = Math.round(grid.at(pads.first().timeMs)); val to = Math.round(grid.at(pads.last().endMs))
        val due = heard.filter { r -> r in from..to && pads.none { it.slab && grid.at(it.timeMs) < r - 0.5f && grid.at(it.endMs) > r - 0.5f } }
        val caught = due.count { it in landed }
        println("$name: ${caught} of ${due.size} heard beats are landings")
        assertTrue("$name: heard beats landed ($caught/${due.size})", caught >= due.size * 0.98f)
    }

    /**
     * A slow phone (8 frames a second, as the emulator ran): the autoplay
     * still lands every tile dead centre, and a finger whose moves carry
     * their own time is judged where the orb was at each landing.
     */
    @Test
    fun slowFramesJudgeLandingsAtTheirOwnTime() = each { name, d, _, path ->
        val auto = play(path, d, fps = 8f) { h, t -> AutoSteer(h).play(t) }
        assertEquals("$name: autoplay all Perfect at 8 fps", auto.total, auto.perfect)
        // A finger: every 5 ms it moves to where the orb should be, its moves reaching the game once a frame.
        val finger = play(path, d, fps = 8f) { h, t ->
            var m = t - 125f
            var at = h.x
            while (m < t) { m += 5f; val want = h.ideal(m); h.steer(want - at, m); at = want }
        }
        assertEquals("$name: finger all Perfect at 8 fps", finger.total, finger.perfect)
    }

    @Test
    fun perfectPlayIsAllPerfect() = each { name, d, _, path ->
        val run = play(path, d) { h, t -> h.place(h.ideal(t)) }
        assertEquals("$name: every tile judged", run.total, run.judged)
        assertEquals("$name: all Perfect", run.total, run.perfect)
        assertTrue("$name: slabs ridden to the end", path.pads.indices.filter { path.pads[it].slab }.all { run.holdState[it] == 2.toByte() })
        assertEquals("$name: accuracy", 1f, run.finalAccuracy, 0.0001f)
        assertEquals("$name: three stars", 3, Stars.of(run.finalAccuracy))
        assertEquals("$name: no timing kept", 0, run.hitCount)
    }

    @Test
    fun standingStillIsNotEnough() = each { name, d, _, path ->
        val run = play(path, d) { _, _ -> }
        println("$name standing still: ${"%.2f".format(run.finalAccuracy)}, ${run.miss} misses of ${run.total}")
        assertTrue("$name: misses", run.miss > run.total / 4)
        assertTrue("$name: no stars", run.finalAccuracy < 0.70f)
    }

    @Test
    fun missingEveryTileLosesTheRun() = each { name, d, _, path ->
        // Always steered away from the tile: life empties on the miss that takes it to zero,
        // Easy's ninth tile in a row, Normal's seventh, Hard's fifth.
        val away = play(path, d) { h, t -> h.place(if (h.ideal(t) > 0) -Hopper.LIMIT else Hopper.LIMIT) }
        val fatal = Math.ceil((1.0 - 1e-4) / Run.drain(d)).toInt()
        assertTrue("$name: lost", away.lost)
        assertEquals("$name: lost on tile $fatal", path.pads[fatal - 1].timeMs, away.lostAtMs, 0.5f)
        assertEquals("$name: life empty", 0f, away.life, 0f)
        // Standing still lands the middle columns now and then, and loses all the same.
        val still = play(path, d) { _, _ -> }
        println("$name standing still: lost at ${"%.1f".format(still.lostAtMs / 1000f)} s")
        assertTrue("$name: standing still is lost", still.lost)
    }

    @Test
    fun playingWellNeverLoses() = each { name, d, _, path ->
        val perfect = play(path, d) { h, t -> h.place(h.ideal(t)) }
        assertTrue("$name: perfect play not lost", !perfect.lost)
        assertEquals("$name: perfect play keeps full life", 1f, perfect.life, 0f)
        // A tile in ten missed, the rest Perfect: never empty.
        val tenth = play(path, d) { h, t ->
            val i = h.lastAt(t) + 1
            h.place(if (i % 10 == 9) (if (h.ideal(t) > 0) -Hopper.LIMIT else Hopper.LIMIT) else h.ideal(t))
        }
        println("$name one in ten missed: ${tenth.miss} misses, life ${"%.2f".format(tenth.life)}, lost ${tenth.lost}")
        assertTrue("$name: one in ten missed is not lost", !tenth.lost)
    }

    @Test
    fun aLostRunIsTakenUpAgainWhereItWasLeft() = each { name, d, _, path ->
        val pads = path.pads
        val clean = play(path, d) { h, t -> h.place(h.ideal(t)) }
        // Perfect to tile 120, then still until the run is lost.
        val run = Run(path.chart, d)
        val hop = Hopper(path, run, d)
        var t = pads.first().timeMs - 2000f
        while (!run.lost) {
            if (hop.lastAt(t) < 120) hop.place(hop.ideal(t))
            hop.step(t); run.update(t)
            t += 1000f / 60f
        }
        assertTrue("$name: misses before taking it up", run.miss > 0)
        // Taken up again at the last tile it can be at or before tile 121, from four beats before the tile ahead of it.
        val r = (121 downTo 1).first { hop.resumable(it) }
        run.rewind(pads[r].timeMs)
        hop.resumeAt(r)
        assertTrue("$name: no longer lost", !run.lost)
        assertEquals("$name: life full", 1f, run.life, 0f)
        assertEquals("$name: carried until the tile before", pads[r - 1].timeMs, hop.carryUntil, 0f)
        assertEquals("$name: nothing missed before tile $r", 0, run.miss)
        t = pads[r - 1].timeMs - 4 * 500f
        val end = path.chart.lastMs + 1000f
        while (t < end) {
            // The finger is ignored while carried: steer it away, the orb stays on the path.
            if (!hop.carryUntil.isNaN()) hop.steer(1f, t) else hop.place(hop.ideal(t))
            hop.step(t); run.update(t)
            t += 1000f / 60f
        }
        run.finish()
        assertEquals("$name: every tile judged once", run.total, run.judged)
        assertEquals("$name: all Perfect after taking it up", run.total, run.perfect)
        assertEquals("$name: the score a clean run makes", clean.score, run.score)
        assertEquals("$name: one continue", 1, run.continues)
    }

    @Test
    fun aLostRunOffersTheTilesItReached() = each { name, d, _, path ->
        val pads = path.pads
        val run = Run(path.chart, d)
        val hop = Hopper(path, run, d)
        var t = pads.first().timeMs - 2000f
        // Perfect to tile 80, then steered away from every tile until lost.
        while (!run.lost) {
            hop.place(if (hop.lastAt(t) < 80) hop.ideal(t) else if (hop.ideal(t) > 0f) -Hopper.LIMIT else Hopper.LIMIT)
            hop.step(t); run.update(t)
            t += 1000f / 60f
        }
        hop.fall(run.lostAtMs)
        val judged = run.judged
        hop.step(run.lostAtMs + 5000f)
        assertEquals("$name: nothing lands once the orb has fallen", judged, run.judged)
        val points = hop.takeUpPoints(run.lostAtMs)
        assertTrue("$name: somewhere to take it up", points.isNotEmpty())
        for (k in points.indices) {
            assertTrue("$name: ${points[k]} resumable", hop.resumable(points[k]))
            assertTrue("$name: ${points[k]} reached", pads[points[k]].timeMs <= run.lostAtMs)
            if (k > 0) assertTrue("$name: in order", points[k] > points[k - 1])
        }
        val first = hop.takeUpDefault(points, run.lostAtMs)
        val back = run.lostAtMs - Hopper.TAKE_UP_BACK_MS
        assertTrue("$name: offered first some seconds before the fall", pads[first].timeMs <= back)
        assertTrue("$name: and no further back than that", points.none { it > first && pads[it].timeMs <= back })
    }

    @Test
    fun aLittleOffIsGreatNotPerfect() = each { name, d, _, path ->
        val rnd = java.util.Random(3)
        var off = 0f
        var last = -1
        val run = play(path, d) { h, t ->
            val i = h.lastAt(t)
            if (i != last) { last = i; off = (rnd.nextFloat() - 0.5f) * 0.5f }
            h.place(h.ideal(t) + off)
        }
        println("$name a little off: ${"%.3f".format(run.finalAccuracy)}  P ${run.perfect} GR ${run.great} M ${run.miss}")
        assertEquals("$name: never off the tile", 0, run.miss)
        assertTrue("$name: some Great", run.great > 0)
        assertTrue("$name: mostly good", run.finalAccuracy > 0.8f)
    }

    @Test
    fun theOrbGoesUpBetweenTilesAndDivesOnAMiss() = each { name, d, _, path ->
        val run = Run(path.chart, d)
        val h = Hopper(path, run, d)
        val beats = path.chart.beatsMs
        val a = path.pads[10]; val b = path.pads[11]
        h.place(a.x); h.step(a.timeMs)
        assertEquals("$name: on the tile", 0f, h.height(a.endMs, beats), 0.001f)
        assertTrue("$name: up between", h.height((a.endMs + b.timeMs) / 2f, beats) > 0.3f)
        // Miss the next one by a mile.
        h.place(if (b.x > 0) -Hopper.LIMIT else Hopper.LIMIT)
        h.step(b.timeMs)
        assertEquals(Judgement.MISS, run.results[b.index])
        val c = path.pads[12]
        assertTrue("$name: under the path after a miss", h.height((b.timeMs + c.timeMs) / 2f, beats) < -0.5f)
    }
}
