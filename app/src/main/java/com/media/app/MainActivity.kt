package com.media.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ============================================================================
//  VIA - a rhythm game made of your own music
//
//  One activity, a handful of screens: home, play, results, options and the
//  tap test. Every song is a level, charted from what Via hears in it.
// ============================================================================

class MainActivity : ComponentActivity() {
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
        // Debug builds: "play" (an Original's slug) opens straight into it,
        // "autoplay" plays it by itself. The emulator workflow's way in.
        val launch = if (BuildConfig.DEBUG) intent?.getStringExtra("play")?.let { slug ->
            OriginalSong.entries.firstOrNull { it.slug == slug }?.let { o ->
                DebugLaunch(Library.originals.first { it.original == o }, intent.getBooleanExtra("autoplay", false))
            }
        } else null
        setContent {
            LightIcons()
            GameTheme {
                Box(Modifier.fillMaxSize().background(Ink.Ground)) { GameApp(launch) }
            }
        }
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

private class DebugLaunch(val song: Song, val autoplay: Boolean)

private sealed interface Screen {
    data object Home : Screen
    class Play(val song: Song, val diff: Difficulty, val daily: Boolean, val n: Int, val autoplay: Boolean = false) : Screen
    class Results(val outcome: Outcome) : Screen
    data object Options : Screen
    data object TapTest : Screen
}

@Composable
private fun GameApp(launch: DebugLaunch?) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    var screen by remember {
        mutableStateOf<Screen>(
            launch?.let { Screen.Play(it.song, progress.settings.difficulty, false, 0, it.autoplay) } ?: Screen.Home
        )
    }
    var library by remember { mutableStateOf<List<Song>>(emptyList()) }
    var scanned by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(Library.granted(context)) }
    var plays by remember { mutableStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun rescan() {
        allowed = Library.granted(context)
        scope.launch { library = Library.scan(context); scanned = true }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { rescan() }

    // The Originals are composed once, in the background, so the first play is instant.
    LaunchedEffect(Unit) {
        rescan()
        withContext(Dispatchers.Default) { Originals.prepareAll(context) }
    }
    // Songs added while away, and access granted in system settings, show on return.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) rescan() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    fun play(song: Song, diff: Difficulty, daily: Boolean) {
        plays++
        screen = Screen.Play(song, diff, daily, plays)
    }

    when (val s = screen) {
        Screen.Home -> HomeScreen(
            library = library,
            libraryScanned = scanned,
            libraryAllowed = allowed,
            onAllow = { ask.launch(Library.permission()) },
            onPlay = { song, daily -> play(song, progress.settings.difficulty, daily) },
            onSettings = { screen = Screen.Options }
        )
        is Screen.Play -> androidx.compose.runtime.key(s.n) {
            PlayScreen(
                song = s.song, diff = s.diff, daily = s.daily,
                onFinish = { screen = Screen.Results(it) },
                onQuit = { screen = Screen.Home },
                autoplay = s.autoplay
            )
        }
        is Screen.Results -> ResultsScreen(
            outcome = s.outcome,
            onAgain = { play(s.outcome.song, s.outcome.diff, false) },
            onHarder = { d ->
                val st = progress.settings
                progress.update(GameSettings(st.offsetMs, st.speed, st.haptics, st.effects, d))
                play(s.outcome.song, d, false)
            },
            onSongs = { screen = Screen.Home }
        )
        Screen.Options -> OptionsScreen(onBack = { screen = Screen.Home }, onCalibrate = { screen = Screen.TapTest })
        Screen.TapTest -> CalibrateScreen(onBack = { screen = Screen.Options })
    }
}
