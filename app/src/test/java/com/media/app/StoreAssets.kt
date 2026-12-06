package com.media.app

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The Play listing's pictures, drawn by the game itself: the same Board,
 * HUD, worlds and menus as on a phone, at 1080 x 1920 (Play's 9:16).
 *
 *   ./gradlew :app:testDebugUnitTest -Pvia.store=1 --tests '*StoreAssets*'   -> app/build/store/
 *   python3 tools/make_store_assets.py                                       -> store/
 *
 * The video's frames go straight to ffmpeg; the script adds each level's
 * song under its stretch of play and makes the landscape cut.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w432dp-h768dp-400dpi")
class StoreAssets {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val out = File("build/store").apply { mkdirs() }
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    /** -Pvia.store=quick: a few frames of each stretch, to check the cut. */
    private val quick = System.getProperty("via.store") == "quick"

    @Before fun only() {
        assumeTrue("set -Pvia.store=1", !System.getProperty("via.store").isNullOrEmpty())
        rule.mainClock.autoAdvance = false
        Progress::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        WorldArt.warm(context)
    }

    // ------------------------------------------------------------ levels --

    private fun songFile(n: Int): File {
        val dir = if (n <= 2) File("src/main/assets/levels/level-%02d".format(n)) else File("../online-levels/level-%02d".format(n))
        return dir.listFiles { f -> f.name.endsWith(".mp3") }!!.single().absoluteFile
    }

    private fun level(n: Int): LoadedLevel {
        if (n > 2) {
            File("../online-levels/level-%02d".format(n)).copyRecursively(Online.dir(context, n), overwrite = true)
            Campaign.downloaded = Campaign.downloaded + n
        }
        return runBlocking { Levels.load(context, Campaign.level(n))!! }
    }

    /** A good player on [d]: every tile landed, near its middle. */
    private class Player(l: LoadedLevel, d: Difficulty) {
        val path = HopPath.of(l.charts, d)
        val hop = Hopper(path, Run(path.chart, d), d)
        private val rnd = java.util.Random(11)
        private var t = -4000f
        private var at = -1
        private var off = 0f
        fun to(ms: Float) {
            while (t <= ms) {
                if (hop.next != at) { at = hop.next; off = (rnd.nextFloat() - 0.5f) * 0.12f }
                hop.place(hop.ideal(t) + off)
                hop.step(t)
                hop.run.update(t)
                t += 8f
            }
        }
    }

    /** A stretch of a level to show: [start] to [end] (downbeats), its orb. */
    private inner class Stretch(val n: Int, val d: Difficulty, val orb: OrbSkin, minMs: Float = 5000f) {
        val l = level(n)
        val player = Player(l, d)
        val start: Float
        val end: Float
        var stepped = 0f

        init {
            // The liveliest bars of the song, a whole number of them, from a downbeat.
            val m = l.manifest
            val b = m.beatsMs
            val bars = ceil(minMs / (4f * m.beatMs)).toInt()
            var best = 0 to 0
            var score = -1f
            var i = Math.floorMod(m.downbeatIndex, 4)
            while (i + 4 * bars < b.size) {
                val s = b[i]
                val e = b[i + 4 * bars]
                if (s > m.durationMs * 0.2f && e < m.durationMs * 0.9f) {
                    var sum = 0f
                    var k = 0
                    var t = s
                    while (t < e) { sum += l.bands.low(t) + l.bands.mid(t) + l.bands.high(t); k++; t += 50f }
                    if (sum / k > score) { score = sum / k; best = i to i + 4 * bars }
                }
                i += 4
            }
            start = b[best.first]
            end = b[best.second]
            stepped = start - 2500f
        }

        val frames: Int get() = if (quick) 12 else ((end - start) * FPS / 1000f).roundToInt()
    }

    @Composable
    private fun PlayView(s: Stretch, at: Float, frame: Long, hud: Boolean = true) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val art = remember(s) { WorldArt.load(context, World.of(s.l.manifest.worldId)) }
        val board = remember(s) {
            Board(s.l.manifest, s.player.hop, s.l.bands, GameSettings(), s.d, density.density, measurer, showHowTo = false, art = art, orb = s.orb)
        }
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                board.layout(size.width, size.height, 24.dp.toPx(), 24.dp.toPx())
                // The board's own clock, run on to the moment: its lights where they would be.
                while (s.stepped < at) { board.step(1f / 60f, s.stepped, s.stepped >= 0f); s.stepped += 1000f / 60f }
                board.draw(this, at)
            }
            if (hud) Hud(s.l, s.d, s.player.hop.run, s.player.hop.path.chart, frame, nowMs = { at }, onPause = {})
        }
    }

    // ------------------------------------------------------------ player --

    /** A player some way in: Levels 01 to 05 cleared on Normal, coins spent on three orbs. */
    private fun seasoned() {
        context.getSharedPreferences("via_campaign", Context.MODE_PRIVATE).edit()
            .putInt("coins", 600).putBoolean("coinsGiven", true).commit()
        val p = Progress.get(context)
        for (n in 1..5) {
            val l = level(n)
            val pl = Player(l, Difficulty.NORMAL)
            pl.to(l.charts.getValue(Difficulty.NORMAL).lastMs + 2000f)
            pl.hop.run.finish()
            p.record(n, pl.hop.run, Difficulty.NORMAL, completed = true)
        }
        for (s in listOf(OrbSkin.SATURN, OrbSkin.FROST, OrbSkin.GALAXY)) check(p.buy(s)) { "could not buy $s with ${p.profile.coins}" }
    }

    // ------------------------------------------------------------- shots --

    private fun capture(name: String) {
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("store $name ${bmp.width}x${bmp.height}")
    }

    private fun shot(name: String, advanceMs: Long = 1200, content: @Composable () -> Unit) {
        rule.runOnUiThread { rule.activity.actionBar?.hide() }
        rule.setContent { GameTheme { Box(Modifier.fillMaxSize().background(Ink.Ground)) { content() } } }
        rule.mainClock.advanceTimeBy(advanceMs)
        rule.waitForIdle()
        capture(name)
    }

    private fun playShot(name: String, s: Stretch, at: Float) {
        s.player.to(at)
        s.stepped = at - 2500f
        shot(name, 600) { PlayView(s, at, 1L) }
    }

    @Test fun shot1() { val s = Stretch(8, Difficulty.HARD, OrbSkin.MIDNIGHT); playShot("shot-1-eclipse", s, s.start + (s.end - s.start) * 0.42f) }
    @Test fun shot2() { val s = Stretch(1, Difficulty.NORMAL, OrbSkin.SATURN); playShot("shot-2-deep-impact", s, s.start + (s.end - s.start) * 0.55f) }
    @Test fun shot3() { val s = Stretch(6, Difficulty.NORMAL, OrbSkin.GALAXY); playShot("shot-3-mirage", s, s.start + (s.end - s.start) * 0.5f) }
    @Test fun shot4() { val s = Stretch(7, Difficulty.HARD, OrbSkin.FROST); playShot("shot-4-reactor", s, s.start + (s.end - s.start) * 0.6f) }
    @Test fun shot5() { val s = Stretch(5, Difficulty.NORMAL, OrbSkin.MAGMA); playShot("shot-5-aftershock", s, s.start + (s.end - s.start) * 0.45f) }
    @Test fun shot6() { seasoned(); shot("shot-6-home") { HomeScreen(onPlay = { _, _ -> }, onTab = {}, onOrbs = {}) } }
    @Test fun shot7() { seasoned(); shot("shot-7-levels") { LevelsScreen(onOpen = {}, onTab = {}) } }
    @Test fun shot8() { seasoned(); shot("shot-8-orbs") { OrbsScreen(onBack = {}) } }

    /** Play's feature graphic, at twice its 1024 x 500: a level in play, the title over its sky. */
    @Test @Config(qualifiers = "w1024dp-h500dp-xhdpi")
    fun featureGraphic() {
        val s = Stretch(1, Difficulty.NORMAL, OrbSkin.MIDNIGHT)
        val at = s.start + (s.end - s.start) * 0.62f
        s.player.to(at)
        s.stepped = at - 2500f
        shot("feature-2x", 600) {
            Box(Modifier.fillMaxSize()) {
                PlayView(s, at, 1L, hud = false)
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xE6050418), 0.36f to Color(0x99050418), 0.58f to Color.Transparent)))
                Title(400.dp, Modifier.align(Alignment.CenterStart).padding(start = 60.dp, bottom = 8.dp))
            }
        }
    }

    // ------------------------------------------------------------- video --

    /**
     * Five levels in play, a stretch of each cut on its downbeat, then the
     * orbs and Home. Frames to build/store/video-frames.mp4, and what plays
     * under each stretch to build/store/video-audio.txt.
     */
    @Test fun video() {
        seasoned()
        val plays = listOf(
            Stretch(8, Difficulty.HARD, OrbSkin.MIDNIGHT),
            Stretch(1, Difficulty.NORMAL, OrbSkin.SATURN),
            Stretch(6, Difficulty.NORMAL, OrbSkin.GALAXY),
            Stretch(7, Difficulty.HARD, OrbSkin.FROST),
            Stretch(5, Difficulty.NORMAL, OrbSkin.MAGMA)
        )
        val orbsFrames = if (quick) 12 else 3 * FPS
        val homeFrames = if (quick) 12 else (3.5f * FPS).roundToInt()
        var seg by mutableIntStateOf(0)
        var at by mutableFloatStateOf(plays[0].start)
        var frame by mutableLongStateOf(0L)
        plays[0].player.to(plays[0].start)

        rule.runOnUiThread { rule.activity.actionBar?.hide() }
        rule.setContent {
            GameTheme {
                Box(Modifier.fillMaxSize().background(Ink.Ground)) {
                    key(seg) {
                        when {
                            seg < plays.size -> PlayView(plays[seg], at, frame)
                            seg == plays.size -> OrbsScreen(onBack = {})
                            else -> HomeScreen(onPlay = { _, _ -> }, onTab = {}, onOrbs = {})
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(100)
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val w = view.width
        val h = view.height
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val buf = ByteBuffer.allocate(w * h * 4)
        val ff = ProcessBuilder(
            "ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "bgra", "-s", "${w}x$h", "-r", "$FPS", "-i", "-",
            "-c:v", "libx264", "-preset", "medium", "-crf", "14", "-pix_fmt", "yuv420p", File(out, "video-frames.mp4").absolutePath
        ).redirectErrorStream(true).redirectOutput(File(out, "ffmpeg.log")).start()
        val pipe = ff.outputStream.buffered(1 shl 22)
        var clock = 100L
        var n = 0L
        // State set here reaches the next frame only once its snapshot is applied.
        fun set(block: () -> Unit) = rule.runOnUiThread { block(); Snapshot.sendApplyNotifications() }
        fun next() {
            n++
            val target = 100L + n * 1000L / FPS
            rule.mainClock.advanceTimeBy(target - clock)
            clock = target
            rule.waitForIdle()
            bmp.eraseColor(0)
            view.draw(canvas)
            buf.rewind()
            bmp.copyPixelsToBuffer(buf)
            pipe.write(buf.array())
        }

        val audio = StringBuilder()
        val began = System.currentTimeMillis()
        for ((k, s) in plays.withIndex()) {
            s.player.to(s.start - 1f)
            set { seg = k }
            for (f in 0 until s.frames) {
                val t = s.start + f * 1000f / FPS
                s.player.to(t)
                set { at = t; frame++ }
                next()
            }
            audio.append("${songFile(s.n)}\t${s.start}\t${s.frames}\n")
            println("video: level ${s.n} ${s.start}..${s.end} ms, ${s.frames} frames, ${(System.currentTimeMillis() - began) / 1000} s in")
        }
        // The orbs and Home, to Level 01's song where it left off.
        set { seg = plays.size }
        repeat(orbsFrames) { next() }
        set { seg = plays.size + 1 }
        repeat(homeFrames) { next() }
        audio.append("${songFile(1)}\t${plays[1].end}\t${orbsFrames + homeFrames}\tfade\n")
        pipe.close()
        check(ff.waitFor() == 0) { File(out, "ffmpeg.log").readText() }
        File(out, "video-audio.txt").writeText(audio.toString())
        println("video: $n frames ${w}x$h in ${(System.currentTimeMillis() - began) / 1000} s")
    }

    private companion object {
        const val FPS = 30
    }
}
