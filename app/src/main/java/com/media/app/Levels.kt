package com.media.app

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ============================================================================
//  LEVELS - a campaign level's files, read from where they live
//
//  Levels 01 and 02 are in the app's assets: playable the moment the game is
//  installed (02 once 01 is finished), offline. Levels that arrive later
//  will be read the same way from local storage once downloaded and checked
//  against the manifest.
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

    /** The manifest alone (small, quick): for the menus. Null for a level not here yet. */
    fun manifest(context: Context, level: CampaignLevel): LevelManifest? {
        manifests[level.number]?.let { return it }
        val dir = level.asset ?: return null
        return runCatching {
            LevelManifest.parse(context.assets.open("$dir/level.json").bufferedReader().use { it.readText() })
        }.onFailure { Log.w("Hopsody", "level ${level.code}: no manifest", it) }
            .getOrNull()?.also { manifests[level.number] = it }
    }

    /** Everything the level needs to be played. */
    suspend fun load(context: Context, level: CampaignLevel): LoadedLevel? = withContext(Dispatchers.IO) {
        cache[level.number]?.let { return@withContext it }
        val dir = level.asset ?: return@withContext null
        val t0 = System.nanoTime()
        val m = manifest(context, level) ?: return@withContext null
        val charts = m.charts.mapValues { (_, f) ->
            ChartFile.parse(context.assets.open("$dir/${f.path}").bufferedReader().use { it.readText() }, m)
        }
        val bands = runCatching { Bands.parse(context.assets.open("$dir/${m.bands.path}").use { it.readBytes() }) }.getOrDefault(Bands.EMPTY)
        val loaded = LoadedLevel(level, m, charts, bands, Uri.parse("asset:///$dir/${m.audio.path}"))
        Log.i("Hopsody", "level ${level.code} loaded in ${(System.nanoTime() - t0) / 1_000_000} ms: ${charts.map { "${it.key.label} ${it.value.notes.size}" }}")
        cache[level.number] = loaded
        loaded
    }
}
