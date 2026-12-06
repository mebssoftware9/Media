package com.media.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.activity.ComponentActivity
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

/**
 * Every screen of the game, rendered on the JVM with real Skia (Robolectric's
 * native graphics), as a phone of 411 x 914 dp shows it. Runs when asked:
 *
 *   ./gradlew :app:testDebugUnitTest -Pvia.shots=1   -> app/build/shots/
 *
 * The run on the board is a real Run of the bundled Level 01 chart, played
 * up to the moment shown (a few notes missed on the way), drawn by the same
 * Board and HUD the game uses.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi")
class ScreenShots {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val out = File("build/shots").apply { mkdirs() }
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun only() {
        assumeTrue("set -Pvia.shots=1", !System.getProperty("via.shots").isNullOrEmpty())
        rule.mainClock.autoAdvance = false
        // Every screen starts from a new player: the records are one object
        // for the whole run, and a test that finishes a level must not open
        // Level 02 on the screens drawn after it.
        Progress::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    private fun shot(name: String, advanceMs: Long = 600, content: @Composable () -> Unit) {
        // The test activity's title bar is not the game's: the game has none.
        rule.runOnUiThread { rule.activity.actionBar?.hide() }
        rule.setContent { GameTheme { Box(Modifier.fillMaxSize().background(Ink.Ground)) { content() } } }
        rule.mainClock.advanceTimeBy(advanceMs)
        rule.waitForIdle()
        // Drawn straight from the view: the arena animates for ever, so the
        // test clock is held and captureToImage would wait for a frame.
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("shot $name ${bmp.width}x${bmp.height}")
    }

    private fun level(n: Int = 1): LoadedLevel = runBlocking { Levels.load(context, Campaign.level(n))!! }

    /** A player who has finished Level 01: Level 02 is open. */
    private fun finishedLevel01() {
        val l = level(1)
        val c = l.charts.getValue(Difficulty.NORMAL)
        val run = played(l, Difficulty.NORMAL, c.lastMs + 2000f, 30)
        run.finish()
        Progress.get(context).record(1, run, Difficulty.NORMAL, completed = true)
    }

    /** Level 01 on [d], played to [untilMs]: every [missEvery]th note missed, the rest a little loose. */
    private fun played(l: LoadedLevel, d: Difficulty, untilMs: Float, missEvery: Int = 17): Run {
        val chart = l.charts.getValue(d)
        val run = Run(chart, d)
        val rnd = java.util.Random(4)
        val release = FloatArray(4) { -1f }
        var t = -4000f
        var i = 0
        while (t <= untilMs) {
            for (k in 0 until 4) if (release[k] >= 0 && t >= release[k]) { run.release(k, t); release[k] = -1f }
            while (i < chart.notes.size && chart.notes[i].timeMs <= t) {
                val n = chart.notes[i]
                if (i % missEvery != missEvery - 1) {
                    val off = (rnd.nextFloat() - 0.5f) * 90f
                    run.press(n.lane, n.timeMs + off)
                    release[n.lane] = if (n.hold) n.endMs else n.timeMs + 60f
                }
                i++
            }
            run.update(t)
            t += 8f
        }
        return run
    }

    @Composable
    private fun BoardAt(l: LoadedLevel, d: Difficulty, run: Run, at: Float, hud: Boolean = true) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val board = Board(l.manifest, l.charts.getValue(d), run, l.bands, GameSettings(), d, density.density, measurer, showHowTo = at < 0f)
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                val top = 24.dp.toPx(); val bottom = 24.dp.toPx()
                board.layout(size.width, size.height, top, bottom)
                // Run the board's own clock up to the moment, so its lights are where they would be.
                var t = at - 2500f
                while (t < at) { board.step(1f / 60f, t, t >= 0f); t += 1000f / 60f }
                board.step(1f / 60f, at, at >= 0f)
                board.draw(this, at)
            }
            if (hud) Hud(l, d, run, l.charts.getValue(d), 1L, nowMs = { at }, onPause = {})
        }
    }


    @Test fun home() = shot("01-home", 1200) { HomeScreen(onPlay = { _, _ -> }, onTab = {}) }

    @Test fun levels() = shot("02-levels") { LevelsScreen(onOpen = {}, onTab = {}) }

    @Test fun levelScreen() { level(); shot("03-level", 1200) { LevelScreen(Campaign.level(1), onPlay = {}, onBack = {}) } }

    // One setContent per test, so the reveal and the count-in are two.
    @Test fun reveal() {
        val l = level()
        val run = Run(l.charts.getValue(Difficulty.NORMAL), Difficulty.NORMAL)
        shot("04-reveal") { BoardAt(l, Difficulty.NORMAL, run, l.manifest.beatsMs.first() - 4.6f * l.manifest.beatMs) }
    }

    @Test fun countIn() {
        val l = level()
        val run = Run(l.charts.getValue(Difficulty.NORMAL), Difficulty.NORMAL)
        shot("05-count-in") { BoardAt(l, Difficulty.NORMAL, run, l.manifest.beatsMs.first() - 2 * l.manifest.beatMs + 40f) }
    }

    @Test fun opening() {
        val l = level()
        shot("06-opening") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 9300f), 9300f) }
    }

    @Test fun groove() {
        val l = level()
        shot("07-play-groove") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 62400f, 40), 62400f) }
    }

    @Test fun advanced() {
        val l = level()
        shot("08-play-hard-final-drop") { BoardAt(l, Difficulty.HARD, played(l, Difficulty.HARD, 147200f, 90), 147200f) }
    }

    @Test fun pause() {
        val l = level()
        val run = played(l, Difficulty.NORMAL, 71000f)
        shot("09-pause") {
            Box(Modifier.fillMaxSize()) {
                BoardAt(l, Difficulty.NORMAL, run, 71000f)
                PauseCard(l, Difficulty.NORMAL, run, 71000f, l.charts.getValue(Difficulty.NORMAL), {}, {}, {})
            }
        }
    }

    @Test fun finale() {
        val l = level()
        val c = l.charts.getValue(Difficulty.NORMAL)
        shot("10-finale") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, c.lastMs + 400f, 60), c.lastMs + 400f) }
    }

    @Test fun results() {
        val l = level()
        val c = l.charts.getValue(Difficulty.NORMAL)
        val run = played(l, Difficulty.NORMAL, c.lastMs + 2000f, 60)
        run.finish()
        val reward = Progress.get(context).record(1, run, Difficulty.NORMAL, completed = true)
        shot("11-results", 4000) { ResultsScreen(Outcome(l, Difficulty.NORMAL, run, reward), {}, {}, {}) }
    }

    @Test fun hub() = shot("12-hub") { HubScreen(onTab = {}) }

    // Level 02, "Void": its own world on the board, and the menus once Level 01 is done.
    @Test fun voidPlay() {
        val l = level(2)
        shot("14-void-play") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 61000f, 40), 61000f) }
    }

    @Test fun voidAdvanced() {
        val l = level(2)
        shot("15-void-hard-advanced") { BoardAt(l, Difficulty.HARD, played(l, Difficulty.HARD, 166000f, 90), 166000f) }
    }

    @Test fun levelsWithVoidOpen() { finishedLevel01(); shot("16-levels-void-open") { LevelsScreen(onOpen = {}, onTab = {}) } }

    @Test fun homeNextVoid() { finishedLevel01(); shot("17-home-next-void", 1200) { HomeScreen(onPlay = { _, _ -> }, onTab = {}) } }

    @Test fun voidLevelScreen() { level(2); shot("18-void-level", 1200) { LevelScreen(Campaign.level(2), onPlay = {}, onBack = {}) } }

    @Test fun settings() = shot("13-settings") { SettingsScreen(onCalibrate = {}, onTab = {}) }
}
