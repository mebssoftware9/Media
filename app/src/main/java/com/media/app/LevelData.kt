package com.media.app

import kotlin.math.max
import kotlin.math.min

// ============================================================================
//  LEVEL DATA - a level as it ships: manifest, charts, the song's bands
//
//  The files are the blueprint's: level.json names the song, its world, its
//  sections and beats, and each file with its size and sha256; one chart
//  per difficulty (id, lane 0-3, type, time_ms, duration_ms); bands.bin is
//  the song's low/mid/high energy at 50 Hz, which the arena moves to.
//
//  The same reader takes a level bundled in the app (Level 01) and, later,
//  one downloaded and verified into local storage.
//
//  Pure Kotlin, no Android: the JVM tests read the bundled level with it.
// ============================================================================

/** A small JSON reader: objects, arrays, strings, numbers, true/false/null. */
object Json {
    fun parse(text: String): Any? {
        val p = P(text)
        val v = p.value()
        p.ws()
        require(p.i == text.length) { "trailing text at ${p.i}" }
        return v
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            require(i < s.length) { "unexpected end" }
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("unexpected '$c' at $i")
            }
        }
        private fun word(w: String, v: Any?): Any? {
            require(s.startsWith(w, i)) { "bad literal at $i" }
            i += w.length
            return v
        }
        private fun num(): Double {
            val a = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(a, i).toDouble()
        }
        private fun str(): String {
            i++
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "unterminated string" }
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        private fun arr(): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            ws()
            if (s[i] == ']') { i++; return out }
            while (true) {
                out.add(value())
                ws()
                when (s[i++]) { ',' -> continue; ']' -> return out; else -> error("expected , or ] at ${i - 1}") }
            }
        }
        private fun obj(): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (s[i] == '}') { i++; return out }
            while (true) {
                ws()
                val k = str()
                ws()
                require(s[i++] == ':') { "expected : at ${i - 1}" }
                out[k] = value()
                ws()
                when (s[i++]) { ',' -> continue; '}' -> return out; else -> error("expected , or } at ${i - 1}") }
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun Any?.obj(): Map<String, Any?> = this as Map<String, Any?>
@Suppress("UNCHECKED_CAST")
private fun Any?.arr(): List<Any?> = this as List<Any?>
private fun Map<String, Any?>.num(k: String): Double = (this[k] as? Double) ?: error("$k missing")
private fun Map<String, Any?>.str(k: String): String = (this[k] as? String) ?: error("$k missing")

/** One file of a level, as the manifest names it. */
class LevelFile(val path: String, val sizeBytes: Long, val sha256: String) {
    companion object {
        fun of(v: Any?): LevelFile = v.obj().let { LevelFile(it.str("path"), it.num("size_bytes").toLong(), it.str("sha256")) }
    }
}

/** A stretch of the song with one job: opening, build, groove, breather, advanced, finale. */
class Section(val role: String, val startMs: Float, val endMs: Float)

class LevelManifest(
    val songId: String,
    val number: Int,
    val title: String,
    val songTitle: String,
    val artist: String,
    val worldId: String,
    val durationMs: Float,
    val bpm: Float,
    val downbeatIndex: Int,
    val finaleMs: Float,
    val assetVersion: Int,
    val chartVersion: Int,
    val minimumClientVersion: Int,
    val audio: LevelFile,
    val bands: LevelFile,
    val charts: Map<Difficulty, LevelFile>,
    val sections: List<Section>,
    val beatsMs: FloatArray
) {
    val beatMs: Float get() = 60000f / bpm

    /** The section at [ms], or null before the first and after the last. */
    fun sectionAt(ms: Float): Section? = sections.firstOrNull { ms >= it.startMs && ms < it.endMs }

    companion object {
        fun parse(text: String): LevelManifest {
            val o = Json.parse(text).obj()
            val charts = o["charts"].obj()
            return LevelManifest(
                songId = o.str("song_id"),
                number = o.num("level_number").toInt(),
                title = o.str("title"),
                songTitle = o.str("song_title"),
                artist = o.str("artist"),
                worldId = o.str("world_id"),
                durationMs = o.num("duration_ms").toFloat(),
                bpm = o.num("bpm").toFloat(),
                downbeatIndex = o.num("downbeat_index").toInt(),
                finaleMs = o.num("finale_ms").toFloat(),
                assetVersion = o.num("asset_version").toInt(),
                chartVersion = o.num("chart_version").toInt(),
                minimumClientVersion = o.num("minimum_client_version").toInt(),
                audio = LevelFile.of(o["audio"]),
                bands = LevelFile.of(o["bands"]),
                charts = Difficulty.entries.filter { charts.containsKey(it.name.lowercase()) }
                    .associateWith { LevelFile.of(charts[it.name.lowercase()]) },
                sections = o["sections"].arr().map { s ->
                    val m = s.obj()
                    Section(m.str("role"), m.num("start_ms").toFloat(), m.num("end_ms").toFloat())
                },
                beatsMs = o["beats_ms"].arr().map { (it as Double).toFloat() }.toFloatArray()
            )
        }
    }
}

object ChartFile {
    /** A chart file, played over [level]'s beats. Notes come out in time order, then by lane. */
    fun parse(text: String, level: LevelManifest): Chart {
        val o = Json.parse(text).obj()
        val notes = o["notes"].arr().map { v ->
            val n = v.obj()
            val t = n.num("time_ms").toFloat()
            val lane = n.num("lane").toInt()
            require(lane in 0..3) { "lane $lane" }
            val hold = n["type"] == "hold"
            val len = if (hold) n.num("duration_ms").toFloat() else 0f
            val voice = when ((n["sound"] as? String)?.firstOrNull()) {
                'h' -> Voice.HAT
                'm', 'r' -> Voice.SNARE
                else -> Voice.KICK
            }
            Note(t, lane, voice, 1f, t + len)
        }.sortedWith(compareBy<Note>({ it.timeMs }, { it.lane }))
        return Chart(notes, level.beatsMs, level.beatMs, level.durationMs, level.downbeatIndex)
    }
}

/** The song's energy in three bands, 0..1, at [hz] frames a second. */
class Bands(val hz: Int, private val data: ByteArray, val frames: Int) {

    fun low(ms: Float) = at(0, ms)
    fun mid(ms: Float) = at(1, ms)
    fun high(ms: Float) = at(2, ms)

    private fun at(band: Int, ms: Float): Float {
        if (frames == 0) return 0f
        val f = (ms * hz / 1000f).coerceIn(0f, (frames - 1).toFloat())
        val i = f.toInt()
        val j = min(frames - 1, i + 1)
        val a = (data[i * 3 + band].toInt() and 0xFF) / 255f
        val b = (data[j * 3 + band].toInt() and 0xFF) / 255f
        return a + (b - a) * (f - i)
    }

    /** The loudest a band gets around [ms], over [spanMs] either side: for a slow-moving level. */
    fun peak(band: Int, ms: Float, spanMs: Float): Float {
        var best = 0f
        var t = ms - spanMs
        while (t <= ms + spanMs) { best = max(best, at(band, t)); t += 1000f / hz }
        return best
    }

    companion object {
        val EMPTY = Bands(50, ByteArray(0), 0)

        fun parse(b: ByteArray): Bands {
            require(b.size >= 12 && String(b, 0, 4, Charsets.US_ASCII) == "VIAB") { "not a bands file" }
            fun int(at: Int) = (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
                ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)
            val hz = int(4)
            val n = int(8)
            require(b.size >= 12 + n * 3) { "short bands file" }
            return Bands(hz, b.copyOfRange(12, 12 + n * 3), n)
        }
    }
}
