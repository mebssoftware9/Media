package com.media.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/**
 * The hop, on every bundled chart: tiles on the music, slabs that can be
 * left, jumps a thumb can make, and the orb played perfectly, standing
 * still, and a little off.
 */
class HopTest {
    private val root = File(System.getProperty("levels.dir") ?: "../app/src/main/assets/levels")

    private fun each(f: (String, Difficulty, Chart, HopPath) -> Unit) {
        for (folder in listOf("level-01", "level-02")) {
            val dir = File(root, folder)
            val level = LevelManifest.parse(File(dir, "level.json").readText())
            for ((d, file) in level.charts) {
                val chart = ChartFile.parse(File(dir, file.path).readText(), level)
                f("$folder ${d.label}", d, chart, HopPath.of(chart, d))
            }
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
    fun pathsFollowTheMusic() = each { name, d, chart, path ->
        val pads = path.pads
        val times = chart.notes.map { it.timeMs }.toSet()
        val moments = chart.notes.map { it.timeMs }.distinct().size
        println("$name: ${pads.size} tiles of $moments moments, ${pads.count { it.slab }} slabs, ${pads.count { it.twin >= 0 }} twins")
        assertTrue("$name: tiles", pads.size > 100)
        assertTrue("$name: keeps most of the music (${pads.size}/$moments)", pads.size >= moments * 0.85f)
        assertEquals("$name: one note per tile", pads.size, path.chart.notes.size)
        for ((i, p) in pads.withIndex()) {
            assertEquals(i, p.index)
            assertTrue("$name: tile $i at ${p.timeMs} is on a note", p.timeMs in times)
            assertTrue("$name: column", p.column in 0..3)
            if (p.twin >= 0) assertEquals("$name: twin beside its tile", 1, abs(p.twin - p.column))
            if (p.slab) assertTrue("$name: slab $i long enough", p.endMs - p.timeMs >= HopPath.MIN_SLAB_MS)
        }
        for ((a, b) in pads.zipWithNext()) {
            assertTrue("$name: ${a.timeMs} then ${b.timeMs}", b.timeMs - a.timeMs >= HopPath.MIN_GAP_MS)
            if (a.slab) assertTrue("$name: slab at ${a.timeMs} leaves time", b.timeMs - a.endMs >= HopPath.SLAB_LEAVE_MS - 0.5f)
            val gap = b.timeMs - a.endMs
            val reach = max(1, (HopPath.columnsPerSecond(d) * gap / 1000f).toInt())
            assertTrue("$name: jump at ${b.timeMs} of ${abs(b.column - a.column)} in $gap ms", abs(b.column - a.column) <= reach)
        }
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
        println("$name standing still: ${"%.2f".format(run.finalAccuracy)}, ${run.miss} misses")
        assertTrue("$name: misses", run.miss > run.total / 4)
        assertTrue("$name: no stars", run.finalAccuracy < 0.70f)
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
