package com.media.app

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
//  LEVEL MAKER - a campaign level's charts, authored from its master
//
//  The chart tool the blueprint asks for (section 7), as a JVM tool: given
//  the level's mastered audio (decoded to a mono WAV by ffmpeg from the very
//  MP3 the app ships, so both share one timeline), it
//
//   1. hears the song at 1 ms: kick (30-140 Hz), mid (300 Hz-3 kHz) and hat
//      (5 kHz+) envelopes and their attacks;
//   2. finds the beat: a tempo from the whole song, then every beat pulled
//      to the kick it lands on (a generated master drifts by tens of ms);
//   3. reads the song's sections from each bar's energy (kick in or out,
//      highs rising) and gives each a role from the blueprint's pacing:
//      opening, build, groove, breather, advanced, finale;
//   4. writes notes for Easy, Normal and Hard from what each section plays,
//      every note snapped to the attack of the sound it stands for;
//   5. writes the level's files: chart-<difficulty>.json in the blueprint's
//      format, bands.bin (the world's three bands at 50 Hz), level.json (the
//      manifest: beats, sections, files with size and SHA-256).
//
//  Two thumbs: lanes 1-2 are the left thumb, 3-4 the right. A double is one
//  note per thumb; while one thumb holds, the other plays.
//
//   LEVEL_WAV=mono.wav LEVEL_MP3=level.mp3 LEVEL_OUT=app/src/main/assets/levels/level-01 \
//     ./gradlew :worlds-preview:test --tests '*LevelMaker*'
//
//  Level 01 is the default. Another level says what it is and how its song
//  is made (see Meta): LEVEL_NUMBER, LEVEL_TITLE, LEVEL_SONG, LEVEL_ARTIST,
//  LEVEL_WORLD, LEVEL_AUDIO (the file name it ships as), and when the song
//  needs it LEVEL_GRID=track, LEVEL_HIT=click, LEVEL_BPM, LEVEL_DOWNBEAT,
//  LEVEL_LAST_BAR.
// ============================================================================

class LevelMaker {

    @Test
    fun make() {
        val wav = System.getenv("LEVEL_WAV")
        val mp3 = System.getenv("LEVEL_MP3")
        val out = System.getenv("LEVEL_OUT")
        assumeTrue("set LEVEL_WAV, LEVEL_MP3 and LEVEL_OUT", wav != null && mp3 != null && out != null)
        val dir = File(out!!).apply { mkdirs() }
        val meta = Meta()
        val (rate, pcm) = readWav(File(wav!!))
        val song = Heard(rate, pcm)
        val grid = Grid(song, meta)
        val plan = Plan(song, grid, System.getenv("LEVEL_PLAN"), meta.lastBar)
        plan.print()
        val kick = if (meta.hit == "click") song.click else song.low
        val charts = Difficulty.entries.associateWith { Author(song, kick, grid, plan, it).notes() }
        for ((d, notes) in charts) {
            val nps = notes.size / ((notes.last().time - notes.first().time) / 1000f)
            println("${d.label}: ${notes.size} notes (${notes.count { it.len > 0 }} holds, ${doubles(notes)} doubles), %.2f/s, first %.0f ms, last %.0f ms".format(nps, notes.first().time, notes.last().time))
        }
        // Files.
        File(mp3!!).copyTo(File(dir, meta.audio), overwrite = true)
        writeBands(song, File(dir, "bands.bin"))
        for ((d, notes) in charts) File(dir, "chart-${d.name.lowercase()}.json").writeText(chartJson(meta, d, grid, notes))
        File(dir, "level.json").writeText(levelJson(meta, dir, song, grid, plan, charts))
        println("wrote ${dir.listFiles()!!.joinToString { it.name + " " + it.length() }}")
    }

    private fun doubles(notes: List<N>) = notes.zipWithNext().count { (a, b) -> abs(a.time - b.time) < 1f }

    /** What the level is, and how its song is made: Level 01's unless the environment says otherwise. */
    class Meta {
        private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }
        val number = env("LEVEL_NUMBER")?.toInt() ?: 1
        val id = "level_%02d".format(number)
        val title = env("LEVEL_TITLE") ?: "Deep Impact"
        val song = env("LEVEL_SONG") ?: "Hypnotic Dark Beat"
        val artist = env("LEVEL_ARTIST") ?: "secretsafe_cc"
        val world = env("LEVEL_WORLD") ?: "deep-impact"
        val audio = env("LEVEL_AUDIO") ?: "deep-impact.mp3"
        /**
         * How the beat is found. "kick": one tempo for the whole song, each
         * beat pulled to its kick (Level 01, whose kick is punchy and steady).
         * "track": followed beat by beat, for a song whose tempo wanders more
         * than a kick's width (a generated master joined from several takes).
         */
        val grid = env("LEVEL_GRID") ?: "kick"
        /**
         * The sound a beat note is put on. "low": the kick's attack (Level 01).
         * "click": the sharp attack on the beat, mids and highs together, for
         * a song whose low end swells in slowly after it.
         */
        val hit = env("LEVEL_HIT") ?: "low"
        /** A tempo to look near (within 4%), when the song is outside 107-150 BPM. */
        val bpm = env("LEVEL_BPM")?.toDouble()
        /** The beat the first bar starts on, when the song has a pickup bar. */
        val downbeat = env("LEVEL_DOWNBEAT")?.toInt()
        /**
         * The bar the final hit is in, when the song plays on after its music
         * is done (Level 11's bass-only outro): the level ends there.
         */
        val lastBar = env("LEVEL_LAST_BAR")?.toInt()
    }

    // ------------------------------------------------------------ hear --

    /** The song at 1 ms: per band an envelope and its attacks (rises). */
    class Heard(val rate: Int, pcm: FloatArray) {
        val ms = (pcm.size.toLong() * 1000 / rate).toInt()
        val low = Band.filtered(pcm, rate, 30f, 140f)
        val mid = Band.filtered(pcm, rate, 300f, 3000f)
        val high = Band.filtered(pcm, rate, 5000f, 0f)
        /** The sharp attack on a beat: mids and highs together, each at its own scale. */
        val click = Band.mix(mid, high)
        val bands50: Triple<FloatArray, FloatArray, FloatArray>

        init {
            val meter = BandMeter(rate, SoundShape.HZ)
            for (x in pcm) meter.push(x)
            val s = meter.shape()!!
            bands50 = Triple(s.low, s.mid, s.high)
        }
    }

    class Band(val env: FloatArray, val rise: FloatArray) {
        /** A strong attack: the 90th percentile of local maxima. */
        val strong: Float

        init {
            val n = rise.size
            val peaks = ArrayList<Float>()
            for (i in 1 until n - 1) if (rise[i] > 0f && rise[i] >= rise[i - 1] && rise[i] > rise[i + 1]) peaks.add(rise[i])
            peaks.sort()
            strong = if (peaks.isEmpty()) 1f else peaks[(peaks.size * 0.9).toInt().coerceAtMost(peaks.lastIndex)]
        }

        /** The strongest attack within [radius] ms of [t]: its time and strength relative to [strong]. */
        fun attackNear(t: Double, radius: Int): Pair<Int, Float> {
            val c = t.roundToInt()
            var best = c; var bv = 0f
            for (i in max(1, c - radius)..min(rise.size - 1, c + radius)) if (rise[i] > bv) { bv = rise[i]; best = i }
            return best to bv / strong
        }

        fun meanEnv(a: Double, b: Double): Float {
            var s = 0.0; var c = 0
            for (i in max(0, a.toInt()) until min(env.size, b.toInt())) { s += env[i]; c++ }
            return if (c == 0) 0f else (s / c).toFloat()
        }

        companion object {
            /** [lo]..[hi] Hz of [pcm] (0 for no edge), heard at 1 ms. */
            fun filtered(pcm: FloatArray, rate: Int, lo: Float, hi: Float): Band {
                var y = pcm.copyOf()
                if (lo > 0f) repeat(2) { y = biquad(y, rate, lo, high = true) }
                if (hi > 0f) repeat(2) { y = biquad(y, rate, hi, high = false) }
                // Millisecond i is samples i*rate/1000 up to (i+1)*rate/1000: exact at any rate
                // (44.1 kHz has 44.1 samples a ms; a fixed 44 ran every time 0.23% late).
                val n = (y.size.toLong() * 1000 / rate).toInt()
                val e = FloatArray(n)
                for (i in 0 until n) {
                    val a = (i.toLong() * rate / 1000).toInt()
                    val z = ((i + 1).toLong() * rate / 1000).toInt()
                    var s = 0.0
                    for (j in a until z) { val v = y[j]; s += v * v }
                    e[i] = sqrt(s / (z - a)).toFloat()
                }
                // 5 ms smoothing, then the attack: the rise, never the fall.
                val env = FloatArray(n)
                for (i in 0 until n) {
                    var s = 0f; var c = 0
                    for (j in -2..2) { val k = i + j; if (k in 0 until n) { s += e[k]; c++ } }
                    env[i] = s / c
                }
                val rise = FloatArray(n)
                for (i in 1 until n) rise[i] = max(0f, env[i] - env[i - 1]) * 1000f
                return Band(env, rise)
            }

            /** [a] and [b] heard as one, each scaled by its own strong attack. */
            fun mix(a: Band, b: Band): Band {
                val n = min(a.rise.size, b.rise.size)
                return Band(
                    FloatArray(n) { a.env[it] / a.strong + b.env[it] / b.strong },
                    FloatArray(n) { a.rise[it] / a.strong + b.rise[it] / b.strong }
                )
            }
        }
    }

    // ------------------------------------------------------------ beat --

    /** Every beat's time in ms, following the song; [down] is the first downbeat's index. */
    class Grid(song: Heard, meta: Meta = Meta()) {
        val beats: DoubleArray
        val period: Double
        val down: Int

        init {
            if (meta.grid == "track") {
                val t = tracked(song, meta)
                beats = t.first; period = t.second
                down = meta.downbeat ?: downbeat(song, beats)
                println("grid: tracked, %.3f ms = %.3f BPM on average, %d beats from %.0f ms, beat to beat %.0f-%.0f ms, first bar at beat %d".format(
                    period, 60000 / period, beats.size, beats.first(), (1 until beats.size).minOf { beats[it] - beats[it - 1] },
                    (1 until beats.size).maxOf { beats[it] - beats[it - 1] }, down))
            } else {
                val o = song.low.rise
                val top = o.maxOrNull()!!.coerceAtLeast(1e-9f)
                // Tempo and phase: fold the kick attacks by period, 1 ms bins.
                var bestS = -1.0; var bestP = 500.0; var bestPh = 0
                fun tryPeriod(p: Double) {
                    val bins = DoubleArray(p.toInt() + 2)
                    for (i in o.indices) if (o[i] > 0f) bins[(i % p).toInt()] += (o[i] / top).toDouble()
                    for (i in bins.indices) {
                        val s = bins[i] + bins[(i + 1) % bins.size] + bins[(i - 1 + bins.size) % bins.size]
                        if (s > bestS) { bestS = s; bestP = p; bestPh = i }
                    }
                }
                // 107 to 150 BPM (or within 4% of LEVEL_BPM), coarse, then to a hundredth of a ms around the best.
                val (lo, hi) = meta.bpm?.let { 60000.0 / (it * 1.04) to 60000.0 / (it * 0.96) } ?: (400.0 to 560.0)
                var p = lo
                while (p <= hi) { tryPeriod(p); p += 0.5 }
                val coarse = bestP
                p = coarse - 1.0
                while (p <= coarse + 1.0) { tryPeriod(p); p += 0.01 }
                period = bestP
                // Each beat pulled to the kick it lands on, when there is one.
                val n = ((song.ms - bestPh) / period).toInt() + 1
                val seen = DoubleArray(n) { Double.NaN }
                for (k in 0 until n) {
                    val t = bestPh + k * period
                    val (at, s) = song.low.attackNear(t, 45)
                    if (s >= 0.35f) seen[k] = at.toDouble()
                }
                // Smoothed: a local line through the seen beats within 8 either side.
                beats = DoubleArray(n) { k ->
                    var sw = 0.0; var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
                    for (j in max(0, k - 8)..min(n - 1, k + 8)) {
                        val y = seen[j]; if (y.isNaN()) continue
                        val x = (j - k).toDouble()
                        val r = y - (bestPh + j * period)
                        val w = 1.0 / (1.0 + abs(x) / 4.0)
                        sw += w; sx += w * x; sy += w * r; sxx += w * x * x; sxy += w * x * r
                    }
                    val base = bestPh + k * period
                    if (sw < 2.5) base else {
                        val den = sw * sxx - sx * sx
                        val intercept = if (abs(den) < 1e-9) sy / sw else (sy * sxx - sx * sxy) / den
                        base + intercept.coerceIn(-45.0, 45.0)
                    }
                }
                // The downbeat: the beat of the bar where the kick lands hardest.
                val byPhase = DoubleArray(4)
                for (k in beats.indices) byPhase[k % 4] += song.low.attackNear(beats[k], 30).second
                down = meta.downbeat ?: byPhase.indices.maxByOrNull { byPhase[it] }!!
                val off = beats.indices.filter { !seen[it].isNaN() }.map { seen[it] - beats[it] }
                println("grid: %.3f ms = %.3f BPM, phase %d ms, %d beats, %d on a kick, |kick - beat| mean %.1f ms, downbeat phase %d".format(
                    period, 60000 / period, bestPh, n, off.size, off.map { abs(it) }.average(), down))
            }
        }

        private companion object {
            /**
             * The beat followed through the song: the tempo from the whole of
             * it, then the chain of beats that lands on the most attacks while
             * each gap stays near that tempo (dynamic programming over 1 ms,
             * gaps within 12% and dearer the further they stray).
             */
            fun tracked(song: Heard, meta: Meta): Pair<DoubleArray, Double> {
                val n = song.low.rise.size
                val on = FloatArray(n) {
                    min(3f, song.low.rise[it] / song.low.strong + 0.5f * song.mid.rise[it] / song.mid.strong + 0.25f * song.high.rise[it] / song.high.strong)
                }
                // Tempo: fold the attacks by period, 1 ms bins, peak against the mean.
                fun fold(p: Double): Double {
                    val bins = DoubleArray(p.toInt() + 2)
                    for (i in 0 until n) if (on[i] > 0f) bins[(i % p).toInt()] += on[i].toDouble()
                    val mean = bins.average()
                    var best = 0.0
                    for (i in bins.indices) best = max(best, bins[i] + bins[(i + 1) % bins.size] + bins[(i - 1 + bins.size) % bins.size])
                    return best / (mean + 1e-9)
                }
                val (lo, hi) = meta.bpm?.let { 60000.0 / (it * 1.04) to 60000.0 / (it * 0.96) } ?: (400.0 to 560.0)
                var bestP = lo; var bestS = -1.0
                var p = lo
                while (p <= hi) { val s = fold(p); if (s > bestS) { bestS = s; bestP = p }; p += 0.5 }
                val coarse = bestP
                p = coarse - 1.0
                while (p <= coarse + 1.0) { val s = fold(p); if (s > bestS) { bestS = s; bestP = p }; p += 0.01 }
                // The chain.
                val shortest = (bestP * 0.88).toInt(); val longest = (bestP * 1.12).toInt()
                val pen = DoubleArray(longest - shortest + 1) { val r = ln((shortest + it) / bestP); -400.0 * r * r }
                val score = DoubleArray(n) { on[it].toDouble() }
                val back = IntArray(n) { -1 }
                for (t in longest until n) {
                    var bv = Double.NEGATIVE_INFINITY; var bt = -1
                    for (j in pen.indices) { val v = score[t - shortest - j] + pen[j]; if (v > bv) { bv = v; bt = t - shortest - j } }
                    if (bv > 0) { score[t] = on[t] + bv; back[t] = bt }
                }
                var t = n - longest
                for (i in n - longest until n) if (score[i] > score[t]) t = i
                val chain = ArrayList<Int>()
                while (t >= 0) { chain.add(t); t = back[t] }
                chain.reverse()
                val beats = DoubleArray(chain.size) { chain[it].toDouble() }
                return beats to (beats.last() - beats.first()) / (beats.size - 1)
            }

            /** The beat of the bar where the low end is heaviest just after. */
            fun downbeat(song: Heard, beats: DoubleArray): Int {
                val byPhase = DoubleArray(4)
                for (k in 0 until beats.size - 1) byPhase[k % 4] += song.low.meanEnv(beats[k], beats[k] + 200).toDouble()
                return byPhase.indices.maxByOrNull { byPhase[it] }!!
            }
        }

        val bpm: Double get() = 60000.0 / period

        /** The time of 16th [step] of bar [bar] (bar 0 starts at beat [down]). */
        fun at(bar: Int, step: Int): Double {
            val k = down + bar * 4 + step / 4
            val frac = (step % 4) / 4.0
            return when {
                k < 0 -> beats[0] + (k * period) + frac * period
                k + 1 < beats.size -> beats[k] + (beats[k + 1] - beats[k]) * frac
                else -> beats.last() + (k - beats.lastIndex + frac) * period
            }
        }

        val bars: Int get() = (beats.size - down) / 4
    }

    // ------------------------------------------------------------ plan --

    enum class Role { INTRO, OPENING, BUILD, GROOVE, BREATHER, ADVANCED, FINALE, END }

    class Section(val role: Role, val from: Int, val until: Int)

    /**
     * The song's sections. An authored plan (LEVEL_PLAN, "role:from-to,...",
     * bars counted from the first downbeat) when the level has one; otherwise
     * read from each bar's kick and highs.
     */
    class Plan(song: Heard, val grid: Grid, authored: String? = null, endBar: Int? = null) {
        val kick = FloatArray(grid.bars)
        val hats = FloatArray(grid.bars)
        val sections = ArrayList<Section>()
        val lastBar: Int

        init {
            val kickRef = (0 until grid.bars).map { song.low.meanEnv(grid.at(it, 0), grid.at(it, 16)) }.sorted()
            val kr = kickRef[(kickRef.size * 0.8).toInt()]
            val hatRef = (0 until grid.bars).map { song.high.meanEnv(grid.at(it, 0), grid.at(it, 16)) }.sorted()
            val hr = hatRef[(hatRef.size * 0.8).toInt()]
            for (b in 0 until grid.bars) {
                kick[b] = song.low.meanEnv(grid.at(b, 0), grid.at(b, 16)) / kr
                hats[b] = song.high.meanEnv(grid.at(b, 0), grid.at(b, 16)) / hr
            }
            // The last bar anything plays in.
            var lb = grid.bars - 1
            while (lb > 0 && kick[lb] < 0.08f && hats[lb] < 0.08f) lb--
            lastBar = endBar?.coerceAtMost(lb) ?: lb
            if (authored != null) {
                for (part in authored.split(',')) {
                    val (role, range) = part.trim().split(':')
                    val (a, z) = range.split('-').map { it.trim().toInt() }
                    sections.add(Section(Role.valueOf(role.trim().uppercase()), a, z + 1))
                }
            }
            // Runs of 8 bars (the song is built in 8s), each "in" (full kick) or "out".
            val full = BooleanArray(grid.bars) { kick[it] >= 0.6f }
            val runs = ArrayList<Pair<Int, Int>>()
            var b = 0
            while (b <= lastBar) {
                // A run ends where kick in/out flips for good (two bars running).
                var e = b + 1
                while (e <= lastBar && !(full[e] != full[b] && (e + 1 > lastBar || full[e + 1] != full[b]))) e++
                runs.add(b to e); b = e
            }
            if (sections.isEmpty()) {
                val loudest = runs.filter { full[it.first] }.maxByOrNull { r -> (r.first until r.second).map { kick[it] + hats[it] }.average() }
                for ((i, r) in runs.withIndex()) {
                    val isFull = full[r.first]
                    val role = when {
                        i == 0 -> Role.OPENING
                        r == runs.last() || r.first >= lastBar - 8 -> Role.FINALE
                        r == loudest -> Role.ADVANCED
                        !isFull && runs.getOrNull(i + 1)?.let { full[it.first] } == true && i <= 2 -> Role.BUILD
                        !isFull -> Role.BREATHER
                        else -> Role.GROOVE
                    }
                    sections.add(Section(role, r.first, r.second))
                }
            }
        }

        fun roleOf(bar: Int): Section? = sections.firstOrNull { bar in it.from until it.until }

        fun print() {
            for (s in sections) println("  %-8s bars %3d-%3d  %6.1f-%6.1f s  kick %.2f hats %.2f".format(
                s.role, s.from, s.until - 1, grid.at(s.from, 0) / 1000, grid.at(s.until, 0) / 1000,
                (s.from until s.until).map { kick[it] }.average(), (s.from until s.until).map { hats[it] }.average()))
        }
    }

    // ---------------------------------------------------------- author --

    /** A note being written: [len] > 0 for a hold, in ms. */
    class N(var time: Double, val lane: Int, val len: Double = 0.0, val sound: Char)

    class Author(val song: Heard, val kick: Band, val grid: Grid, val plan: Plan, val d: Difficulty) {
        private val notes = ArrayList<N>()
        /** Until when each thumb is holding. */
        private val busyUntil = DoubleArray(2)
        /** Kick lanes by beat of the bar: alternate thumbs, outer and inner; mirrored every other phrase. */
        private val beatLanes = arrayOf(intArrayOf(1, 2, 0, 3), intArrayOf(2, 1, 3, 0))
        /**
         * Hard on a song so quick the orb crosses one column an eighth (over ~135 BPM): the
         * beats walk the columns and each eighth steps towards the next beat, a sweep the
         * path can follow. Kick lanes as above would leave it weaving in the middle two.
         */
        private val walkLanes = arrayOf(intArrayOf(0, 2, 3, 1), intArrayOf(3, 1, 0, 2))

        fun notes(): List<N> {
            for (s in plan.sections) for (bar in s.from until s.until) write(s, bar)
            finale()
            val sorted = notes.sortedWith(compareBy<N>({ it.time }, { it.lane }))
            return spaced(sorted)
        }

        private fun hand(lane: Int) = if (lane < 2) 0 else 1

        /** The sound at [step] of [bar], snapped: its attack time if it is there. */
        private fun hit(bar: Int, step: Int, band: Band, need: Float): Double? {
            val t = grid.at(bar, step)
            val (at, s) = band.attackNear(t, 28)
            return if (s >= need) at.toDouble() else null
        }

        private fun add(t: Double, lane: Int, sound: Char, len: Double = 0.0) {
            val h = hand(lane)
            if (t < busyUntil[h] + 60) {
                // That thumb is holding: give it to the other, if free.
                val other = if (h == 0) lane + 2 else lane - 2
                if (t < busyUntil[1 - h] + 60) return
                if (notes.any { it.lane == other && abs(it.time - t) < 150 }) return
                notes.add(N(t, other, len, sound)); if (len > 0) busyUntil[1 - h] = t + len
                return
            }
            if (notes.any { it.lane == lane && abs(it.time - t) < 150 }) return
            notes.add(N(t, lane, len, sound)); if (len > 0) busyUntil[h] = t + len
        }

        private fun double(t: Double, phrase: Int, sound: Char) {
            val pair = if (phrase % 2 == 0) intArrayOf(0, 3) else intArrayOf(1, 2)
            if (t < busyUntil[0] + 60 || t < busyUntil[1] + 60) { add(t, pair[0], sound); return }
            for (l in pair) if (notes.none { it.lane == l && abs(it.time - t) < 150 }) notes.add(N(t, l, 0.0, sound))
        }

        private fun write(s: Section, bar: Int) {
            val pb = bar - s.from                  // bar within the section
            val phrase = bar / 8
            val beatLen = grid.at(bar, 4) - grid.at(bar, 0)
            val walk = d == Difficulty.HARD && beatLen / 2 * HopPath.columnsPerSecond(d) / 1000 < 2
            val lanes = (if (walk) walkLanes else beatLanes)[phrase % 2]
            val kickNeed = 0.3f
            val midNeed = 0.35f
            val hatNeed = 0.4f
            fun kickOn(beat: Int, alsoGrid: Boolean = false) {
                val t = hit(bar, beat * 4, kick, kickNeed) ?: (if (alsoGrid) grid.at(bar, beat * 4) else null) ?: return
                add(t, lanes[beat], 'k')
            }
            fun offbeat(step: Int) {
                val t = hit(bar, step, song.mid, midNeed) ?: hit(bar, step, song.high, hatNeed) ?: return
                val before = lanes[step / 4]
                val lane = if (walk) {
                    // One column towards the next beat.
                    val next = if (step / 4 < 3) lanes[step / 4 + 1] else walkLanes[((bar + 1) / 8) % 2][0]
                    before + (next - before).sign
                } else {
                    // The thumb that did not play the beat before.
                    if (hand(before) == 0) (if (before == 0) 3 else 2) else (if (before == 3) 0 else 1)
                }
                add(t, lane, 'm')
            }
            fun hold(beat: Int, beats: Double, lane: Int) {
                val t = hit(bar, beat * 4, kick, 0.2f) ?: hit(bar, beat * 4, song.mid, 0.2f) ?: grid.at(bar, beat * 4)
                add(t, lane, 'h', beats * beatLen - beatLen * 0.25)
            }
            when (s.role) {
                Role.INTRO, Role.END -> {}
                Role.OPENING -> {
                    // The stage lights for two bars; then one sound at a time.
                    if (pb < 2) return
                    when (d) {
                        Difficulty.EASY -> { kickOn(0, true); if (pb >= 5) kickOn(2) }
                        Difficulty.NORMAL -> { kickOn(0, true); kickOn(2); if (pb >= 5) { kickOn(1); kickOn(3) } }
                        Difficulty.HARD -> { for (b in 0 until 4) kickOn(b, b == 0); if (pb >= 5) { offbeat(6); offbeat(14) } }
                    }
                }
                Role.BUILD -> {
                    // No kick: long sounds become holds; the riser speeds the notes up into the drop.
                    val left = s.until - bar
                    val holdLane = if (pb % 2 == 0) 0 else 3
                    when (d) {
                        Difficulty.EASY -> if (left > 2) { if (pb % 2 == 0) hold(0, 2.0, holdLane) else kickOn(0, true) }
                            else for (b in 0 until 4 step 2) add(grid.at(bar, b * 4), lanes[b], 'r')
                        Difficulty.NORMAL -> if (left > 2) { hold(0, 1.75, holdLane); offbeat(10); offbeat(14) }
                            else for (st in 0 until 16 step (if (left == 1) 2 else 4)) add(grid.at(bar, st), lanes[(st / 2) % 4], 'r')
                        Difficulty.HARD -> if (left > 2) { hold(0, 1.5, holdLane); for (st in intArrayOf(6, 8, 10, 12, 14)) offbeat(st) }
                            else for (st in 0 until 16 step (if (left == 1) 1 else 2)) add(grid.at(bar, st), lanes[(st / 2) % 4] , 'r')
                    }
                }
                Role.GROOVE, Role.ADVANCED -> {
                    val adv = s.role == Role.ADVANCED
                    val phraseStart = pb % 4 == 0
                    if (phraseStart && d != Difficulty.EASY) double(grid.at(bar, 0).let { hit(bar, 0, kick, kickNeed) ?: it }, phrase, 'k')
                    when (d) {
                        Difficulty.EASY -> {
                            if (phraseStart) double(hit(bar, 0, kick, kickNeed) ?: grid.at(bar, 0), phrase, 'k') else kickOn(0, true)
                            kickOn(2); if (adv) { kickOn(1); kickOn(3) }
                        }
                        Difficulty.NORMAL -> {
                            for (b in 0 until 4) if (!(phraseStart && b == 0)) kickOn(b)
                            // The offbeats join every other bar, every bar in the advanced section.
                            if (adv || pb % 2 == 1) { offbeat(6); offbeat(14) }
                            if (adv && pb % 4 == 3) { offbeat(2); offbeat(10) }
                            // An 8-bar phrase ends on a hold.
                            if (pb % 8 == 7 && !adv) hold(2, 2.0, if (phrase % 2 == 0) 3 else 0)
                        }
                        Difficulty.HARD -> {
                            for (b in 0 until 4) if (!(phraseStart && b == 0)) kickOn(b)
                            for (st in intArrayOf(2, 6, 10, 14)) offbeat(st)
                            if (adv && pb % 2 == 1) for (st in intArrayOf(3, 7, 11, 15)) offbeat(st)
                        }
                    }
                }
                Role.BREATHER -> {
                    // A breath: holds over the long sounds, a tap on each kick that comes.
                    when (d) {
                        Difficulty.EASY -> if (pb % 2 == 0) hold(0, 3.0, if (pb % 4 == 0) 1 else 2)
                        Difficulty.NORMAL -> { if (pb % 2 == 0) hold(0, 2.5, if (pb % 4 == 0) 0 else 3) else kickOn(0, true); kickOn(2); offbeat(14) }
                        Difficulty.HARD -> { hold(0, 1.5, if (pb % 2 == 0) 0 else 3); kickOn(2); offbeat(6); offbeat(10); offbeat(14) }
                    }
                    val left = s.until - bar
                    // The last bar of a breather winds up into what follows.
                    if (left == 1 && d != Difficulty.EASY) for (st in intArrayOf(8, 10, 12, 14)) add(grid.at(bar, st), lanes[(st / 2) % 4], 'r')
                }
                Role.FINALE -> {
                    if (bar >= plan.lastBar) return
                    when (d) {
                        Difficulty.EASY -> { kickOn(0, true); kickOn(2) }
                        Difficulty.NORMAL -> { if (pb % 2 == 0) double(hit(bar, 0, kick, kickNeed) ?: grid.at(bar, 0), phrase + pb / 2, 'k') else kickOn(0); kickOn(1); kickOn(2); kickOn(3) }
                        Difficulty.HARD -> { double(hit(bar, 0, kick, kickNeed) ?: grid.at(bar, 0), phrase + pb, 'k'); for (b in 1 until 4) kickOn(b); offbeat(6); offbeat(14) }
                    }
                }
            }
        }

        /** The last hit of the song: every thumb at once, then the stage's impact. */
        private fun finale() {
            val last = plan.lastBar
            val t = (0 until 16).mapNotNull { st -> hit(last, st, kick, 0.3f) }.firstOrNull() ?: grid.at(last, 0)
            notes.removeAll { it.time > t - 400 }
            for (l in if (d == Difficulty.EASY) intArrayOf(1, 2) else intArrayOf(0, 3)) notes.add(N(t, l, 0.0, 'f'))
        }

        /** Density: no more than the difficulty allows in any 2 s; a lane never twice inside 120 ms. */
        private fun spaced(sorted: List<N>): List<N> {
            val cap = (d.maxPerSecond * 2f).toInt()
            val out = ArrayList<N>()
            for (n in sorted) {
                if (out.count { n.time - it.time < 2000 } >= cap && n.sound != 'f') continue
                if (out.any { it.lane == n.lane && n.time - max(it.time, it.time + it.len) < 120 }) continue
                // Two notes a hair apart read as a mistake: together is a double, apart is 100 ms or more.
                if (out.any { abs(n.time - it.time) in 1f..100f }) continue
                // Together stays together written to the whole millisecond: else it would be a flam.
                if (out.any { abs(n.time - it.time) < 1f && n.time.roundToInt() != it.time.roundToInt() }) continue
                // Together is one per thumb: a thumb cannot play two lanes at once.
                if (out.any { abs(n.time - it.time) < 1f && (it.lane < 2) == (n.lane < 2) }) continue
                out.add(n)
            }
            return out
        }
    }

    // ----------------------------------------------------------- files --

    private fun chartJson(meta: Meta, d: Difficulty, grid: Grid, notes: List<N>): String {
        val sb = StringBuilder()
        sb.append("{\n  \"song_id\": \"${meta.id}\",\n  \"chart_version\": 1,\n  \"difficulty\": \"${d.name.lowercase()}\",\n")
        sb.append("  \"bpm\": ${"%.3f".format(grid.bpm)},\n  \"notes\": [\n")
        notes.forEachIndexed { i, n ->
            sb.append("    {\"id\": ${i + 1}, \"lane\": ${n.lane}, \"type\": \"${if (n.len > 0) "hold" else "tap"}\", \"time_ms\": ${n.time.roundToInt()}")
            if (n.len > 0) sb.append(", \"duration_ms\": ${n.len.roundToInt()}")
            sb.append(", \"sound\": \"${n.sound}\"}")
            sb.append(if (i < notes.lastIndex) ",\n" else "\n")
        }
        sb.append("  ]\n}\n")
        return sb.toString()
    }

    private fun levelJson(meta: Meta, dir: File, song: Heard, grid: Grid, plan: Plan, charts: Map<Difficulty, List<N>>): String {
        fun file(name: String) = File(dir, name).let { "{\"path\": \"$name\", \"size_bytes\": ${it.length()}, \"sha256\": \"${sha(it)}\"}" }
        val beats = grid.beats.joinToString(", ") { it.roundToInt().toString() }
        val sections = plan.sections.joinToString(",\n    ") {
            "{\"role\": \"${it.role.name.lowercase()}\", \"start_ms\": ${grid.at(it.from, 0).roundToInt()}, \"end_ms\": ${grid.at(it.until, 0).roundToInt()}}"
        }
        val finale = charts.getValue(Difficulty.NORMAL).last().time.roundToInt()
        return """{
  "song_id": "${meta.id}",
  "level_number": ${meta.number},
  "title": "${meta.title}",
  "song_title": "${meta.song}",
  "artist": "${meta.artist}",
  "world_id": "${meta.world}",
  "duration_ms": ${song.ms},
  "bpm": ${"%.3f".format(grid.bpm)},
  "asset_version": 1,
  "chart_version": 1,
  "minimum_client_version": 1,
  "downbeat_index": ${grid.down},
  "finale_ms": $finale,
  "audio": ${file(meta.audio)},
  "bands": ${file("bands.bin")},
  "charts": {
    "easy": ${file("chart-easy.json")},
    "normal": ${file("chart-normal.json")},
    "hard": ${file("chart-hard.json")}
  },
  "sections": [
    $sections
  ],
  "beats_ms": [$beats]
}
"""
    }

    /** "VIAB", rate in Hz, frame count, then low/mid/high as bytes 0..255. */
    private fun writeBands(song: Heard, f: File) {
        val (l, m, h) = song.bands50
        val n = l.size
        val b = ByteBuffer.allocate(12 + n * 3).order(ByteOrder.LITTLE_ENDIAN)
        b.put("VIAB".toByteArray()).putInt(SoundShape.HZ).putInt(n)
        for (i in 0 until n) for (v in floatArrayOf(l[i], m[i], h[i])) b.put((v.coerceIn(0f, 1f) * 255f).roundToInt().toByte())
        f.writeBytes(b.array())
    }

    private fun sha(f: File): String = MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) }

    companion object {
        /** RBJ second-order low- or high-pass, Q 0.707. */
        fun biquad(x: FloatArray, rate: Int, f: Float, high: Boolean): FloatArray {
            val w = 2 * PI * f / rate
            val alpha = sin(w) / (2 * 0.7071)
            val c = cos(w)
            val b0: Double; val b1: Double; val b2: Double
            if (high) { b0 = (1 + c) / 2; b1 = -(1 + c); b2 = (1 + c) / 2 } else { b0 = (1 - c) / 2; b1 = 1 - c; b2 = (1 - c) / 2 }
            val a0 = 1 + alpha; val a1 = -2 * c; val a2 = 1 - alpha
            val y = FloatArray(x.size)
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            for (i in x.indices) {
                val v = (b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
                x2 = x1; x1 = x[i].toDouble(); y2 = y1; y1 = v
                y[i] = v.toFloat()
            }
            return y
        }

        fun readWav(f: File): Pair<Int, FloatArray> {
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
}
