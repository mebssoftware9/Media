package com.media.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A level as it ships in the game: the files the manifest promises, and
 * charts a person can play with two thumbs, in time with the track, paced
 * as the blueprint asks, played perfectly and badly.
 */
abstract class BundledLevelTest(
    folder: String,
    private val number: Int,
    private val title: String,
    private val world: World,
    private val tempo: ClosedFloatingPointRange<Float>,
    /** Where the level's folder is: in the app, or (a level delivered online) in online-levels/. */
    private val online: Boolean = false
) {
    private val dir = if (online) File("../online-levels", folder)
        else File(System.getProperty("levels.dir") ?: "../app/src/main/assets/levels", folder)
    private val level = LevelManifest.parse(File(dir, "level.json").readText())
    private val charts = level.charts.mapValues { (_, f) -> ChartFile.parse(File(dir, f.path).readText(), level) }

    private fun sha(f: File) = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun manifestMatchesItsFiles() {
        assertEquals("level_%02d".format(number), level.songId)
        assertEquals(number, level.number)
        assertEquals(title, level.title)
        assertEquals(world.id, level.worldId)
        // The campaign plays this very folder, or (online) downloads it.
        assertEquals(if (online) null else "levels/${dir.name}", Campaign.level(number).asset)
        assertEquals(Difficulty.entries.toSet(), level.charts.keys)
        for (f in listOf(level.audio, level.bands) + level.charts.values) {
            val file = File(dir, f.path)
            assertTrue("${f.path} exists", file.exists())
            assertEquals("${f.path} size", f.sizeBytes, file.length())
            assertEquals("${f.path} sha256", f.sha256, sha(file))
        }
        assertTrue("tempo ${level.bpm}", level.bpm in tempo)
        assertTrue("beats ${level.beatsMs.size}", level.beatsMs.size >= level.durationMs / level.beatMs * 0.9f)
        assertTrue("sections in order", level.sections.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
        assertEquals("opening", level.sections.first().role)
        assertEquals("finale", level.sections.last().role)
        val bands = Bands.parse(File(dir, level.bands.path).readBytes())
        assertEquals(50, bands.hz)
        assertTrue("bands cover the song", abs(bands.frames - level.durationMs / 20f) < 100f)
        assertTrue("bands move", (0 until 200).map { bands.low(30000f + it * 100f) }.let { it.max() - it.min() > 0.3f })
    }

    @Test
    fun chartsArePlayable() {
        for ((d, c) in charts) {
            val notes = c.notes
            println("${d.label}: ${notes.size} notes, ${notes.count { it.hold }} holds, ${notes.groupBy { it.timeMs }.count { it.value.size == 2 }} doubles, level ${c.level}")
            assertTrue("${d.label} sorted", notes.zipWithNext().all { (a, b) -> a.timeMs <= b.timeMs })
            assertTrue(notes.all { it.lane in 0..3 && it.endMs >= it.timeMs && it.timeMs > 0f && it.endMs < level.durationMs })
            // No jacks: a lane is never asked again within 120 ms of letting go.
            val free = FloatArray(4) { -1e9f }
            for (n in notes) {
                assertTrue("${d.label} jack on lane ${n.lane} at ${n.timeMs}", n.timeMs - free[n.lane] >= 120f)
                free[n.lane] = n.endMs
            }
            // Together means at once and one per thumb; apart means 100 ms or more.
            val byTime = notes.groupBy { it.timeMs }
            for ((t, g) in byTime) {
                assertTrue("${d.label} at most two at $t", g.size <= 2)
                if (g.size == 2) assertTrue("${d.label} double at $t is one per thumb", (g[0].lane < 2) != (g[1].lane < 2))
            }
            val times = byTime.keys.sorted()
            assertTrue("${d.label} no flams", times.zipWithNext().all { (a, b) -> b - a >= 100f })
            // A thumb holding a note plays nothing else until it lets go.
            for (h in notes.filter { it.hold }) {
                val thumb = h.lane / 2
                val clash = notes.firstOrNull { it !== h && it.lane / 2 == thumb && it.timeMs > h.timeMs && it.timeMs < h.endMs }
                assertTrue("${d.label} thumb busy holding lane ${h.lane} at ${h.timeMs}: ${clash?.timeMs}", clash == null)
            }
            // Never more than the difficulty allows in any two seconds.
            for ((i, n) in notes.withIndex()) {
                val k = notes.subList(i, notes.size).takeWhile { it.timeMs < n.timeMs + 2000f }.size
                assertTrue("${d.label} too dense at ${n.timeMs}: $k", k <= (d.maxPerSecond * 2f).roundToInt() + 1)
            }
        }
        val counts = Difficulty.entries.map { charts.getValue(it).notes.size }
        assertTrue("easy < normal < hard: $counts", counts[0] < counts[1] && counts[1] < counts[2])
    }

    @Test
    fun chartsAreInTimeWithTheTrack() {
        // Every note on a sixteenth of the track's own beat, within 30 ms.
        val beats = level.beatsMs
        for ((d, c) in charts) {
            var worst = 0f
            for (n in c.notes) {
                var i = beats.indexOfFirst { it > n.timeMs } - 1
                if (i < 0) i = 0
                if (i >= beats.size - 1) i = beats.size - 2
                val span = beats[i + 1] - beats[i]
                val ph = (n.timeMs - beats[i]) / span
                val off = abs(ph - (ph * 4).roundToInt() / 4f) * span
                worst = maxOf(worst, off)
            }
            println("${d.label}: worst distance from the sixteenth grid ${"%.1f".format(worst)} ms")
            assertTrue("${d.label} off the grid by $worst ms", worst <= 30f)
        }
    }

    @Test
    fun pacingFollowsTheBlueprint() {
        val opening = level.sections.first()
        for ((d, c) in charts) {
            val first = c.notes.first().timeMs
            assertTrue("${d.label}: room before the first note ($first)", first >= 3000f)
            // A note snapped (up to 30 ms) early onto the attack of the next section's first beat is that section's.
            val early = c.notes.filter { it.timeMs < opening.endMs - 30f }
            // The opening teaches taps: no holds, no doubles.
            assertTrue("${d.label}: holds in the opening", early.none { it.hold })
            assertTrue("${d.label}: doubles in the opening", early.groupBy { it.timeMs }.none { it.value.size > 1 })
            // The first 20-30 seconds are approachable.
            val firstHalfMinute = c.notes.count { it.timeMs < 30000f } / 30f
            val whole = c.notes.size / (c.lastMs / 1000f)
            assertTrue("${d.label}: opening busier than the song ($firstHalfMinute vs $whole)", firstHalfMinute < whole)
            // It ends on purpose: the last note is a double at the finale.
            val last = c.notes.filter { it.timeMs == c.notes.last().timeMs }
            assertEquals("${d.label}: final double", 2, last.size)
            assertEquals(level.finaleMs, last.first().timeMs, 1f)
        }
    }

    /** Plays [c]: [offset] gives a press's timing per note (null = not played). */
    private fun play(c: Chart, d: Difficulty, offset: (Int, Note) -> Float?): Run {
        val run = Run(c, d)
        val notes = c.notes
        val releaseAt = FloatArray(4) { -1f }
        var ni = 0
        var t = -3000f
        while (t < c.lastMs + 1500f) {
            for (l in 0 until 4) if (releaseAt[l] >= 0f && t >= releaseAt[l]) { run.release(l, t); releaseAt[l] = -1f }
            while (ni < notes.size) {
                val n = notes[ni]
                val off = offset(ni, n)
                val at = n.timeMs + (off ?: 0f)
                if (at > t) break
                if (off != null) {
                    run.press(n.lane, at)
                    releaseAt[n.lane] = if (n.hold) n.endMs else at + 50f
                }
                ni++
            }
            run.update(t)
            t += 4f
        }
        run.finish()
        return run
    }

    @Test
    fun perfectAndSloppyPlay() {
        for ((d, c) in charts) {
            val perfect = play(c, d) { _, _ -> 0f }
            assertEquals("${d.label} all judged", c.notes.size, perfect.judged)
            assertEquals("${d.label} all perfect", c.notes.size, perfect.perfect)
            assertTrue(perfect.fullCombo && perfect.allPerfect)
            assertEquals(1f, perfect.finalAccuracy, 1e-6f)
            assertEquals(3, Stars.of(perfect.finalAccuracy))
            assertEquals(c.notes.size, perfect.maxCombo)
            assertTrue("${d.label} score ${perfect.score}", perfect.score >= c.notes.size * 1000L)

            // A player a bit loose: every fifth note missed, the rest up to 70 ms out.
            val rnd = java.util.Random(5)
            val sloppy = play(c, d) { i, _ -> if (i % 5 == 4) null else (rnd.nextFloat() - 0.5f) * 140f }
            val acc = sloppy.finalAccuracy
            println("${d.label}: perfect ${perfect.score}, sloppy ${sloppy.score} at ${"%.1f".format(acc * 100)}% (${sloppy.perfect}/${sloppy.great}/${sloppy.good}/${sloppy.miss}) -> ${Stars.of(acc)} stars")
            assertTrue(sloppy.miss >= c.notes.size / 5 - 2)
            assertTrue(acc < 0.85f && acc > 0.4f)
            // Missing one note in five breaks the combo: about half the points at most (a short chart sits near it).
            assertTrue("${d.label} sloppy ${sloppy.score} of ${perfect.score}", sloppy.score < perfect.score * 0.55f)
        }
    }
}

/** "Deep Impact": Hypnotic Dark Beat, 126 BPM, a steady grid pulled to its kicks. */
class Level01Test : BundledLevelTest("level-01", 1, "Deep Impact", World.DEEP_IMPACT, 125f..127f)

/** "Void": Obsidian Impact, 104.5 BPM, its beat followed through the song, notes on its clicks. */
class Level02Test : BundledLevelTest("level-02", 2, "Void", World.VOID, 103.5f..105.5f)

/** "Overload": Bounce Confident, 90 BPM, a steady grid pulled to its kicks; delivered online. */
class Level03Test : BundledLevelTest("level-03", 3, "Overload", World.OVERLOAD, 89f..91f, online = true)

/** Level 04: online, Punchy Four-on-the-Floor at 126 BPM, the beat followed as it speeds up a little. */
class Level04Test : BundledLevelTest("level-04", 4, "Frostline", World.FROSTLINE, 125f..127.5f, online = true)

/** Level 05: online, Impact Groove at 130.8 BPM, its beat followed, notes on its click. */
class Level05Test : BundledLevelTest("level-05", 5, "Aftershock", World.AFTERSHOCK, 130f..131.5f, online = true)

/** Level 06: online, Bounce & Desire at 96 BPM after a beatless intro, notes on its click. */
class Level06Test : BundledLevelTest("level-06", 6, "Mirage", World.MIRAGE, 95.5f..96.5f, online = true)

/** Level 07: online, Controlled Impact at 144 BPM (its 3-3-2 bass is not the beat: the hats are). */
class Level07Test : BundledLevelTest("level-07", 7, "Reactor", World.REACTOR, 143.5f..144.5f, online = true)

/** Level 08: online, the second take of Controlled Impact, 155.5 BPM drifting up a little. */
class Level08Test : BundledLevelTest("level-08", 8, "Eclipse", World.ECLIPSE, 154.5f..156.5f, online = true)

/** Level 09: online, Tidal Sway at 97 BPM, a dembow groove (its 3-3-2 low end reads as 129: the tempo is given), notes on its click. */
class Level09Test : BundledLevelTest("level-09", 9, "Riptide", World.RIPTIDE, 96.5f..97.5f, online = true)

/** Level 10: online, Chrome Bounce at 125.8 BPM, slap house, a short level (1:30), notes on its click. */
class Level10Test : BundledLevelTest("level-10", 10, "Skyline", World.SKYLINE, 125.3f..126.3f, online = true)

/** Level 11: online, Nitro Rush at 130.5 BPM, Brazilian phonk; it ends on the 808 after the last drop (LEVEL_LAST_BAR=93), its bass-only outro left to play out. */
class Level11Test : BundledLevelTest("level-11", 11, "Redline", World.REDLINE, 130f..131f, online = true)
