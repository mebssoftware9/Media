package com.media.app

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// ============================================================================
//  SYNTH - Via's own songs, composed on the phone
//
//  So there is always something to play, with no music on the phone and
//  nothing downloaded: each Original is written here as patterns over a
//  chord loop and rendered once to a WAV in the app's files. Drums, bass,
//  pads and plucks are a few oscillators and filters each, the same voices
//  the web prototype built from Web Audio nodes.
//
//  Pure Kotlin, no Android.
// ============================================================================

/** One section's bar: sixteen steps per pattern. 'x' a hit, 'o' a soft one, '.' rest. */
class Part(
    val kick: String = "................",
    val snare: String = "................",
    val hat: String = "................",
    val openHat: String = "................",
    /** 'x' the root, 'X' an octave up, '-' holds the note on. */
    val bass: String = "................",
    /** 0 none, else steps between plucked notes of the arpeggio. */
    val arp: Int = 0,
    val pad: Float = 0.02f,
    /** Snares spread evenly through the bar, rising: a build. */
    val roll: Int = 0,
    val arpUp: Boolean = false
)

class Composition(
    val bpm: Float,
    val chords: Array<IntArray>,
    val roots: IntArray,
    /** The part for each bar, in order. */
    val bars: List<Part>,
    val seed: Int
)

object Synth {
    const val RATE = 44100

    // ------------------------------------------------------------ songs --

    fun composition(o: OriginalSong): Composition = when (o) {
        OriginalSong.FIRST_LIGHT -> firstLight()
        OriginalSong.NIGHT_DRIVE -> nightDrive()
        OriginalSong.EMBER_RUN -> emberRun()
    }

    private fun repeat(part: Part, n: Int) = List(n) { part }

    /** 118 BPM, A minor. The demo the prototype composed: intro, verse, build, drop, break, final. */
    private fun firstLight(): Composition {
        val hats = "x.x.x.x.x.x.x.x."
        val intro = Part(hat = hats, pad = 0.03f)
        val verse = Part(kick = "x...x...x...x...", snare = "....x.......x...", hat = hats, bass = "x...x...x...x...")
        val drop = Part(
            kick = "x...x...x...x...", snare = "....x.......x...", hat = "xxxxxxxxxxxxxxxx",
            openHat = "..x...x...x...x.", bass = "x...xX..x...xX..", arp = 1
        )
        val drop2 = Part(
            kick = "x...x...x.x.x...", snare = "....x.......x...", hat = "xxxxxxxxxxxxxxxx",
            openHat = "..x...x...x...x.", bass = "x...xX..x...xX..", arp = 1, arpUp = true
        )
        val brk = Part(kick = "o...............", arp = 4, pad = 0.03f)
        val bars = ArrayList<Part>()
        bars += repeat(intro, 2)
        bars += repeat(Part(kick = "o.......o.......", hat = hats, pad = 0.03f, bass = "x-------x-------"), 2)
        bars += repeat(verse, 8)
        bars += Part(kick = "x.......x.......", hat = hats, roll = 2, bass = "x...x...x...x...")
        bars += Part(kick = "x.......x.......", hat = hats, roll = 2, bass = "x...x...x...x...")
        bars += Part(kick = "x.......x.......", hat = hats, roll = 8, bass = "x...x...x...x...")
        bars += Part(kick = "x.......x.......", hat = hats, roll = 16, bass = "x...x...x...x...")
        for (i in 0 until 12) bars += if (i % 2 == 1) drop2 else drop
        bars += repeat(brk, 4)
        for (i in 0 until 8) bars += if (i % 4 == 3) Part(
            kick = "x...x...x.x.x...", snare = "....x.......x.xx", hat = "xxxxxxxxxxxxxxxx",
            openHat = "..x...x...x...x.", bass = "x...xX..x...xX..", arp = 1
        ) else if (i % 2 == 1) drop2 else drop
        return Composition(
            118f,
            arrayOf(intArrayOf(57, 60, 64), intArrayOf(53, 57, 60), intArrayOf(55, 60, 64), intArrayOf(55, 59, 62)),
            intArrayOf(45, 41, 48, 43), bars, 7
        )
    }

    /** 100 BPM, D minor. Half-time drums under a long synth line: room for holds. */
    private fun nightDrive(): Composition {
        val intro = Part(hat = "x...x...x...x...", pad = 0.035f, arp = 8)
        val verse = Part(
            kick = "x.........x.....", snare = "........x.......", hat = "x.x.x.x.x.x.x.x.",
            bass = "x-------x---X---", pad = 0.03f
        )
        val chorus = Part(
            kick = "x.........x..x..", snare = "....x.......x...", hat = "x.xxx.x.x.xxx.x.",
            openHat = "......x.......x.", bass = "x-----x-x-----X-", arp = 2, pad = 0.025f
        )
        val chorus2 = Part(
            kick = "x.....x...x..x..", snare = "....x.......x..o", hat = "x.xxx.x.x.xxx.x.",
            openHat = "......x.......x.", bass = "x-----x-x-----X-", arp = 2, pad = 0.025f, arpUp = true
        )
        val bridge = Part(kick = "x...............", snare = "........x.......", pad = 0.04f, bass = "x---------------")
        val bars = ArrayList<Part>()
        bars += repeat(intro, 2)
        bars += repeat(Part(kick = "o...............", hat = "x...x...x...x...", pad = 0.035f, arp = 8, bass = "x---------------"), 2)
        bars += repeat(verse, 8)
        for (i in 0 until 8) bars += if (i % 2 == 1) chorus2 else chorus
        bars += repeat(bridge, 4)
        bars += Part(kick = "x.......x.......", hat = "x.x.x.x.x.x.x.x.", roll = 4, bass = "x-------x-------")
        bars += Part(kick = "x.......x.......", hat = "x.x.x.x.x.x.x.x.", roll = 8, bass = "x-------x-------")
        for (i in 0 until 8) bars += if (i % 2 == 1) chorus2 else chorus
        return Composition(
            100f,
            arrayOf(intArrayOf(50, 53, 57), intArrayOf(46, 50, 53), intArrayOf(53, 57, 60), intArrayOf(48, 52, 55)),
            intArrayOf(38, 34, 41, 36), bars, 19
        )
    }

    /** 140 BPM, E minor. Four on the floor, sixteenth hats: the fast one. */
    private fun emberRun(): Composition {
        val intro = Part(kick = "x...x...x...x...", hat = "..x...x...x...x.", pad = 0.025f)
        val groove = Part(
            kick = "x...x...x...x...", snare = "....x.......x...", hat = "..x...x...x...x.",
            bass = "..x...x...x...x.", pad = 0.02f
        )
        val drive = Part(
            kick = "x...x...x...x...", snare = "....x.......x...", hat = "xxxxxxxxxxxxxxxx",
            openHat = "..x...x...x...x.", bass = "..x...x...x...X.", arp = 2, pad = 0.018f
        )
        val drive2 = Part(
            kick = "x...x...x...x.x.", snare = "....x.......x.x.", hat = "xxxxxxxxxxxxxxxx",
            openHat = "..x...x...x...x.", bass = "..x...x...x...X.", arp = 2, pad = 0.018f, arpUp = true
        )
        val drop = Part(kick = "x...............", pad = 0.035f, arp = 4)
        val bars = ArrayList<Part>()
        bars += repeat(intro, 4)
        bars += repeat(groove, 8)
        bars += Part(kick = "x...x...x...x...", roll = 4, hat = "..x...x...x...x.")
        bars += Part(kick = "x...x...x...x...", roll = 8, hat = "..x...x...x...x.")
        bars += Part(kick = "x...x...x...x...", roll = 16, hat = "..x...x...x...x.")
        bars += Part(kick = "x...x...x...x...", roll = 16, hat = "xxxxxxxxxxxxxxxx")
        for (i in 0 until 12) bars += if (i % 2 == 1) drive2 else drive
        bars += repeat(drop, 4)
        bars += Part(kick = "x...x...x...x...", roll = 8, hat = "..x...x...x...x.")
        bars += Part(kick = "x...x...x...x...", roll = 16, hat = "xxxxxxxxxxxxxxxx")
        for (i in 0 until 12) bars += if (i % 2 == 1) drive2 else drive
        return Composition(
            140f,
            arrayOf(intArrayOf(52, 55, 59), intArrayOf(48, 52, 55), intArrayOf(55, 59, 62), intArrayOf(50, 54, 57)),
            intArrayOf(40, 36, 43, 38), bars, 31
        )
    }

    // ------------------------------------------------------------ render --

    /** The whole song, mono, at [RATE]. */
    fun render(c: Composition): FloatArray {
        val beat = 60.0 / c.bpm
        val step = beat / 4.0
        val barLen = 4 * beat
        val total = ((c.bars.size * barLen + 3.0) * RATE).toInt()
        val out = FloatArray(total)
        val v = Voices(out, c.seed)
        for ((bi, part) in c.bars.withIndex()) {
            val t0 = bi * barLen
            val ch = c.chords[bi % c.chords.size]
            val root = c.roots[bi % c.roots.size]
            if (part.pad > 0f) v.pad(t0, ch, barLen, part.pad)
            for (s in 0 until 16) {
                val t = t0 + s * step
                hitOf(part.kick[s])?.let { v.kick(t, it) }
                hitOf(part.snare[s])?.let { v.snare(t, 0.55f * it) }
                hitOf(part.hat[s])?.let { v.hat(t, (if (s % 2 == 1) 0.12f else 0.08f) * it, false) }
                hitOf(part.openHat[s])?.let { v.hat(t, 0.1f * it, true) }
                val b = part.bass[s]
                if (b == 'x' || b == 'X') {
                    var len = 1
                    while (s + len < 16 && part.bass[s + len] == '-') len++
                    v.bass(t, root + if (b == 'X') 12 else 0, len * step * 0.9, 0.3f)
                }
            }
            if (part.roll > 0) {
                for (i in 0 until part.roll) {
                    val p = if (part.roll == 2) doubleArrayOf(1.0, 3.0)[i] else i * 4.0 / part.roll
                    v.snare(t0 + p * beat, 0.25f + 0.35f * i / part.roll + 0.1f * min(3, part.roll / 4))
                }
            }
            if (part.arp > 0) {
                val notes = intArrayOf(ch[0] + 12, ch[1] + 12, ch[2] + 12, ch[1] + 12)
                var k = 0
                while (k * part.arp < 16) {
                    val up = part.arpUp && k % 8 >= 4
                    v.pluck(t0 + k * part.arp * step, notes[k % 4] + if (up) 12 else 0, if (part.arp >= 4) 0.05f else 0.04f)
                    k++
                }
            }
        }
        val end = c.bars.size * barLen
        v.pad(end, c.chords[0], 2.2, 0.03f)
        v.kick(end, 0.9f)
        compress(out)
        return out
    }

    private fun hitOf(ch: Char): Float? = when (ch) { 'x' -> 1f; 'o' -> 0.6f; else -> null }

    /** Like Web Audio's compressor at -14 dB, 3.5:1; then up to -1 dBFS. */
    private fun compress(x: FloatArray) {
        val thr = 10.0.pow(-14.0 / 20.0)
        val att = exp(-1.0 / (0.004 * RATE))
        val rel = exp(-1.0 / (0.18 * RATE))
        var env = 0.0
        var peak = 1e-6
        for (i in x.indices) {
            val a = abs(x[i] * 0.7)
            env = if (a > env) att * env + (1 - att) * a else rel * env + (1 - rel) * a
            val g = if (env > thr) (thr * (env / thr).pow(1.0 / 3.5)) / env else 1.0
            val y = x[i] * 0.7 * g
            x[i] = y.toFloat()
            if (abs(y) > peak) peak = abs(y)
        }
        val k = (0.89 / peak).toFloat()
        for (i in x.indices) x[i] *= k
    }

    /** 16-bit mono PCM WAV. */
    fun writeWav(samples: FloatArray, file: File) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".part")
        DataOutputStream(FileOutputStream(tmp).buffered(1 shl 16)).use { o ->
            val dataLen = samples.size * 2
            fun le32(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff); o.write((v shr 16) and 0xff); o.write((v ushr 24) and 0xff) }
            fun le16(v: Int) { o.write(v and 0xff); o.write((v shr 8) and 0xff) }
            o.writeBytes("RIFF"); le32(36 + dataLen); o.writeBytes("WAVE")
            o.writeBytes("fmt "); le32(16); le16(1); le16(1); le32(RATE); le32(RATE * 2); le16(2); le16(16)
            o.writeBytes("data"); le32(dataLen)
            val buf = ByteArrayOutputStream(8192)
            for (i in samples.indices) {
                val s = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt()
                buf.write(s and 0xff); buf.write((s shr 8) and 0xff)
                if (buf.size() >= 8192) { buf.writeTo(o); buf.reset() }
            }
            buf.writeTo(o)
        }
        tmp.renameTo(file)
    }
}

/** The instruments, each rendered straight into [out] at its start time. */
private class Voices(private val out: FloatArray, seed: Int) {
    private val rate = Synth.RATE
    private val noise = FloatArray(rate).also {
        val r = java.util.Random(seed.toLong())
        for (i in it.indices) it[i] = r.nextFloat() * 2f - 1f
    }
    private val rnd = java.util.Random(seed * 31L + 7)

    private fun hz(m: Int) = 440.0 * 2.0.pow((m - 69) / 12.0)

    /** Exponential up from silence over [at], then down over [de], as Web Audio's ramps. */
    private fun env(t: Double, peak: Double, at: Double, de: Double): Double = when {
        t < 0 -> 0.0
        t < at -> 0.0001 * (peak / 0.0001).pow(t / at)
        t < at + de -> peak * (0.0001 / peak).pow((t - at) / de)
        else -> 0.0
    }

    private fun add(start: Double, len: Double, f: (Int, Double) -> Double) {
        val i0 = (start * rate).toInt()
        val n = (len * rate).toInt()
        for (k in 0 until n) {
            val i = i0 + k
            if (i < 0) continue
            if (i >= out.size) break
            out[i] += f(k, k.toDouble() / rate).toFloat()
        }
    }

    fun kick(t: Double, v: Float) {
        var phase = 0.0
        add(t, 0.5) { _, s ->
            val f = 150.0 * (45.0 / 150.0).pow(min(s, 0.11) / 0.11)
            phase += 2 * PI * f / rate
            sin(phase) * env(s, v.toDouble(), 0.003, 0.42)
        }
        val hp = Biquad.highpass(2000.0, 0.7)
        val off = rnd.nextInt(rate / 2)
        add(t, 0.03) { k, s -> hp.run(noise[(off + k) % rate].toDouble()) * env(s, 0.25 * v, 0.001, 0.015) }
    }

    fun snare(t: Double, v: Float) {
        val bp = Biquad.bandpass(1900.0, 0.7)
        val off = rnd.nextInt(rate / 2)
        add(t, 0.25) { k, s -> bp.run(noise[(off + k) % rate].toDouble()) * env(s, v.toDouble(), 0.002, 0.2) }
        var phase = 0.0
        add(t, 0.15) { _, s ->
            val f = 200.0 * (160.0 / 200.0).pow(min(s, 0.08) / 0.08)
            phase += f / rate
            val tri = 4.0 * abs(phase - kotlin.math.floor(phase + 0.5)) - 1.0
            tri * env(s, 0.6 * v, 0.002, 0.1)
        }
    }

    fun hat(t: Double, v: Float, open: Boolean) {
        val hp = Biquad.highpass(7500.0, 0.7)
        val off = rnd.nextInt(rate / 2)
        add(t, if (open) 0.25 else 0.06) { k, s ->
            hp.run(noise[(off + k) % rate].toDouble()) * env(s, v.toDouble(), 0.001, if (open) 0.18 else 0.04)
        }
    }

    fun bass(t: Double, m: Int, l: Double, v: Float) {
        val osc = Saw(hz(m), rnd.nextDouble())
        val lp = Biquad.lowpass(900.0, 4.0)
        add(t, l + 0.02) { k, s ->
            if (k % 16 == 0) lp.setLowpass(900.0 * (180.0 / 900.0).pow(min(s, l * 0.9) / (l * 0.9)), 4.0)
            val g = when {
                s < 0.012 -> 0.0001 * (v / 0.0001).pow(s / 0.012)
                s < l * 0.7 -> v.toDouble()
                s < l -> v * (0.0001 / v).pow((s - l * 0.7) / (l * 0.3))
                else -> 0.0
            }
            lp.run(osc.next()) * g
        }
    }

    fun pad(t: Double, ms: IntArray, l: Double, v: Float) {
        val oscs = ArrayList<Saw>()
        for (m in ms) for (d in intArrayOf(-7, 7)) oscs.add(Saw(hz(m) * 2.0.pow(d / 1200.0), rnd.nextDouble()))
        val lp = Biquad.lowpass(1500.0, 0.7)
        val hold = l - 0.25
        add(t, l + 0.35) { _, s ->
            var x = 0.0
            for (o in oscs) x += o.next()
            val g = when {
                s < 0.35 -> 0.0001 * (v / 0.0001).pow(s / 0.35)
                s < hold -> v.toDouble()
                s < l + 0.3 -> v * (0.0001 / v).pow((s - hold) / (l + 0.3 - hold))
                else -> 0.0
            }
            lp.run(x) * g
        }
    }

    fun pluck(t: Double, m: Int, v: Float) {
        val f = hz(m)
        var phase = 0.0
        val lp = Biquad.lowpass(3200.0, 0.7)
        add(t, 0.3) { k, s ->
            if (k % 16 == 0) lp.setLowpass(3200.0 * (500.0 / 3200.0).pow(min(s, 0.2) / 0.2), 0.7)
            phase += f / rate
            if (phase >= 1.0) phase -= 1.0
            var sq = if (phase < 0.5) 1.0 else -1.0
            val dt = f / rate
            sq += polyBlep(phase, dt)
            sq -= polyBlep((phase + 0.5) % 1.0, dt)
            lp.run(sq) * env(s, v.toDouble(), 0.003, 0.24)
        }
    }
}

/** Band-limited sawtooth (PolyBLEP), so the bass and pads do not alias. */
private class Saw(freq: Double, private var phase: Double) {
    private val dt = freq / Synth.RATE
    fun next(): Double {
        phase += dt
        if (phase >= 1.0) phase -= 1.0
        return 2.0 * phase - 1.0 - polyBlep(phase, dt)
    }
}

private fun polyBlep(t: Double, dt: Double): Double = when {
    t < dt -> { val x = t / dt; x + x - x * x - 1.0 }
    t > 1.0 - dt -> { val x = (t - 1.0) / dt; x * x + x + x + 1.0 }
    else -> 0.0
}

/** The RBJ cookbook biquad. */
private class Biquad {
    private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

    fun run(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }

    private fun set(kind: Int, f: Double, q: Double) {
        val w = 2 * PI * min(f, Synth.RATE * 0.45) / Synth.RATE
        val cs = kotlin.math.cos(w)
        val al = sin(w) / (2 * q)
        val a0: Double
        when (kind) {
            0 -> { b0 = (1 - cs) / 2; b1 = 1 - cs; b2 = (1 - cs) / 2 }
            1 -> { b0 = (1 + cs) / 2; b1 = -(1 + cs); b2 = (1 + cs) / 2 }
            else -> { b0 = al; b1 = 0.0; b2 = -al }
        }
        a0 = 1 + al
        a1 = -2 * cs / a0; a2 = (1 - al) / a0
        b0 /= a0; b1 /= a0; b2 /= a0
    }

    fun setLowpass(f: Double, q: Double) = set(0, f, q)

    companion object {
        fun lowpass(f: Double, q: Double) = Biquad().also { it.set(0, f, q) }
        fun highpass(f: Double, q: Double) = Biquad().also { it.set(1, f, q) }
        fun bandpass(f: Double, q: Double) = Biquad().also { it.set(2, f, q) }
    }
}

/** Via's own songs. [version] changes when a song's notes change, so the old render is replaced. */
enum class OriginalSong(val slug: String, val title: String, val mood: String, val world: WorldKind, val version: Int) {
    FIRST_LIGHT("first-light", "First Light", "Synth pop · 118 BPM", WorldKind.COSMOS, 1),
    NIGHT_DRIVE("night-drive", "Night Drive", "Half-time · 100 BPM", WorldKind.NIGHT_RAIN, 1),
    EMBER_RUN("ember-run", "Ember Run", "Four to the floor · 140 BPM", WorldKind.EMBERS, 1)
}
