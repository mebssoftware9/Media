package com.media.app

import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max

// ============================================================================
//  PLAY - one level, start to finish
//
//  PREPARING_LEVEL (the files, the track), COUNTDOWN (the lanes light one
//  by one, the count runs on the song's beat), PLAYING, PAUSED, the finale's
//  impact, then RESULTS. Leaving the app or an interruption pauses; Back
//  pauses and, paused, quits.
// ============================================================================

/** A finished run, for the results. */
class Outcome(val level: LoadedLevel, val diff: Difficulty, val run: Run, val reward: Reward)

/**
 * The song's level in a run: the tracks are mastered to full scale, so the
 * hits, the count and the finale need room on top or they would clip.
 */
private const val MUSIC_LEVEL = 0.70f

/** What the frame shows ahead of the clock: a frame reaches the screen about a vsync later. */
private const val VISUAL_LEAD_MS = 16L

@Composable
fun PlayScreen(
    level: CampaignLevel,
    diff: Difficulty,
    onFinish: (Outcome) -> Unit,
    onQuit: () -> Unit,
    /** Debug builds only: the game plays itself, for the emulator's screenshots. */
    autoplay: Boolean = false,
    /** Debug builds only: pause by itself at this song time, ms. */
    pauseAtMs: Float = Float.NaN
) {
    val context = LocalContext.current
    val audio = remember { GameAudio(context) }
    DisposableEffect(Unit) { onDispose { audio.release() } }
    var loaded by remember { mutableStateOf<LoadedLevel?>(null) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(level, diff) {
        try {
            val l = Levels.load(context, level)
            if (l == null || l.charts[diff] == null) { failed = true; return@LaunchedEffect }
            loaded = l
            audio.load(l.audio)
            var waited = 0
            while (!audio.ready && waited < 200) { delay(50); waited++ }
            if (!audio.ready) { failed = true; return@LaunchedEffect }
            ready = true
            Log.i("Hopsody", "ready: ${level.title}, ${diff.label}, ${l.charts[diff]!!.notes.size} notes")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Hopsody", "could not load level ${level.code}", e)
            failed = true
        }
    }
    BackHandler(enabled = !ready) { onQuit() }

    val l = loaded
    if (l == null || !ready) {
        Preparing(level, diff, failed, onQuit)
    } else {
        key(attempt) {
            BoardView(l, diff, audio, onFinish, onQuit, onRestart = { attempt++ }, autoplay = autoplay, pauseAtMs = pauseAtMs)
        }
    }
}

@Composable
private fun Preparing(level: CampaignLevel, diff: Difficulty, failed: Boolean, onQuit: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "prep").animateFloat(0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "prep")
    Box(Modifier.fillMaxSize().background(Ink.Ground), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Label("Level ${level.code}", color = Ink.ElectricBright, style = Type.LabelBig)
            Spacer(Modifier.height(8.dp))
            Text(level.title.uppercase(), style = Type.Hero.copy(letterSpacing = 0.04.em))
            Spacer(Modifier.height(6.dp))
            Label(diff.label, color = Ink.difficulty(diff))
            Spacer(Modifier.height(28.dp))
            if (failed) {
                Text("This level could not be loaded.", style = Type.Small.copy(color = Ink.Dim))
                Spacer(Modifier.height(16.dp))
                GhostButton("Back", onClick = onQuit)
            } else {
                Label("Preparing the stage", color = Ink.Dim, modifier = Modifier.alpha(pulse))
            }
        }
    }
}

@Composable
private fun BoardView(
    level: LoadedLevel,
    diff: Difficulty,
    audio: GameAudio,
    onFinish: (Outcome) -> Unit,
    onQuit: () -> Unit,
    onRestart: () -> Unit,
    autoplay: Boolean,
    pauseAtMs: Float
) {
    val context = LocalContext.current
    val view = LocalView.current
    val progress = remember { Progress.get(context) }
    val settings = remember { progress.settings }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val chart = level.charts.getValue(diff)
    val run = remember { Run(chart, diff) }
    val board = remember {
        Board(level.manifest, chart, run, level.bands, settings, diff, density.density, measurer, !progress.profile.seenHowTo)
    }
    val auto = remember { AutoPlayer() }
    var tick by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    var autoPaused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val offset = settings.offsetMs.toDouble()
    // The bars stay: hiding them makes Android lay its "Viewing full screen"
    // panel over the board the first time, in the player's first level.
    val topInset = max(WindowInsets.statusBars.getTop(density), WindowInsets.displayCutout.getTop(density)).toFloat()
    val bottomInset = WindowInsets.navigationBars.getBottom(density).toFloat()

    val duck = remember { floatArrayOf(0f) }
    remember {
        Sfx.apply(settings)
        board.onCue = { c ->
            when (c) {
                Board.Cue.COUNT -> Sfx.play(Sound.COUNT)
                Board.Cue.GO -> Sfx.play(Sound.GO)
                Board.Cue.MILESTONE -> Sfx.play(Sound.MILESTONE)
                Board.Cue.MILESTONE_BIG -> Sfx.play(Sound.MILESTONE_BIG)
                Board.Cue.FINALE -> Sfx.play(Sound.FINALE)
                Board.Cue.FULL_COMBO -> Sfx.play(Sound.FULL_COMBO)
            }
        }
        run.onEvent = { e ->
            board.onEvent(e)
            // The hit's sound, the moment it is judged (a press, or a note let go by).
            if (e.hold) Sfx.play(Sound.HOLD_DONE)
            else Sfx.play(Sound.hit(e.judgement), gapMs = if (e.judgement == Judgement.MISS) 90L else 25L)
            if (e.judgement == Judgement.MISS) duck[0] = 1f
            if (settings.haptics && e.judgement != Judgement.MISS && !e.hold) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        0
    }

    fun nowSong() = (audio.songMsAt(android.os.SystemClock.uptimeMillis()) - offset).toFloat()

    fun pauseNow() {
        if (finished || paused) return
        audio.pause()
        for (l in 0 until 4) if (board.down[l]) { board.release(l); run.release(l, nowSong()) }
        paused = true
        countdown = 0
    }

    fun finish() {
        if (finished) return
        finished = true
        audio.pause()
        run.finish()
        Log.i("Hopsody", "finished: ${level.campaign.title}, score ${run.score}, accuracy ${"%.3f".format(run.finalAccuracy)}, max combo ${run.maxCombo}")
        val reward = progress.record(level.campaign.number, run, diff, completed = true)
        progress.sawHowTo()
        onFinish(Outcome(level, diff, run, reward))
    }

    // The count-in: from the lanes' reveal, four beats before the first beat.
    LaunchedEffect(Unit) {
        val first = chart.notes.firstOrNull()?.timeMs ?: 0f
        val lead = max(max(1600.0, board.lookMs + 1000.0 - first), -board.countStartMs + 3.2 * level.manifest.beatMs)
        withFrameNanos { ns -> audio.start(-lead, ns / 1_000_000L) }
    }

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
                if (autoplay) auto.play(chart, run, board, judgeNow)
                run.update(judgeNow)
                board.step(dt, showNow, audio.state == GameAudio.State.PLAYING)
                tick = ns
                duck[0] = max(0f, duck[0] - dt / 0.35f)
                val end = chart.lastMs
                val fade = if (judgeNow > end + 1200f) 1f - (judgeNow - end - 1200f) / 1400f else 1f
                // The finale's impact punches through: the song steps back under it.
                val impactDuck = if (board.impactAt.isNaN()) 1f else 0.6f
                audio.setVolume(MUSIC_LEVEL * impactDuck * fade * (1f - 0.4f * duck[0]))
                if (audio.interrupted) pauseNow()
                if (!pauseAtMs.isNaN() && !autoPaused && judgeNow >= pauseAtMs) { autoPaused = true; pauseNow() }
                val impact = board.impactAt
                if ((!impact.isNaN() && showNow - impact > 2000f) || (audio.ended && judgeNow > end)) finish()
            }
        }
    }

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
            if (!board.laidOut(size.width, size.height, topInset, bottomInset)) board.layout(size.width, size.height, topInset, bottomInset)
            val now = (audio.songMsAt(tick / 1_000_000L + VISUAL_LEAD_MS) - offset).toFloat()
            board.draw(this, now)
        }
        Hud(level, diff, run, chart, tick, nowMs = { (audio.songMsAt(tick / 1_000_000L) - offset).toFloat() }, onPause = { pauseNow() })
        if (paused && countdown == 0) {
            PauseCard(
                level, diff, run, nowSong(), chart,
                onResume = { countdown = 3 },
                onRestart = { audio.pause(); onRestart() },
                onQuit = onQuit
            )
        }
        if (countdown > 0) {
            Text(countdown.toString(), style = Type.Display.copy(fontSize = 96.sp, color = Color.White), modifier = Modifier.align(Alignment.Center))
            LaunchedEffect(countdown) {
                Sfx.play(Sound.COUNT)
                delay(450)
                if (countdown == 1) {
                    countdown = 0
                    scope.launch {
                        withFrameNanos { ns -> audio.resume(ns / 1_000_000L) }
                        paused = false
                    }
                } else countdown--
            }
        }
    }
}

/** The blueprint's HUD: the level and difficulty, progress and time, score, accuracy, the four counts, pause. */
@Composable
internal fun Hud(level: LoadedLevel, diff: Difficulty, run: Run, chart: Chart, tick: Long, nowMs: () -> Float, onPause: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val follow = tick
    val total = level.manifest.durationMs
    val now = nowMs().coerceIn(0f, total)
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LevelEmblem(level.campaign, size = 40.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(level.campaign.title.uppercase(), style = Type.Strong.copy(fontWeight = FontWeight(900), letterSpacing = 0.08.em))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(diff.label.uppercase(), style = Type.Label.copy(color = Ink.difficulty(diff)))
                    Text("  ·  ${level.manifest.songTitle}", style = Type.Small.copy(fontSize = 11.sp, color = Ink.Dim), maxLines = 1)
                }
            }
            RoundIcon(Icons.Rounded.Pause, "Pause", size = 42.dp, onClick = onPause)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(durationText(now.toLong()), style = Type.Label.copy(color = Ink.Dim))
            Spacer(Modifier.width(8.dp))
            Meter(now / total, Modifier.weight(1f), height = 4.dp)
            Spacer(Modifier.width(8.dp))
            Text(durationText(total.toLong()), style = Type.Label.copy(color = Ink.Dim))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Label("Score", color = Ink.Faint)
                Text(scoreText(run.score), style = Type.NumberBig.copy(fontSize = 26.sp))
            }
            Column(horizontalAlignment = Alignment.End) {
                Label("Accuracy", color = Ink.Faint)
                Text("%.2f%%".format(run.accuracy * 100f), style = Type.Number.copy(fontSize = 20.sp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Count("P", run.perfect, Ink.Gold)
            Count("GR", run.great, Ink.ElectricBright)
            Count("GD", run.good, Ink.Good)
            Count("M", run.miss, Ink.Bad)
            Spacer(Modifier.weight(1f))
            Text("MAX ${run.maxCombo}", style = Type.Label.copy(color = Ink.Dim))
        }
    }
}

@Composable
private fun Count(tag: String, n: Int, c: Color) {
    Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tag, style = Type.Label.copy(color = c, fontSize = 10.sp))
        Spacer(Modifier.width(4.dp))
        Text("$n", style = Type.Small.copy(fontWeight = FontWeight(800), color = Ink.Text))
    }
}

@Composable
internal fun PauseCard(level: LoadedLevel, diff: Difficulty, run: Run, nowMs: Float, chart: Chart, onResume: () -> Unit, onRestart: () -> Unit, onQuit: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xCC02040C), Color(0xEE02040C)))).pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        },
        contentAlignment = Alignment.Center
    ) {
        Panel(Modifier.widthIn(max = 360.dp).fillMaxWidth().padding(24.dp), padding = 22.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Label("Level ${level.campaign.code} · ${diff.label}", color = Ink.ElectricBright, style = Type.LabelBig)
                Text("PAUSED", style = Type.Hero.copy(letterSpacing = 0.12.em))
                Column(Modifier.fillMaxWidth()) {
                    Meter((nowMs / level.manifest.durationMs).coerceIn(0f, 1f), Modifier.fillMaxWidth(), height = 5.dp)
                    Spacer(Modifier.height(6.dp))
                    Row {
                        Text(durationText(nowMs.toLong().coerceAtLeast(0)), style = Type.Label.copy(color = Ink.Dim))
                        Spacer(Modifier.weight(1f))
                        Text(durationText(level.manifest.durationMs.toLong()), style = Type.Label.copy(color = Ink.Dim))
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Label("Score", color = Ink.Faint)
                        Text(scoreText(run.score), style = Type.Number)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Label("Accuracy", color = Ink.Faint)
                        Text("%.1f%%".format(run.accuracy * 100f), style = Type.Number)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Label("Combo", color = Ink.Faint)
                        Text("${run.combo}", style = Type.Number)
                    }
                }
                Spacer(Modifier.height(4.dp))
                GlowButton("Resume", Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow, onClick = onResume)
                GhostButton("Restart", Modifier.fillMaxWidth(), icon = Icons.Rounded.Replay, onClick = onRestart)
                GhostButton("Quit level", Modifier.fillMaxWidth(), icon = Icons.AutoMirrored.Rounded.ExitToApp, onClick = onQuit)
            }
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
                board.release(l); run.release(l, now); releaseAt[l] = -1f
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
