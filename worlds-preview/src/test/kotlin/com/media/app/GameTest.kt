package com.media.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * The game end to end, off the device: each Original is composed, heard
 * through the same band meter the phone uses, charted at every difficulty
 * and played perfectly and badly.
 */
class GameTest {

    private fun shapeOf(samples: FloatArray): SoundShape {
        val meter = BandMeter(Synth.RATE, SoundShape.HZ)
        for (x in samples) meter.push(x)
        return meter.shape()!!
    }

    @Test
    fun originalsChartAndPlay() {
        val out = File("build/game").apply { mkdirs() }
        for (o in OriginalSong.entries) {
            val c = Synth.composition(o)
            val t0 = System.nanoTime()
            val pcm = Synth.render(c)
            val renderMs = (System.nanoTime() - t0) / 1e6
            Synth.writeWav(pcm, File(out, "${o.slug}.wav"))
            val shape = shapeOf(pcm)
            val durMs = pcm.size * 1000f / Synth.RATE
            for (d in Difficulty.entries) {
                val chart = ChartMaker.make(shape, durMs, d)
                val holds = chart.notes.count { it.hold }
                val lanes = IntArray(4).also { a -> chart.notes.forEach { a[it.lane]++ } }
                println(
                    "${o.title} ${d.label}: render ${"%.0f".format(renderMs)}ms bpm ${chart.bpm} " +
                        "notes ${chart.notes.size} holds $holds level ${chart.level} lanes ${lanes.joinToString()} " +
                        "first ${"%.0f".format(chart.notes.firstOrNull()?.timeMs ?: -1f)} last ${"%.0f".format(chart.lastMs)}"
                )
                assertTrue("${o.title} ${d.label} has notes", chart.notes.size > 40)
                assertTrue("${o.title} tempo", abs(chart.bpm - c.bpm) <= 2f || abs(chart.bpm - c.bpm * 2) <= 3f || abs(chart.bpm * 2 - c.bpm) <= 3f)
                // Sorted, lanes in range, no two notes in a lane closer than 100 ms.
                var prev = -1f
                val lastInLane = FloatArray(4) { -1e9f }
                for (n in chart.notes) {
                    assertTrue(n.timeMs >= prev); prev = n.timeMs
                    assertTrue(n.lane in 0..3)
                    assertTrue("jack in ${o.title} ${d.label} at ${n.timeMs}", n.timeMs - lastInLane[n.lane] >= 100f)
                    lastInLane[n.lane] = maxOf(n.timeMs, n.endMs)
                }
                // Perfect play: every note Perfect, holds kept to the end.
                val run = Run(chart, d)
                assertTrue("no Surge in the count-in", !run.surgeOn(-2500f) && run.multiplier(-2500f) == 1f)
                val held = IntArray(4) { -1 }
                var t = -500f
                var ni = 0
                while (t < chart.lastMs + 1000f) {
                    while (ni < chart.notes.size && chart.notes[ni].timeMs <= t) {
                        val n = chart.notes[ni]
                        run.press(n.lane, n.timeMs)
                        if (n.hold) held[n.lane] = ni else run.release(n.lane, n.timeMs + 30f)
                        ni++
                    }
                    for (l in 0 until 4) if (held[l] >= 0 && chart.notes[held[l]].endMs <= t) { run.release(l, t); held[l] = -1 }
                    run.update(t)
                    t += 16f
                }
                run.finish()
                assertEquals(chart.notes.size, run.counts[0])
                assertTrue(run.allPerfect)
                assertEquals(Grade.SS, Grade.of(run.finalAccuracy))
                assertTrue(run.surges > 0)
                // Sloppy play: every third note missed, the rest 80 ms late.
                val bad = Run(chart, d)
                t = -500f; ni = 0
                while (t < chart.lastMs + 1000f) {
                    while (ni < chart.notes.size && chart.notes[ni].timeMs + 80f <= t) {
                        val n = chart.notes[ni]
                        if (ni % 3 != 0) { bad.press(n.lane, n.timeMs + 80f); bad.release(n.lane, n.timeMs + 100f) }
                        ni++
                    }
                    bad.update(t)
                    t += 16f
                }
                assertEquals(chart.notes.size, bad.judged)
                assertTrue(bad.late > 0 && bad.early == 0)
                assertTrue(abs(bad.medianOffsetMs() - 80f) < 1f)
                println("   perfect score ${run.score} surges ${run.surges}; sloppy ${bad.score} acc ${"%.2f".format(bad.finalAccuracy)} grade ${Grade.of(bad.finalAccuracy)} failed ${bad.failed} light ${"%.2f".format(bad.light)}")
            }
        }
    }
}
