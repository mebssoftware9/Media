package com.media.app

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ============================================================================
//  LEVELS - a campaign level's files, read from where they live
//
//  Levels 01 and 02 are in the app's assets: playable the moment the game is
//  installed (02 once 01 is finished), offline. Levels that arrive later are
//  read the same way from local storage, once downloaded and checked against
//  their manifest (Online.kt).
// ============================================================================

class LoadedLevel(
    val campaign: CampaignLevel,
    val manifest: LevelManifest,
    val charts: Map<Difficulty, Chart>,
    val bands: Bands,
    /** What the player plays: the level's own track. */
    val audio: Uri
)

object Levels {
    private val cache = HashMap<Int, LoadedLevel>()
    private val manifests = HashMap<Int, LevelManifest>()

    /** One of a level's files: from the app's assets, or from where its download went. Null if it is not here. */
    private fun open(context: Context, level: CampaignLevel, path: String): InputStream? = when {
        level.asset != null -> context.assets.open("${level.asset}/$path")
        level.number in Campaign.downloaded -> File(Online.dir(context, level.number), path).takeIf { it.isFile }?.inputStream()
        else -> null
    }

    /** A file of the level for the player: asset:///... or file://... */
    fun uri(context: Context, level: CampaignLevel, path: String): Uri? = when {
        level.asset != null -> Uri.parse("asset:///${level.asset}/$path")
        level.number in Campaign.downloaded -> Uri.fromFile(File(Online.dir(context, level.number), path))
        else -> null
    }

    /** Forget what was read of a level: its files have changed (a new download). */
    fun forget(n: Int) {
        synchronized(this) { cache.remove(n); manifests.remove(n) }
    }

    /** The manifest alone (small, quick): for the menus. Null for a level not here yet. */
    fun manifest(context: Context, level: CampaignLevel): LevelManifest? {
        synchronized(this) { manifests[level.number] }?.let { return it }
        return runCatching {
            open(context, level, "level.json")?.bufferedReader()?.use { LevelManifest.parse(it.readText()) }
        }.onFailure { Log.w("Hopsody", "level ${level.code}: no manifest", it) }
            .getOrNull()?.also { synchronized(this) { manifests[level.number] = it } }
    }

    /** Everything the level needs to be played. */
    suspend fun load(context: Context, level: CampaignLevel): LoadedLevel? = withContext(Dispatchers.IO) {
        synchronized(this@Levels) { cache[level.number] }?.let { return@withContext it }
        val t0 = System.nanoTime()
        val m = manifest(context, level) ?: return@withContext null
        val charts = m.charts.mapValues { (_, f) ->
            ChartFile.parse(open(context, level, f.path)!!.bufferedReader().use { it.readText() }, m)
        }
        val bands = runCatching { Bands.parse(open(context, level, m.bands.path)!!.use { it.readBytes() }) }.getOrDefault(Bands.EMPTY)
        val audio = uri(context, level, m.audio.path) ?: return@withContext null
        val loaded = LoadedLevel(level, m, charts, bands, audio)
        Log.i("Hopsody", "level ${level.code} loaded in ${(System.nanoTime() - t0) / 1_000_000} ms: ${charts.map { "${it.key.label} ${it.value.notes.size}" }}")
        synchronized(this@Levels) { cache[level.number] = loaded }
        loaded
    }
}
