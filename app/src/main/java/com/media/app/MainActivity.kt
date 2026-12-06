package com.media.app

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat

// ============================================================================
//  HOPSODY - hop to the beat through living worlds. Every level is a world
//  and a performance.
//
//  One activity; the blueprint's flow: HOME, LEVEL_SELECTION, the level's
//  screen (PREPARING_LEVEL), PLAYING with its count-in and pause, RESULTS,
//  then replay, the next level or the campaign. The Player Hub and the
//  settings are a tab away.
// ============================================================================

class MainActivity : ComponentActivity() {
    private var launch by mutableStateOf<DebugLaunch?>(null)
    private lateinit var updates: Updates

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        var keep = true
        splash.setKeepOnScreenCondition { keep }
        window.decorView.postDelayed({ keep = false }, 600)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        super.onCreate(savedInstanceState)
        Sfx.init(this)
        // The worlds' postcards for the menus, made off the main thread.
        Thread({ WorldArt.warm(applicationContext) }, "postcards").start()
        // The online levels: what is downloaded, then the catalogue, fresh.
        Online.prepare(applicationContext)
        lifecycleScope.launch { Online.refresh(applicationContext) }
        Sfx.apply(Progress.get(this).settings)
        launch = DebugLaunch.from(intent)
        // A test driving the game sees no interstitials.
        if (launch != null) Ads.interstitials = false
        // Rewarded ads: the consent form where one is needed, then the first ad.
        Ads.start(this)
        // A newer version on Google Play: offered here (not when a test drives the game).
        updates = Updates(this)
        if (launch == null) updates.check()
        setContent {
            LightIcons()
            GameTheme {
                Box(Modifier.fillMaxSize().background(Ink.Ground)) { GameApp(launch, updates) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (launch == null) updates.resume()
    }

    override fun onDestroy() {
        updates.close()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        DebugLaunch.from(intent)?.let { launch = it; Ads.interstitials = false }
    }
}

@Composable
private fun LightIcons() {
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        val window = (view.context as Activity).window
        val c = WindowCompat.getInsetsController(window, view)
        c.isAppearanceLightStatusBars = false
        c.isAppearanceLightNavigationBars = false
    }
}

/**
 * Debug builds only: the emulator workflow's way in. Extras: "screen"
 * (home, levels, level, hub, settings, calibrate, play), "level" (1),
 * "diff" (easy, normal, hard), "autoplay", "pauseAt" (song ms), "loseAt"
 * (song ms: autoplay misses every tile from then until the run is lost).
 */
class DebugLaunch(val screen: String, val level: Int, val diff: Difficulty?, val autoplay: Boolean, val pauseAt: Float, val loseAt: Float, val stamp: Long) {
    companion object {
        fun from(i: Intent?): DebugLaunch? {
            if (!BuildConfig.DEBUG || i == null) return null
            val screen = i.getStringExtra("screen") ?: return null
            return DebugLaunch(
                screen, i.getIntExtra("level", 1),
                i.getStringExtra("diff")?.let { d -> Difficulty.entries.firstOrNull { it.name.equals(d, true) } },
                i.getBooleanExtra("autoplay", false),
                i.getFloatExtra("pauseAt", Float.NaN),
                i.getFloatExtra("loseAt", Float.NaN),
                System.nanoTime()
            )
        }
    }
}

private sealed interface Screen {
    class Tabbed(val tab: Tab) : Screen
    class Level(val level: CampaignLevel) : Screen
    class Play(val level: CampaignLevel, val diff: Difficulty, val n: Int, val autoplay: Boolean = false, val pauseAt: Float = Float.NaN, val loseAt: Float = Float.NaN) : Screen
    class Results(val outcome: Outcome) : Screen
    data object Calibrate : Screen
    /** The orb collection, and the tab to go back to. */
    class Orbs(val from: Tab) : Screen
}

@Composable
private fun GameApp(launch: DebugLaunch?, updates: Updates? = null) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    var plays by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf<Screen>(Screen.Tabbed(Tab.HOME)) }
    var handled by remember { mutableStateOf(0L) }

    if (launch != null && launch.stamp != handled) {
        handled = launch.stamp
        val l = Campaign.level(launch.level)
        screen = when (launch.screen) {
            "levels" -> Screen.Tabbed(Tab.LEVELS)
            "hub" -> Screen.Tabbed(Tab.HUB)
            "settings" -> Screen.Tabbed(Tab.SETTINGS)
            "calibrate" -> Screen.Calibrate
            "orbs" -> Screen.Orbs(Tab.HOME)
            "level" -> Screen.Level(l)
            "play" -> { plays++; progress.played(l.number); Screen.Play(l, launch.diff ?: progress.settings.difficulty, plays, launch.autoplay, launch.pauseAt, launch.loseAt) }
            else -> Screen.Tabbed(Tab.HOME)
        }
    }

    fun play(l: CampaignLevel, d: Difficulty) {
        plays++
        progress.played(l.number)
        screen = Screen.Play(l, d, plays)
    }
    fun tab(t: Tab) { screen = Screen.Tabbed(t) }

    // The menus' music: the last level's song; a level's screen plays its own;
    // the results bring it back once the stars are in. Off for a run.
    val musicLevel = when (val s = screen) {
        is Screen.Tabbed, is Screen.Orbs -> Campaign.levels.firstOrNull { it.number == progress.lastLevel && Campaign.here(it) } ?: Campaign.levels.first()
        is Screen.Level -> s.level
        is Screen.Results -> s.outcome.level.campaign
        else -> null
    }
    val track = remember(musicLevel) { musicLevel?.let { MenuTrack.of(context, it) } }
    MenuMusic(track, progress.settings.musicVolume, delayMs = if (screen is Screen.Results) 2600L else 0L)

    when (val s = screen) {
        is Screen.Tabbed -> {
            BackHandler(enabled = s.tab != Tab.HOME) { tab(Tab.HOME) }
            when (s.tab) {
                Tab.HOME -> HomeScreen(onPlay = { l, d -> play(l, d) }, onTab = ::tab, onOrbs = { screen = Screen.Orbs(Tab.HOME) })
                Tab.LEVELS -> LevelsScreen(onOpen = { screen = Screen.Level(it) }, onTab = ::tab)
                Tab.HUB -> HubScreen(onTab = ::tab, onOrbs = { screen = Screen.Orbs(Tab.HUB) })
                Tab.SETTINGS -> SettingsScreen(onCalibrate = { screen = Screen.Calibrate }, onTab = ::tab)
            }
        }
        is Screen.Level -> LevelScreen(s.level, onPlay = { d -> play(s.level, d) }, onBack = { tab(Tab.LEVELS) })
        is Screen.Play -> key(s.n) {
            PlayScreen(
                level = s.level, diff = s.diff,
                onFinish = { screen = Screen.Results(it) },
                onQuit = { screen = Screen.Level(s.level) },
                autoplay = s.autoplay, pauseAtMs = s.pauseAt, loseAtMs = s.loseAt
            )
        }
        is Screen.Results -> {
            BackHandler { tab(Tab.LEVELS) }
            // Leaving the results is the break between levels: now and then an interstitial (Ads.betweenLevels).
            fun onward(go: () -> Unit) {
                val a = context.activity()
                if (a == null || Ads.showing) go() else Ads.betweenLevels(a, go)
            }
            ResultsScreen(
                outcome = s.outcome,
                onReplay = { onward { play(s.outcome.level.campaign, s.outcome.diff) } },
                onNext = { onward { screen = Screen.Level(it) } },
                onLevels = { onward { tab(Tab.LEVELS) } }
            )
        }
        Screen.Calibrate -> CalibrateScreen(onBack = { tab(Tab.SETTINGS) })
        is Screen.Orbs -> OrbsScreen(onBack = { tab(s.from) })
    }
    // A downloaded update waits for the menus, never interrupting a run.
    if (updates != null && updates.ready && screen is Screen.Tabbed) {
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 84.dp, start = 16.dp, end = 16.dp), contentAlignment = Alignment.BottomCenter) {
            UpdateReady(onRestart = updates::restart)
        }
    }
}

@Composable
private fun UpdateReady(onRestart: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), accent = Ink.Good, padding = 12.dp, corner = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text("Update ready", style = Type.Strong)
                Text("Restart to play the new version.", style = Type.Small.copy(color = Ink.Dim))
            }
            GlowButton("Restart", height = 44.dp, colors = listOf(Color(0xFF10B981), Ink.Good), onClick = onRestart)
        }
    }
}
