package com.media.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

// ============================================================================
//  LEVELS - a song, listened to once, kept
//
//  The first play of a song decodes it and measures its three bands
//  (EnvelopeAnalyzer.kt, a few seconds); that is saved in the app's files,
//  so every play after starts at once. Charts are made from it in a few
//  milliseconds, per difficulty, and kept while the app is open.
// ============================================================================

object Levels {
    private const val TAG = "Via"
    private const val MAGIC = 0x56494131 // "VIA1"
    private val shapes = LruCache<String, SoundShape>(6)
    private val charts = LruCache<String, Chart>(12)
    private val lock = Mutex()

    private fun file(context: Context, song: Song): File {
        val safe = song.key.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(context.filesDir, "shapes/$safe.bin")
    }

    /** Has this song been listened to before? Then it starts at once. */
    fun heard(context: Context, song: Song): Boolean = shapes.get(song.key) != null || file(context, song).exists()

    suspend fun shape(context: Context, song: Song): SoundShape? = lock.withLock {
        shapes.get(song.key)?.let { return@withLock it }
        val f = file(context, song)
        val stored = withContext(Dispatchers.IO) { read(f, song.stamp) }
        val shape = stored ?: run {
            val uri = song.playableUri(context)
            // An Original is heard while it is composed (keep, below): nothing to decode.
            shapes.get(song.key)?.let { return@withLock it }
            val t0 = SystemClock.elapsedRealtime()
            val fresh = EnvelopeAnalyzer.analyze(context, uri, maxDurationMs = 12 * 60 * 1000L) ?: return@withLock null
            Log.i(TAG, "heard ${song.title} in ${SystemClock.elapsedRealtime() - t0} ms")
            withContext(Dispatchers.IO) { runCatching { write(f, song.stamp, fresh) } }
            fresh
        }
        shapes.put(song.key, shape)
        shape
    }

    /**
     * A shape measured somewhere else (an Original, from the samples it was
     * composed from), kept as if it had been heard. Takes no lock: it is
     * called from inside [shape], by way of the Original's file.
     */
    fun keep(context: Context, song: Song, shape: SoundShape) {
        shapes.put(song.key, shape)
        runCatching { write(file(context, song), song.stamp, shape) }
    }

    suspend fun chart(context: Context, song: Song, diff: Difficulty): Chart? {
        val k = song.key + "|" + diff.name
        charts.get(k)?.let { return it }
        val shape = shape(context, song) ?: return null
        val chart = withContext(Dispatchers.Default) {
            ChartMaker.make(shape, shape.low.size * 1000f / SoundShape.HZ, diff)
        }
        if (chart.notes.isEmpty()) return null
        charts.put(k, chart)
        Progress.get(context).noteLevel(song, diff, chart)
        return chart
    }

    private fun read(f: File, stamp: Long): SoundShape? {
        if (!f.exists()) return null
        return runCatching {
            val bytes = f.readBytes()
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (b.int != MAGIC || b.int != EnvelopeAnalyzer.STORED_TAG || b.long != stamp) return null
            val n = b.int
            if (n <= 0 || n > 3 * 60 * 60 * SoundShape.HZ) return null
            val data = FloatArray(n)
            b.asFloatBuffer().get(data)
            SoundShape.fromInterleaved(data)
        }.getOrNull()
    }

    private fun write(f: File, stamp: Long, shape: SoundShape) {
        f.parentFile?.mkdirs()
        val data = shape.interleaved()
        val b = ByteBuffer.allocate(20 + data.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(MAGIC).putInt(EnvelopeAnalyzer.STORED_TAG).putLong(stamp).putInt(data.size)
        b.asFloatBuffer().put(data)
        val tmp = File(f.path + ".part")
        tmp.writeBytes(b.array())
        tmp.renameTo(f)
    }
}
