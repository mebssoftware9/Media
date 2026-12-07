package com.media.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
 * The run on the board is a real hop down the bundled level's path, played
 * up to the moment shown (a few tiles missed on the way), drawn by the same
 * Board and HUD the game uses, in front of the world's painted layers.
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
        Ads.pretendOff()
        // The menus' world pictures, as the app makes them at start.
        WorldArt.warm(context)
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
        val run = played(l, Difficulty.NORMAL, c.lastMs + 2000f, 30).run
        run.finish()
        Progress.get(context).record(1, run, Difficulty.NORMAL, completed = true)
    }

    /** Level [l] on [d], hopped to [untilMs]: every [missEvery]th tile missed, the rest a little off its middle. */
    private fun played(l: LoadedLevel, d: Difficulty, untilMs: Float, missEvery: Int = 17): Hopper {
        val path = HopPath.of(l.charts, d)
        val hop = Hopper(path, Run(path.chart, d), d)
        val rnd = java.util.Random(4)
        var t = -4000f
        var at = -1
        var off = 0f
        while (t <= untilMs) {
            if (hop.next != at) {
                at = hop.next
                off = if (at % missEvery == missEvery - 1) 0.95f else (rnd.nextFloat() - 0.5f) * 0.4f
            }
            hop.place(hop.ideal(t) + off)
            hop.step(t)
            hop.run.update(t)
            t += 8f
        }
        return hop
    }

    @Composable
    private fun BoardAt(l: LoadedLevel, d: Difficulty, hop: Hopper, at: Float, hud: Boolean = true, handBack: Float = Float.NaN, orb: OrbSkin = OrbSkin.MIDNIGHT, moment: Pair<Float, (Board) -> Unit>? = null) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val art = remember(l) { WorldArt.load(context, World.of(l.manifest.worldId)) }
        val board = Board(l.manifest, hop, l.bands, GameSettings(), d, density.density, measurer, showHowTo = at < 0f, art = art, orb = orb)
        if (!handBack.isNaN()) board.rewound(handBack)
        Box(Modifier.fillMaxSize()) {
            Canvas(Modifier.fillMaxSize()) {
                val top = 24.dp.toPx(); val bottom = 24.dp.toPx()
                board.layout(size.width, size.height, top, bottom)
                // Run the board's own clock up to the moment, so its lights are where they would be.
                var t = at - 2500f
                var fired = false
                while (t < at) {
                    if (moment != null && !fired && t >= moment.first) { moment.second(board); fired = true }
                    board.step(1f / 60f, t, t >= 0f); t += 1000f / 60f
                }
                board.step(1f / 60f, at, at >= 0f)
                board.draw(this, at)
            }
            if (hud) Hud(l, d, hop.run, hop.path.chart, 1L, nowMs = { at }, onPause = {})
        }
    }


    @Test fun home() = shot("01-home", 1200) { HomeScreen(onPlay = { _, _ -> }, onTab = {}) }

    @Test fun levels() = shot("02-levels") { LevelsScreen(onOpen = {}, onTab = {}) }

    @Test fun levelScreen() { level(); shot("03-level", 1200) { LevelScreen(Campaign.level(1), onPlay = {}, onBack = {}) } }

    // One setContent per test, so the reveal and the count-in are two.
    @Test fun reveal() {
        val l = level()
        val at = l.manifest.beatsMs.first() - 4.6f * l.manifest.beatMs
        shot("04-reveal") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, at), at) }
    }

    @Test fun countIn() {
        val l = level()
        val at = l.manifest.beatsMs.first() - 2 * l.manifest.beatMs + 40f
        shot("05-count-in") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, at), at) }
    }

    @Test fun opening() {
        val l = level()
        shot("06-opening") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 9300f), 9300f) }
    }

    @Test fun groove() {
        val l = level()
        shot("07-play-groove") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 62400f, 40), 62400f) }
    }

    @Test fun breather() {
        val l = level()
        shot("07b-breather") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 86500f, 40), 86500f) }
    }

    @Test fun advanced() {
        val l = level()
        shot("08-play-hard-final-drop") { BoardAt(l, Difficulty.HARD, played(l, Difficulty.HARD, 147200f, 90), 147200f) }
    }

    @Test fun pause() {
        val l = level()
        val hop = played(l, Difficulty.NORMAL, 71000f)
        shot("09-pause") {
            Box(Modifier.fillMaxSize()) {
                BoardAt(l, Difficulty.NORMAL, hop, 71000f)
                PauseCard(l, Difficulty.NORMAL, hop.run, 71000f, hop.path.chart, {}, {}, {})
            }
        }
    }

    /** Level 01 on Normal played clean to 70 s, then every tile missed until the run is lost. */
    private fun lost(l: LoadedLevel, d: Difficulty): Hopper {
        val path = HopPath.of(l.charts, d)
        val hop = Hopper(path, Run(path.chart, d), d)
        var t = -4000f
        while (!hop.run.lost && t < l.manifest.durationMs) {
            hop.place(if (t < 70000f) hop.ideal(t) else if (hop.ideal(t) > 0f) -Hopper.LIMIT else Hopper.LIMIT)
            hop.step(t)
            hop.run.update(t)
            t += 8f
        }
        hop.fall(hop.run.lostAtMs)
        return hop
    }

    @Test fun lose() {
        val l = level()
        val d = Difficulty.NORMAL
        val hop = lost(l, d)
        val lostAt = hop.run.lostAtMs
        val points = hop.takeUpPoints(lostAt)
        val times = FloatArray(points.size) { hop.pads[points[it]].timeMs }
        Ads.pretendEnabled()
        shot("09b-lose") {
            Box(Modifier.fillMaxSize()) {
                BoardAt(l, d, hop, lostAt + 1400f)
                LoseCard(l, d, lostAt, times, points.indexOf(hop.takeUpDefault(points, lostAt)), {}, {}, {})
            }
        }
    }

    /** The run taken up again: carried in along the tiles, the count on the beats before the player has it. */
    @Test fun takeUp() {
        val l = level()
        val d = Difficulty.NORMAL
        val hop = lost(l, d)
        val r = hop.takeUpDefault(hop.takeUpPoints(hop.run.lostAtMs), hop.run.lostAtMs)
        val handBack = hop.pads[r - 1].timeMs
        hop.run.rewind(hop.pads[r].timeMs)
        hop.resumeAt(r)
        val at = handBack - 1.4f * l.manifest.beatMs
        hop.step(at)
        shot("09c-take-up") { BoardAt(l, d, hop, at, handBack = handBack) }
    }

    @Test fun finale() {
        val l = level()
        val c = l.charts.getValue(Difficulty.NORMAL)
        shot("10-finale") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, c.lastMs + 400f, 60), c.lastMs + 400f) }
    }

    @Test fun results() {
        val l = level()
        val c = l.charts.getValue(Difficulty.NORMAL)
        val run = played(l, Difficulty.NORMAL, c.lastMs + 2000f, 60).run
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

    /** Online level [n] as if downloaded: its folder from online-levels/ in the app's files. */
    private fun downloaded(n: Int): LoadedLevel {
        File("../online-levels/level-%02d".format(n)).copyRecursively(Online.dir(context, n), overwrite = true)
        Campaign.downloaded = Campaign.downloaded + n
        return level(n)
    }

    private fun onlineBoard(name: String, n: Int, d: Difficulty, at: Float) {
        val l = downloaded(n)
        shot(name) { BoardAt(l, d, played(l, d, at, 40), at) }
    }

    // The online levels, each in its own world at a busy moment.
    /** A player with [coins] and enough XP for every orb. */
    private fun rich(coins: Int) {
        context.getSharedPreferences("via_campaign", android.content.Context.MODE_PRIVATE).edit()
            .putInt("coins", coins).putBoolean("coinsGiven", true).putLong("xp", 40_000L).commit()
    }

    @Test fun orbs() = shot("23-orbs", 1200) { OrbsScreen(onTab = {}) }

    @Test fun orbsOwned() {
        rich(1500)
        val p = Progress.get(context)
        for (s in listOf(OrbSkin.SATURN, OrbSkin.FROST, OrbSkin.DISCO)) check(p.buy(s)) { "could not buy $s" }
        shot("24-orbs-owned", 1200) { OrbsScreen(onTab = {}) }
    }

    /** The rewarded placements: 2x coins on Results, free coins in the orb shop. */
    @Test fun resultsVideo() {
        val l = level()
        val c = l.charts.getValue(Difficulty.NORMAL)
        val run = played(l, Difficulty.NORMAL, c.lastMs + 2000f, 60).run
        run.finish()
        val reward = Progress.get(context).record(1, run, Difficulty.NORMAL, completed = true)
        Ads.pretendReady()
        shot("28-results-video", 4000) { ResultsScreen(Outcome(l, Difficulty.NORMAL, run, reward), {}, {}, {}) }
    }

    @Test fun orbsVideo() {
        Ads.pretendReady()
        shot("29-orbs-video", 1200) { OrbsScreen(onTab = {}) }
    }

    /** Power-ups: two shields held and a third filling, the banner as one is won. */
    @Test fun powerShield() {
        val l = level()
        val at = 62400f
        val hop = played(l, Difficulty.NORMAL, at, 1000)
        shot("31-power-shield") { BoardAt(l, Difficulty.NORMAL, hop, at, moment = at - 450f to { b -> b.powered(Power.SHIELD) }) }
    }

    /** A shield taking a miss: its bubble bursting, SHIELDED over the orb. */
    @Test fun powerSaved() {
        val l = level()
        val at = 62400f
        val hop = played(l, Difficulty.NORMAL, at, 1000)
        shot("32-power-saved") {
            BoardAt(l, Difficulty.NORMAL, hop, at, moment = at - 160f to { b ->
                b.onEvent(HitEvent(0, Judgement.MISS, 0f, Voice.KICK, false, saved = true)); b.powered(Power.SAVED)
            })
        }
    }

    /** Fever: the meter burning down, the orb's hot aura, the banner. */
    @Test fun powerFever() {
        val l = level()
        val d = Difficulty.NORMAL
        val path = HopPath.of(l.charts, d)
        val hop = Hopper(path, Run(path.chart, d), d)
        var t = -4000f
        var started = Float.NaN
        while (t < l.manifest.durationMs) {
            hop.place(hop.ideal(t)); hop.step(t); hop.run.update(t)
            if (started.isNaN() && hop.run.fever(t)) started = t
            if (!started.isNaN() && t >= started + 900f) break
            t += 8f
        }
        check(hop.run.fever(t)) { "no fever" }
        shot("33-power-fever") { BoardAt(l, d, hop, t, moment = started to { b -> b.powered(Power.FEVER) }) }
    }

    /** The rewarded start by Play, with a video loaded. */
    @Test fun homeShieldStart() {
        Ads.pretendReady()
        shot("34-home-shield-start", 1200) { HomeScreen(onPlay = { _, _ -> }, onTab = {}) }
    }

    @Test fun saturnPlay() { val l = level(1); shot("25-orb-saturn") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 52000f, 40), 52000f, orb = OrbSkin.SATURN) } }
    @Test fun magmaPlay() { val l = downloaded(8); shot("26-orb-magma") { BoardAt(l, Difficulty.HARD, played(l, Difficulty.HARD, 98000f, 40), 98000f, orb = OrbSkin.MAGMA) } }
    @Test fun galaxyPlay() { val l = downloaded(6); shot("27-orb-galaxy") { BoardAt(l, Difficulty.NORMAL, played(l, Difficulty.NORMAL, 60000f, 40), 60000f, orb = OrbSkin.GALAXY) } }

    @Test fun aftershockPlay() = onlineBoard("19-aftershock-play", 5, Difficulty.NORMAL, 75000f)
    @Test fun miragePlay() = onlineBoard("20-mirage-play", 6, Difficulty.NORMAL, 85000f)
    @Test fun reactorPlay() = onlineBoard("21-reactor-hard", 7, Difficulty.HARD, 125000f)
    @Test fun eclipsePlay() = onlineBoard("22-eclipse-hard", 8, Difficulty.HARD, 131000f)
    @Test fun riptidePlay() = onlineBoard("35-riptide-play", 9, Difficulty.NORMAL, 131000f)
    @Test fun riptideOpening() = onlineBoard("36-riptide-opening", 9, Difficulty.HARD, 22000f)
    @Test fun skylinePlay() = onlineBoard("37-skyline-play", 10, Difficulty.NORMAL, 70000f)
    @Test fun skylineHard() = onlineBoard("38-skyline-hard", 10, Difficulty.HARD, 36000f)
    @Test fun redlinePlay() = onlineBoard("39-redline-play", 11, Difficulty.NORMAL, 62000f)
    @Test fun redlineHard() = onlineBoard("40-redline-hard", 11, Difficulty.HARD, 140000f)

    @Test fun levelsWithVoidOpen() { finishedLevel01(); shot("16-levels-void-open") { LevelsScreen(onOpen = {}, onTab = {}) } }

    @Test fun homeNextVoid() { finishedLevel01(); shot("17-home-next-void", 1200) { HomeScreen(onPlay = { _, _ -> }, onTab = {}) } }

    @Test fun voidLevelScreen() { level(2); shot("18-void-level", 1200) { LevelScreen(Campaign.level(2), onPlay = {}, onBack = {}) } }

    @Test fun settings() = shot("13-settings") { SettingsScreen(onCalibrate = {}, onTab = {}) }
}
