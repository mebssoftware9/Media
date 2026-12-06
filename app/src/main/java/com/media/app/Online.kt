package com.media.app

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

// ============================================================================
//  ONLINE - the levels after the ones in the game, from its Supabase project
//
//  The catalogue (the table public.levels, its published rows) says which
//  levels there are, how each one opens, and the sha256 of its level.json;
//  level.json names every other file with its size and sha256. A download
//  fetches level.json and checks it against the catalogue, then each file,
//  checked as it arrives, into a folder of its own; only when every file is
//  there and right does that folder become the level (a rename). Nothing
//  half-downloaded or altered is ever played.
//
//  The project's URL and its publishable key are built in from the
//  repository's secrets (app/build.gradle.kts): that key reads the
//  catalogue and the public files and can change nothing. A build without
//  them has no online levels. supabase/README.md is how levels go online.
// ============================================================================

/** A level the catalogue has. */
class OnlineLevel(
    val number: Int,
    val title: String,
    val world: World,
    val songTitle: String,
    val artist: String,
    /** Where its files are in the bucket: levels/level-NN. */
    val folder: String,
    val manifestSha256: String,
    val totalBytes: Long,
    val assetVersion: Int,
    /** The oldest versionCode that can play it. */
    val minimumClient: Int,
    val unlock: Unlock
) {
    val playableHere: Boolean get() = minimumClient <= BuildConfig.VERSION_CODE

    fun campaign(): CampaignLevel = CampaignLevel(number, title, world, unlock, null)
}

object Online {
    /** This build knows the project: its URL and key were built in. */
    val configured: Boolean get() = BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_KEY.isNotEmpty()

    /** The catalogue as last fetched (or as kept from the last fetch), by level number. */
    var catalogue by mutableStateOf<Map<Int, OnlineLevel>>(emptyMap())
        private set
    /** The catalogue could not be fetched the last time it was asked for. */
    var offline by mutableStateOf(false)
        private set
    /** Downloads going on: the level's number, and how far, 0..1. */
    val progress = mutableStateMapOf<Int, Float>()
    /** The last download of a level that failed, and why, in words for the player. */
    val failed = mutableStateMapOf<Int, String>()
    /** Levels downloaded, and the sha256 of the level.json each has: an update is a different one. */
    var installed by mutableStateOf<Map<Int, String>>(emptyMap())
        private set

    private var fetchedAt = 0L
    private val FILE_NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$")

    fun dir(context: Context, n: Int) = File(context.filesDir, "levels/level-%02d".format(n))
    private fun root(context: Context) = File(context.filesDir, "levels")
    private fun kept(context: Context) = File(context.filesDir, "online/catalogue.json")

    /** At start, before the menus: what is downloaded, and the catalogue kept from last time (small files). */
    fun prepare(context: Context) {
        scanInstalled(context)
        if (catalogue.isEmpty()) runCatching { kept(context).takeIf { it.isFile }?.readText()?.let { use(parse(it)) } }
            .onFailure { Log.w("Hopsody", "online: the kept catalogue could not be read", it) }
    }

    /** The catalogue from the project, unless it was fetched in the last [maxAgeMs]. Keeps the old one if it cannot. */
    suspend fun refresh(context: Context, maxAgeMs: Long = 10 * 60_000L) = withContext(Dispatchers.IO) {
        if (!configured) return@withContext
        if (System.currentTimeMillis() - fetchedAt < maxAgeMs && catalogue.isNotEmpty()) return@withContext
        try {
            val cols = "level_number,title,world_id,song_title,artist,folder,manifest_sha256,total_bytes,asset_version,minimum_client_version,unlock"
            val text = get("${BuildConfig.SUPABASE_URL}/rest/v1/levels?select=$cols&is_published=eq.true&order=level_number.asc").decodeToString()
            val rows = parse(text)
            kept(context).also { it.parentFile?.mkdirs() }.writeText(text)
            fetchedAt = System.currentTimeMillis()
            withContext(Dispatchers.Main) { offline = false; use(rows) }
            Log.i("Hopsody", "online: ${rows.size} level(s) in the catalogue")
        } catch (e: Exception) {
            Log.w("Hopsody", "online: no catalogue (${e.message})")
            withContext(Dispatchers.Main) { offline = true }
        }
    }

    private fun use(rows: List<OnlineLevel>) {
        catalogue = rows.associateBy { it.number }
        Campaign.merge(rows.map { it.campaign() })
    }

    private fun parse(text: String): List<OnlineLevel> {
        val out = ArrayList<OnlineLevel>()
        for (r in Json.parse(text) as List<*>) {
            val o = r as? Map<*, *> ?: continue
            try {
                val n = (o["level_number"] as Double).toInt()
                val world = World.entries.firstOrNull { it.id == o["world_id"] } ?: continue  // a world this version does not have
                val unlock = Campaign.unlockOf(o["unlock"] as String) ?: continue
                val folder = o["folder"] as String
                if (!Regex("^levels/level-[0-9]{2,3}$").matches(folder)) continue
                val sha = o["manifest_sha256"] as String
                if (!Regex("^[0-9a-f]{64}$").matches(sha)) continue
                out.add(OnlineLevel(
                    n, o["title"] as String, world, o["song_title"] as String, o["artist"] as String, folder, sha,
                    (o["total_bytes"] as Double).toLong(), (o["asset_version"] as Double).toInt(),
                    (o["minimum_client_version"] as Double).toInt(), unlock
                ))
            } catch (e: Exception) {
                Log.w("Hopsody", "online: a catalogue row could not be read", e)
            }
        }
        return out
    }

    /** What is downloaded: every folder with a level.json, and that file's sha256. */
    private fun scanInstalled(context: Context) {
        val found = HashMap<Int, String>()
        root(context).listFiles()?.forEach { d ->
            val n = Regex("^level-([0-9]{2,3})$").find(d.name)?.groupValues?.get(1)?.toInt() ?: return@forEach
            val m = File(d, "level.json")
            if (m.isFile) found[n] = sha256(m.readBytes())
        }
        Campaign.downloaded = found.keys
        installed = found
    }

    /** A level's state for its card. */
    enum class State { IN_GAME, READY, UPDATE, DOWNLOAD, NEEDS_UPDATE, COMING }

    fun state(l: CampaignLevel): State {
        if (l.asset != null) return State.IN_GAME
        val row = catalogue[l.number]
        val have = installed[l.number]
        return when {
            have != null && row != null && row.manifestSha256 != have && row.playableHere -> State.UPDATE
            have != null -> State.READY
            row == null -> State.COMING
            !row.playableHere -> State.NEEDS_UPDATE
            else -> State.DOWNLOAD
        }
    }

    /** The app's own scope for downloads: one goes on when the screen that asked for it is left. */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)

    /** Starts downloading level [n] (see [download]); nothing if it is already going. */
    fun startDownload(context: Context, n: Int) {
        if (progress.containsKey(n)) return
        val app = context.applicationContext
        scope.launch { download(app, n) }
    }

    /**
     * Downloads level [n] as the catalogue has it, checking every file; on
     * success it can be played at once. On failure, [failed] says why and
     * nothing of it is left behind.
     */
    suspend fun download(context: Context, n: Int) {
        val row = catalogue[n] ?: return
        if (progress.containsKey(n)) return
        progress[n] = 0f
        failed.remove(n)
        val tmp = File(root(context), "level-%02d.part".format(n))
        try {
            withContext(Dispatchers.IO) {
                val base = "${BuildConfig.SUPABASE_URL}/storage/v1/object/public/game-assets/${row.folder}"
                tmp.deleteRecursively()
                if (!tmp.mkdirs()) throw IOException("cannot write to storage")
                val manifestBytes = get("$base/level.json", limit = 2L shl 20)
                if (sha256(manifestBytes) != row.manifestSha256) throw Problem("The level's files are being updated. Try again in a few minutes.")
                val m = LevelManifest.parse(manifestBytes.decodeToString())
                if (m.number != n) throw Problem("This level's files are not right. Try again later.")
                if (m.minimumClientVersion > BuildConfig.VERSION_CODE) throw Problem("This level needs a newer version of Hopsody.")
                val files = listOf(m.audio, m.bands) + m.charts.values
                if (files.any { !FILE_NAME.matches(it.path) || it.path == "level.json" }) throw Problem("This level's files are not right. Try again later.")
                val total = files.sumOf { it.sizeBytes }.coerceAtLeast(1L)
                if (root(context).usableSpace < total * 2 + (20L shl 20)) throw Problem("Not enough free space on this phone.")
                var done = 0L
                for (f in files) {
                    val out = File(tmp, f.path)
                    val sha = fetchTo("$base/${f.path}", out, f.sizeBytes) { got ->
                        val p = ((done + got).toFloat() / total).coerceIn(0f, 0.99f)
                        withContext(Dispatchers.Main) { progress[n] = p }
                    }
                    if (out.length() != f.sizeBytes || sha != f.sha256) throw Problem("A file did not arrive whole. Try again.")
                    done += f.sizeBytes
                }
                File(tmp, "level.json").writeBytes(manifestBytes)
                // In place: the old one aside, the new one in, the old one gone.
                val dir = dir(context, n)
                val old = File(root(context), "level-%02d.old".format(n))
                old.deleteRecursively()
                if (dir.exists() && !dir.renameTo(old)) throw IOException("cannot replace the level")
                if (!tmp.renameTo(dir)) { old.renameTo(dir); throw IOException("cannot put the level in place") }
                old.deleteRecursively()
                Levels.forget(n)
                Log.i("Hopsody", "online: level %02d downloaded, %d bytes".format(n, total))
            }
            withContext(Dispatchers.IO) { scanInstalled(context) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { tmp.deleteRecursively() }
            throw e
        } catch (e: Exception) {
            Log.w("Hopsody", "online: level %02d did not download".format(n), e)
            failed[n] = (e as? Problem)?.message ?: if (e is IOException) "No connection. Check the internet and try again." else "The download failed. Try again."
            withContext(Dispatchers.IO) { tmp.deleteRecursively() }
        } finally {
            progress.remove(n)
        }
    }

    /** A failure with words for the player. */
    private class Problem(message: String) : Exception(message)

    private fun connect(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        // A legacy (JWT) anon key goes as a bearer token too; a publishable key must not.
        if (BuildConfig.SUPABASE_KEY.startsWith("eyJ")) c.setRequestProperty("Authorization", "Bearer ${BuildConfig.SUPABASE_KEY}")
        c.setRequestProperty("Accept-Encoding", "identity")
        return c
    }

    /** A small thing, whole: the catalogue, a level.json. */
    private fun get(url: String, limit: Long = 1L shl 20): ByteArray {
        val c = connect(url)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.use { s ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 shl 10)
                while (true) {
                    val k = s.read(buf)
                    if (k < 0) break
                    out.write(buf, 0, k)
                    if (out.size() > limit) throw Problem("This level's files are not right. Try again later.")
                }
                return out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }

    /** A level file into [out], no more than [size] bytes of it; its sha256. */
    private suspend fun fetchTo(url: String, out: File, size: Long, onBytes: suspend (Long) -> Unit): String {
        val c = connect(url)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val md = MessageDigest.getInstance("SHA-256")
            var got = 0L
            var told = 0L
            c.inputStream.use { s ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 shl 10)
                    while (true) {
                        val k = s.read(buf)
                        if (k < 0) break
                        got += k
                        if (got > size) throw Problem("A file did not arrive whole. Try again.")
                        md.update(buf, 0, k)
                        o.write(buf, 0, k)
                        if (got - told > (256 shl 10)) { told = got; onBytes(got) }
                    }
                }
            }
            onBytes(got)
            return md.digest().joinToString("") { "%02x".format(it) }
        } finally {
            c.disconnect()
        }
    }

    private fun sha256(b: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
