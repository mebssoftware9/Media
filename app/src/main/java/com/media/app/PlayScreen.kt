package com.media.app

import android.app.Activity
import android.content.ContextWrapper
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

// ============================================================================
//  PLAY - one song, start to finish
//
//  Loads (listens to the song the first time, a few seconds; at once after),
//  counts in, plays, and hands the run to the results. Pauses itself when
//  the app goes to the background or the music is interrupted; Back pauses
//  and, paused, quits.
// ============================================================================

/** A finished run, for the results. */
class Outcome(
    val song: Song,
    val diff: Difficulty,
    val run: Run,
    val reward: Reward,
    val look: Look,
    val chart: Chart
)

private class Loaded(val chart: Chart, val look: Look, val shape: SoundShape?)

/** What the frame shows ahead of the clock: a frame reaches the screen about a vsync later. */
private const val VISUAL_LEAD_MS = 16L

@Composable
fun PlayScreen(
    song: Song,
    diff: Difficulty,
    daily: Boolean,
    onFinish: (Outcome) -> Unit,
    onQuit: () -> Unit,
    /** Debug builds only: the game plays itself, for the emulator's screenshots. */
    autoplay: Boolean = false
) {
    val context = LocalContext.current
    val audio = remember { GameAudio(context) }
    DisposableEffect(Unit) { onDispose { audio.release() } }
    var look by remember { mutableStateOf<Look?>(null) }
    var loaded by remember { mutableStateOf<Loaded?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(song, diff) {
        // A file that cannot be decoded or read says so; it never takes the app down.
        try {
            val lk = Covers.look(context, song)
            look = lk
            val chart = Levels.chart(context, song, diff)
            if (chart == null) { failed = true; return@LaunchedEffect }
            audio.load(song.playableUri(context))
            var waited = 0
            while (!audio.ready && waited < 200) { delay(50); waited++ }
            if (!audio.ready) { failed = true; return@LaunchedEffect }
            loaded = Loaded(chart, lk, Levels.shape(context, song))
            Log.i("Via", "ready: ${song.title}, ${diff.label}, ${chart.notes.size} notes")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Via", "could not load ${song.title}", e)
            failed = true
        }
    }
    BackHandler(enabled = loaded == null) { onQuit() }

    val l = loaded
    if (l == null) {
        LoadingView(song, look, failed, onQuit)
    } else {
        key(attempt) {
            BoardView(
                song = song, diff = diff, daily = daily, loaded = l, audio = audio,
                onFinish = onFinish, onQuit = onQuit, onRestart = { attempt++ }, autoplay = autoplay
            )
        }
    }
}

@Composable
private fun LoadingView(song: Song, look: Look?, failed: Boolean, onQuit: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "listen").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "listen"
    )
    Box(Modifier.fillMaxSize().background(Ink.Ground), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            val img = look?.image
            if (img != null) {
                Image(
                    img, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(168.dp).clip(RoundedCornerShape(18.dp))
                )
            } else {
                Box(Modifier.size(168.dp).clip(RoundedCornerShape(18.dp)).background(Ink.Card))
            }
            Spacer(Modifier.height(24.dp))
            Text(song.title, style = Type.Section, textAlign = TextAlign.Center, maxLines = 2)
            Spacer(Modifier.height(6.dp))
            if (failed) {
                Text("This song could not be read. Try another.", style = Type.Small.copy(color = Ink.Dim), textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                PillButton("Back", primary = true, onClick = onQuit)
            } else {
                Text(
                    if (song.original != null) "Tuning up…" else "Listening to the song…",
                    style = Type.Small.copy(color = Ink.Dim), modifier = Modifier.alpha(pulse)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BoardView(
    song: Song,
    diff: Difficulty,
    daily: Boolean,
    loaded: Loaded,
    audio: GameAudio,
    onFinish: (Outcome) -> Unit,
    onQuit: () -> Unit,
    onRestart: () -> Unit,
    autoplay: Boolean
) {
    val context = LocalContext.current
    val view = LocalView.current
    val progress = remember { Progress.get(context) }
    val settings = remember { progress.settings }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val run = remember { Run(loaded.chart, diff) }
    val board = remember {
        Board(
            loaded.chart, run, loaded.look, loaded.shape, settings, diff,
            progress.best(song, diff), density.density, measurer, !progress.profile.seenHowTo
        )
    }
    val auto = remember { AutoPlayer() }
    var tick by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val offset = settings.offsetMs.toDouble()
    // Measured as if the bars were showing, so nothing moves when they hide.
    val topInset = max(
        WindowInsets.statusBarsIgnoringVisibility.getTop(density), WindowInsets.displayCutout.getTop(density)
    ).toFloat()
    val bottomInset = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density).toFloat()
    FullScreen(view)

    val duck = remember { floatArrayOf(0f) }
    remember {
        run.onEvent = { e ->
            board.onEvent(e)
            if (e.judgement == Judgement.MISS) duck[0] = 1f
            if (settings.haptics && e.judgement != Judgement.MISS && !e.hold) {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
        0
    }

    fun pauseNow() {
        if (finished || paused) return
        audio.pause()
        for (l in 0 until 4) if (board.down[l]) { board.release(l); run.release(l, (audio.songMsAt(0) - offset).toFloat()) }
        paused = true
        countdown = 0
    }

    fun finish() {
        if (finished) return
        finished = true
        audio.pause()
        run.finish()
        Log.i("Via", "finished: ${song.title}, score ${run.score}, accuracy ${"%.3f".format(run.finalAccuracy)}, max combo ${run.maxCombo}")
        val reward = progress.record(song, run, diff, daily)
        progress.sawHowTo()
        onFinish(Outcome(song, diff, run, reward, loaded.look, loaded.chart))
    }

    // Count in: enough lead for the first notes to fall the whole way.
    LaunchedEffect(Unit) {
        val first = loaded.chart.notes.firstOrNull()?.timeMs ?: 0f
        val lead = max(1600.0, board.lookMs + 1000.0 - first)
        withFrameNanos { ns -> audio.start(-lead, ns / 1_000_000L) }
    }

    // The frame loop: clock, judging, world, picture.
    LaunchedEffect(paused, finished) {
        if (paused || finished) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { ns ->
                val nowUp = ns / 1_000_000L
                val dt = if (last == 0L) 0f else ((ns - last) / 1e9f).coerceIn(0f, 0.05f)
                last = ns
                audio.frame(nowUp)
                val judgeNow = (audio.songMsAt(nowUp) - offset).toFloat()
                val showNow = (audio.songMsAt(nowUp + VISUAL_LEAD_MS) - offset).toFloat()
                if (autoplay) auto.play(loaded.chart, run, board, judgeNow)
                run.update(judgeNow)
                board.step(dt, showNow, audio.state == GameAudio.State.PLAYING)
                tick = ns
                // A miss dips the music for a moment: the song falters with you.
                duck[0] = max(0f, duck[0] - dt / 0.35f)
                val end = loaded.chart.lastMs
                val fade = if (judgeNow > end + 800f) 1f - (judgeNow - end - 800f) / 1400f else 1f
                audio.setVolume(fade * (1f - 0.4f * duck[0]))
                if (audio.interrupted) pauseNow()
                if (judgeNow > end + 2200f || (audio.ended && judgeNow > end)) finish()
                if (!board.failedAt.isNaN() && showNow - board.failedAt > 1600f) finish()
            }
        }
    }

    // Leaving the app pauses; so does Back. Back again, paused, quits.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) pauseNow() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    BackHandler(enabled = !finished) { if (paused) onQuit() else pauseNow() }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize().background(Ink.Ground)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(board) {
                    val lanes = HashMap<Long, Int>()
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            for (c in ev.changes) {
                                if (c.changedToDownIgnoreConsumed()) {
                                    val lane = board.laneAt(c.position.x)
                                    lanes[c.id.value] = lane
                                    if (!paused && !finished) {
                                        board.press(lane)
                                        run.press(lane, (audio.songMsAt(c.uptimeMillis) - offset).toFloat())
                                    }
                                    c.consume()
                                } else if (c.changedToUpIgnoreConsumed()) {
                                    val lane = lanes.remove(c.id.value) ?: continue
                                    if (lanes.values.none { it == lane }) {
                                        board.release(lane)
                                        run.release(lane, (audio.songMsAt(c.uptimeMillis) - offset).toFloat())
                                    }
                                    c.consume()
                                }
                            }
                        }
                    }
                }
        ) {
            if (tick < 0L) return@Canvas
            // Insets arrive a frame or two after the first draw: lay out again when they do.
            if (!board.laidOut(size.width, size.height, topInset, bottomInset)) board.layout(size.width, size.height, topInset, bottomInset)
            val now = (audio.songMsAt(tick / 1_000_000L + VISUAL_LEAD_MS) - offset).toFloat()
            board.draw(this, now)
        }
        IconButton(
            onClick = { pauseNow() },
            modifier = Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
                .padding(top = 6.dp, end = 6.dp)
        ) {
            Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = Ink.Text.copy(alpha = 0.8f))
        }
        if (paused && countdown == 0) {
            PauseCard(
                song = song,
                onResume = { countdown = 3 },
                onRestart = {
                    audio.pause()
                    onRestart()
                },
                onQuit = onQuit
            )
        }
        if (countdown > 0) {
            Text(
                countdown.toString(), style = Type.Hero.copy(color = Color.White),
                modifier = Modifier.align(Alignment.Center)
            )
            LaunchedEffect(countdown) {
                delay(420)
                if (countdown == 1) {
                    countdown = 0
                    scope.launch {
                        withFrameNanos { ns -> audio.resume(ns / 1_000_000L) }
                        paused = false
                    }
                } else {
                    countdown--
                }
            }
        }
    }
}

@Composable
private fun PauseCard(song: Song, onResume: () -> Unit, onRestart: () -> Unit, onQuit: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        },
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.widthIn(max = 320.dp).fillMaxWidth().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Paused", style = Type.Title)
            Text(song.title, style = Type.Small.copy(color = Ink.Dim), maxLines = 1)
            Spacer(Modifier.height(8.dp))
            PillButton("Resume", primary = true, onClick = onResume, modifier = Modifier.fillMaxWidth())
            PillButton("Restart", onClick = onRestart, modifier = Modifier.fillMaxWidth())
            PillButton("Quit", onClick = onQuit, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Plays every note on time: debug builds only, so the emulator can show a run. */
private class AutoPlayer {
    private var next = 0
    private val releaseAt = FloatArray(4) { -1f }

    fun play(chart: Chart, run: Run, board: Board, now: Float) {
        val notes = chart.notes
        for (l in 0 until 4) {
            if (releaseAt[l] >= 0f && now >= releaseAt[l]) {
                board.release(l)
                run.release(l, now)
                releaseAt[l] = -1f
            }
        }
        while (next < notes.size && notes[next].timeMs <= now) {
            val n = notes[next]
            board.press(n.lane)
            run.press(n.lane, n.timeMs)
            releaseAt[n.lane] = if (n.hold) n.endMs else n.timeMs + 60f
            next++
        }
    }
}

/**
 * While a song plays, the status and navigation bars are hidden: nothing to
 * read but the board, and a swipe from an edge in the middle of a run only
 * peeks at the bars instead of leaving the game.
 */
@Composable
private fun FullScreen(view: View) {
    DisposableEffect(view) {
        var c = view.context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        val window = (c as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
