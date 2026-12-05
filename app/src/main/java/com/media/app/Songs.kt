package com.media.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// ============================================================================
//  SONGS - every level is a song
//
//  Via's own Originals are always there; with the permission, every song on
//  the phone is a level too. Nothing is uploaded or downloaded: the songs
//  are read where they are.
// ============================================================================

class Song(
    /** Stable across launches: what bests and the daily pick are kept under. */
    val key: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    /** When the file last changed: a changed file is listened to again. */
    val stamp: Long,
    /** A song on the phone; null for an Original, whose file is made on first play. */
    val uri: Uri? = null,
    val original: OriginalSong? = null,
    val albumId: Long = 0L
)

object Library {

    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, permission()) == PackageManager.PERMISSION_GRANTED

    val originals: List<Song> = OriginalSong.entries.map {
        Song(
            key = "orig:${it.slug}", title = it.title, artist = it.mood,
            durationMs = 80_000L, stamp = it.version.toLong(), original = it
        )
    }

    /**
     * The phone's music: tracks between 30 seconds and 12 minutes, so
     * ringtones, voice notes and long mixes stay out. Alphabetical.
     */
    suspend fun scan(context: Context): List<Song> = withContext(Dispatchers.IO) {
        if (!granted(context)) return@withContext emptyList()
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.ALBUM_ID
        )
        val where = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND " +
            "${MediaStore.Audio.Media.DURATION} >= 30000 AND ${MediaStore.Audio.Media.DURATION} <= 720000"
        val out = ArrayList<Song>()
        runCatching {
            context.contentResolver.query(
                collection, projection, where, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
            )?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val iMod = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val artist = c.getString(iArtist)?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING } ?: ""
                    out.add(
                        Song(
                            key = "lib:$id",
                            title = c.getString(iTitle)?.takeIf { it.isNotBlank() } ?: "Untitled",
                            artist = artist,
                            durationMs = c.getLong(iDur),
                            stamp = c.getLong(iMod),
                            uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id),
                            albumId = c.getLong(iAlbum)
                        )
                    )
                }
            }
        }
        out
    }
}

object Originals {
    // One lock per song: a song already composed never waits on another being composed.
    private val locks = OriginalSong.entries.associateWith { Mutex() }

    private fun file(context: Context, o: OriginalSong) = File(context.filesDir, "originals/${o.slug}-v${o.version}.wav")

    fun ready(context: Context, o: OriginalSong): Boolean = file(context, o).exists()

    /**
     * The Original's file, composed the first time it is asked for. It is
     * heard there and then, from the samples themselves, through the same
     * band meter a decoded song goes through: its level is ready the moment
     * its file is.
     */
    suspend fun uri(context: Context, o: OriginalSong): Uri {
        val f = file(context, o)
        // The file is written whole and then renamed, so if it is there it is done.
        if (f.exists()) return Uri.fromFile(f)
        locks.getValue(o).withLock { if (!f.exists()) compose(context, o, f) }
        return Uri.fromFile(f)
    }

    private suspend fun compose(context: Context, o: OriginalSong, f: File) = withContext(Dispatchers.Default) {
        val t0 = SystemClock.elapsedRealtime()
        val pcm = Synth.render(Synth.composition(o))
        val t1 = SystemClock.elapsedRealtime()
        val meter = BandMeter(Synth.RATE, SoundShape.HZ)
        for (x in pcm) meter.push(x)
        meter.shape()?.let { shape -> Library.originals.firstOrNull { it.original == o }?.let { Levels.keep(context, it, shape) } }
        f.parentFile?.listFiles()?.filter { it.name.startsWith(o.slug + "-") }?.forEach { it.delete() }
        Synth.writeWav(pcm, f)
        Log.i("Via", "composed ${o.slug} in ${t1 - t0} ms, heard and saved in ${SystemClock.elapsedRealtime() - t1} ms")
    }

    /** All of them, one after another, so the first play is instant. */
    suspend fun prepareAll(context: Context) {
        for (o in OriginalSong.entries) runCatching { uri(context, o) }
    }
}

/** Where a song can be read from: its own file, or an Original's render. */
suspend fun Song.playableUri(context: Context): Uri = uri ?: Originals.uri(context, original!!)
