package com.media.app

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * A look at a song before charting it: tempo, bar lines, and each bar's
 * energy per band. Runs only when asked:
 *
 *   ./gradlew :worlds-preview:test --tests '*TrackReport*' (or TRACK_WAV=/path/mono.wav in the environment)
 */
class TrackReport {

    @Test
    fun report() {
        val path = System.getProperty("track.wav") ?: System.getenv("TRACK_WAV")
        assumeTrue("set -Dtrack.wav", path != null)
        val (rate, pcm) = readWav(File(path!!))
        val meter = BandMeter(rate, SoundShape.HZ)
        for (x in pcm) meter.push(x)
        val shape = meter.shape()!!
        val onset = BeatGrid.onsetStrength(shape.low, shape.mid, shape.high)
        val period = BeatGrid.tempo(onset)
        val beats = BeatGrid.track(onset, period)
        val hz = SoundShape.HZ
        println("rate $rate, ${pcm.size / rate.toFloat()} s, frames ${shape.low.size}")
        println("period ${"%.3f".format(period)} frames = ${"%.2f".format(60f * hz / period)} BPM, beats ${beats.size}, first ${beats.take(8).map { it * 1000 / hz }}")
        // Beat-to-beat spacing, to see drift.
        val gaps = beats.toList().zipWithNext { a, b -> b - a }
        println("gaps min ${gaps.minOrNull()} max ${gaps.maxOrNull()} mean ${"%.3f".format(gaps.average())}")
        // Downbeat: which of 4 phases has the strongest low band.
        val phaseLow = FloatArray(4)
        for ((i, b) in beats.withIndex()) phaseLow[i % 4] += shape.low[b]
        println("low by phase ${phaseLow.map { (it * 10).roundToInt() / 10f }}")
        println("kicks ${shape.lowHits.size}, snares ${shape.midHits.size}, moments ${shape.moments.size}")
        // A constant tempo, fitted to every tracked beat: t = t0 + k * P.
        val n = beats.size
        val ks = DoubleArray(n) { it.toDouble() }
        val ts = DoubleArray(n) { beats[it] * 1000.0 / hz + 10.0 }
        val km = ks.average(); val tm = ts.average()
        var sxy = 0.0; var sxx = 0.0
        for (i in 0 until n) { sxy += (ks[i] - km) * (ts[i] - tm); sxx += (ks[i] - km) * (ks[i] - km) }
        val P = sxy / sxx; val t0 = tm - P * km
        val res = (0 until n).map { ts[it] - (t0 + P * it) }
        println("fit: t0 ${"%.1f".format(t0)} ms, P ${"%.3f".format(P)} ms = ${"%.3f".format(60000 / P)} BPM, residual max ${"%.1f".format(res.maxOf { kotlin.math.abs(it) })} mean abs ${"%.1f".format(res.map { kotlin.math.abs(it) }.average())}")
        // Groove per section: mean rise per 16th step of the bar, per band.
        fun rise(arr: FloatArray, ms: Double): Float {
            val f = (ms * hz / 1000.0).toInt()
            var best = 0f
            for (d in -1..1) { val i = f + d; if (i in 1 until arr.size) best = maxOf(best, arr[i] - arr[i - 1]) }
            return best
        }
        val sections = listOf("intro" to (0..8), "build1" to (9..15), "dropA" to (16..23), "dropA2" to (24..31), "dropA3" to (32..39),
            "break2" to (40..47), "dropB" to (48..55), "dropB2" to (56..63), "break3" to (64..71), "final" to (72..79), "outro" to (80..84), "end" to (85..88))
        for ((name, bars) in sections) {
            println("-- $name bars ${bars.first}..${bars.last}")
            for ((bn, arr) in listOf("low" to shape.low, "mid" to shape.mid, "high" to shape.high)) {
                val prof = FloatArray(16)
                for (bar in bars) for (st in 0 until 16) prof[st] += rise(arr, t0 + P * (bar * 4 + st / 4.0))
                val mx = prof.maxOrNull()!!.coerceAtLeast(1e-6f)
                println("   %-4s %s".format(bn, prof.joinToString(" ") { v -> " .:-=+*#%@"[((v / mx) * 9).toInt().coerceIn(0, 9)].toString() }))
            }
        }
        // Per bar (4 beats from beat 0): mean level per band and onset counts.
        println("bar  start_s   low   mid  high  kicks snares")
        var bar = 0
        var i = 0
        while (i + 4 < beats.size) {
            val a = beats[i]; val b = beats[i + 4]
            fun mean(arr: FloatArray) = (a until b).map { arr[it] }.average()
            val k = (0 until shape.lowHits.size).count { shape.lowHits.frames[it] in a until b }
            val s = (0 until shape.midHits.size).count { shape.midHits.frames[it] in a until b }
            println("%3d  %6.2f  %5.2f %5.2f %5.2f  %3d  %3d %s".format(
                bar, a / hz.toFloat(), mean(shape.low), mean(shape.mid), mean(shape.high), k, s,
                "#".repeat((mean(shape.low) * 30).roundToInt())
            ))
            bar++; i += 4
        }
    }

    private fun readWav(f: File): Pair<Int, FloatArray> {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        b.position(12)
        var rate = 44100
        var channels = 1
        while (b.remaining() >= 8) {
            val id = ByteArray(4).also { b.get(it) }.toString(Charsets.US_ASCII)
            val len = b.int
            if (id == "fmt ") {
                val start = b.position()
                b.short; channels = b.short.toInt(); rate = b.int
                b.position(start + len)
            } else if (id == "data") {
                val n = len / 2 / channels
                val out = FloatArray(n)
                for (i in 0 until n) {
                    var s = 0f
                    for (c in 0 until channels) s += b.short / 32768f
                    out[i] = s / channels
                }
                return rate to out
            } else b.position(b.position() + len + (len and 1))
        }
        error("no data chunk")
    }
}
