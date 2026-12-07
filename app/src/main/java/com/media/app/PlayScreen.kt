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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

// ============================================================================
//  PLAY - one level, start to finish
//
//  PREPARING_LEVEL (the files, the track, the world's painted layers),
//  COUNTDOWN (the world draws into view, the orb bounces on its platform
//  while the count runs on the song's beat), PLAYING (a finger dragged
//  anywhere steers the orb from tile to tile), PAUSED, the finale's impact,
//  then RESULTS. Leaving the app or an interruption pauses; Back pauses and,
//  paused, quits. Missed tiles drain the run's life: at none the orb falls
//  and the run is LOST (LoseScreen.kt), to be taken up again after an ad.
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

/** Columns the orb moves for a drag of one column's width on screen: a little more than one, so a thumb need not travel far. */
private const val STEER = 1.25f

@Composable
fun PlayScreen(
    level: CampaignLevel,
    diff: Difficulty,
    onFinish: (Outcome) -> Unit,
    onQuit: () -> Unit,
    /** Debug builds only: the game plays itself, for the emulator's screenshots. */
    autoplay: Boolean = false,
    /** Debug builds only: pause by itself at this song time, ms. */
    pauseAtMs: Float = Float.NaN,
    /** Debug builds only: autoplay steers away from every tile from this song time, ms, until the run is lost. */
    loseAtMs: Float = Float.NaN
) {
    val context = LocalContext.current
    val audio = remember { GameAudio(context) }
    DisposableEffect(Unit) { onDispose { audio.release() } }
    var loaded by remember { mutableStateOf<LoadedLevel?>(null) }
    var art by remember { mutableStateOf<WorldArt?>(null) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(level, diff) {
        try {
            val l = Levels.load(context, level)
            if (l == null || l.charts[diff] == null) { failed = true; return@LaunchedEffect }
            loaded = l
            art = withContext(Dispatchers.IO) { WorldArt.load(context, World.of(l.manifest.worldId)) }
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
            BoardView(l, art, diff, audio, onFinish, onQuit, onRestart = { attempt++ }, autoplay = autoplay, pauseAtMs = pauseAtMs, loseAtMs = loseAtMs)
        }
    }
}

@Composable
private fun Preparing(level: CampaignLevel, diff: Difficulty, failed: Boolean, onQuit: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "prep").animateFloat(0.35f, 1f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "prep")
    Box(Modifier.fillMaxSize().background(Ink.Ground), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Label("Level ${level.code}", color = Ink.Cyan, style = Type.LabelBig)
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
    art: WorldArt?,
    diff: Difficulty,
    audio: GameAudio,
    onFinish: (Outcome) -> Unit,
    onQuit: () -> Unit,
    onRestart: () -> Unit,
    autoplay: Boolean,
    pauseAtMs: Float,
    loseAtMs: Float
) {
    val context = LocalContext.current
    /** A break after a fall: an interstitial if one is due (Ads.atBreak), then [go]. */
    fun atBreak(go: () -> Unit) {
        val a = context.activity()
        if (a == null) go() else Ads.atBreak(a, go)
    }
    val view = LocalView.current
    val progress = remember { Progress.get(context) }
    val settings = remember { progress.settings }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    // The level's chart as a path of tiles; the run scores the tiles.
    val path = remember { HopPath.of(level.charts, diff) }
    val chart = path.chart
    // A run started after the rewarded "Start with 2 shields" (Progress.shieldBoost) holds both.
    val run = remember { Run(chart, diff).also { if (!autoplay && progress.takeShieldBoost()) repeat(Run.MAX_SHIELDS) { _ -> it.giveShield() } } }
    val hopper = remember { Hopper(path, run, diff) }
    val board = remember {
        Board(level.manifest, hopper, level.bands, settings, diff, density.density, measurer, !progress.profile.seenHowTo, art, progress.orb)
    }
    val auto = remember { AutoSteer(hopper) }
    var tick by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var finished by remember { mutableStateOf(false) }
    var autoPaused by remember { mutableStateOf(false) }
    /** The run was lost and the orb has fallen away: the lose screen is up. */
    var lostShown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val offset = settings.offsetMs.toDouble()
    // The bars stay: hiding them makes Android lay its "Viewing full screen"
    // panel over the board the first time, in the player's first level.
    val topInset = max(WindowInsets.statusBars.getTop(density), WindowInsets.displayCutout.getTop(density)).toFloat()
    val bottomInset = WindowInsets.navigationBars.getBottom(density).toFloat()

    val duck = remember { floatArrayOf(0f) }
    remember {
        Sfx.apply(settings)
        hopper.onLand = { p, j -> board.landed(p, j) }
        board.onCue = { c ->
            when (c) {
                Board.Cue.COUNT -> Sfx.play(Sound.COUNT)
                Board.Cue.GO -> Sfx.play(Sound.GO)
                Board.Cue.MILESTONE -> Sfx.play(Sound.MILESTONE)
                Board.Cue.MILESTONE_BIG -> Sfx.play(Sound.MILESTONE_BIG)
                Board.Cue.FINALE -> Sfx.play(Sound.FINALE)
                Board.Cue.FULL_COMBO -> Sfx.play(Sound.FULL_COMBO)
                Board.Cue.SHIELD -> Sfx.play(Sound.MILESTONE)
                Board.Cue.FEVER -> Sfx.play(Sound.MILESTONE_BIG)
                Board.Cue.SAVED -> Sfx.play(Sound.STAR)
            }
        }
        run.onPower = { p ->
            board.powered(p)
            if (settings.haptics && p == Power.SAVED) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        run.onEvent = { e ->
            board.onEvent(e)
            // No sound on a landing (it fought the song); a miss dips the music a little.
            if (e.judgement == Judgement.MISS && !e.saved) duck[0] = 1f
            if (settings.haptics && e.judgement != Judgement.MISS && !e.hold) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        0
    }

    fun nowSong() = (audio.songMsAt(android.os.SystemClock.uptimeMillis()) - offset).toFloat()

    fun pauseNow() {
        if (finished || paused || run.lost) return
        audio.pause()
        paused = true
        countdown = 0
    }

    fun finish() {
        if (finished || run.lost) return
        finished = true
        audio.pause()
        run.finish()
        Log.i("Hopsody", "finished: ${level.campaign.title}, score ${run.score}, accuracy ${"%.3f".format(run.finalAccuracy)}, max combo ${run.maxCombo}")
        val reward = progress.record(level.campaign.number, run, diff, completed = true)
        progress.sawHowTo()
        onFinish(Outcome(level, diff, run, reward))
    }

    /** The run is lost: the orb drops through the path as the song fades. */
    fun lose() {
        hopper.fall(run.lostAtMs)
        board.fell()
        Sfx.play(Sound.FALL)
        if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        Log.i("Hopsody", "lost: ${level.campaign.title}, at ${run.lostAtMs.toInt()} ms, score ${run.score}")
    }

    /**
     * Takes the lost run up again at take-up point [r] (Hopper.takeUpPoints):
     * the score and combo it had there, the orb carried in along the tiles
     * before it, the song from a few beats before the player has it again.
     */
    fun takeUp(r: Int) {
        val handBack = path.pads[r - 1].timeMs
        run.rewind(path.pads[r].timeMs)
        hopper.resumeAt(r)
        board.rewound(handBack)
        duck[0] = 0f
        Log.i("Hopsody", "taken up: tile $r, ${handBack.toInt()} ms, continue ${run.continues}")
        val from = handBack + offset - max(4.0 * level.manifest.beatMs, 1800.0)
        scope.launch {
            withFrameNanos { ns -> audio.start(from, ns / 1_000_000L) }
            lostShown = false
        }
    }

    // The count-in: from the world drawing into view, four beats before the first beat.
    LaunchedEffect(Unit) {
        val first = chart.notes.firstOrNull()?.timeMs ?: 0f
        val lead = max(max(1600.0, board.lookMs + 1000.0 - first), -board.countStartMs + 3.2 * level.manifest.beatMs)
        withFrameNanos { ns -> audio.start(-lead, ns / 1_000_000L) }
    }

    LaunchedEffect(paused, finished, lostShown) {
        if (paused || finished || lostShown) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { ns ->
                val nowUp = ns / 1_000_000L
                val dt = if (last == 0L) 0f else ((ns - last) / 1e9f).coerceIn(0f, 0.05f)
                last = ns
                audio.frame(nowUp)
                val judgeNow = (audio.songMsAt(nowUp) - offset).toFloat()
                val showNow = (audio.songMsAt(nowUp + VISUAL_LEAD_MS) - offset).toFloat()
                if (!run.lost) {
                    if (autoplay && !loseAtMs.isNaN() && judgeNow >= loseAtMs && run.continues == 0) steerAway(hopper, judgeNow)
                    else if (autoplay) auto.play(judgeNow)
                    hopper.step(judgeNow)
                    run.update(judgeNow)
                    if (run.lost) lose()
                }
                board.step(dt, showNow, audio.state == GameAudio.State.PLAYING)
                tick = ns
                duck[0] = max(0f, duck[0] - dt / 0.35f)
                val end = chart.lastMs
                val fade = if (judgeNow > end + 1200f) 1f - (judgeNow - end - 1200f) / 1400f else 1f
                // The finale's impact punches through: the song steps back under it.
                val impactDuck = if (board.impactAt.isNaN()) 1f else 0.6f
                // Lost: the song falls away with the orb.
                val falling = if (run.lost) (1f - (judgeNow - run.lostAtMs) / 900f).coerceIn(0f, 1f) else 1f
                audio.setVolume(MUSIC_LEVEL * impactDuck * fade * falling * (1f - 0.4f * duck[0]))
                if (run.lost && judgeNow - run.lostAtMs > 1400f) { audio.pause(); lostShown = true }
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
    BackHandler(enabled = !finished) { if (paused || run.lost) onQuit() else pauseNow() }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize().background(Ink.Ground)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(board) {
                    // One finger steers: dragged across, the orb follows. A
                    // second finger takes over when the first lifts.
                    var id = -1L
                    var lastX = 0f
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            for (c in ev.changes) {
                                if (c.changedToDownIgnoreConsumed()) {
                                    if (id == -1L) { id = c.id.value; lastX = c.position.x }
                                    c.consume()
                                } else if (c.id.value == id) {
                                    if (c.pressed) {
                                        val dx = c.position.x - lastX
                                        lastX = c.position.x
                                        // At the move's own time: a landing before it is judged where the orb was.
                                        if (!paused && !finished && !autoplay && !run.lost) hopper.steer(dx / board.unit * STEER, (audio.songMsAt(c.uptimeMillis) - offset).toFloat())
                                    } else {
                                        val other = ev.changes.firstOrNull { it.pressed && it.id.value != id }
                                        id = other?.id?.value ?: -1L
                                        if (other != null) lastX = other.position.x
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
        if (lostShown) {
            val points = remember(run.continues) { hopper.takeUpPoints(run.lostAtMs) }
            val times = remember(points) { FloatArray(points.size) { path.pads[points[it]].timeMs } }
            LoseCard(
                level, diff, run.lostAtMs, times,
                initial = points.indexOf(hopper.takeUpDefault(points, run.lostAtMs)),
                onTryAgain = { takeUp(points[it]) },
                // After a fall, Restart and Quit are a break: now and then an interstitial first.
                onRestart = { audio.pause(); atBreak { onRestart() } },
                onQuit = { atBreak(onQuit) }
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

/** Debug: the orb kept away from every tile, so the run is lost in a few seconds. */
private fun steerAway(hopper: Hopper, now: Float) {
    hopper.place(if (hopper.ideal(now) > 0f) -Hopper.LIMIT else Hopper.LIMIT)
}

/** Over the run: pause and the score on the left, the stars being earned in the middle, the combo on the right. */
@Composable
internal fun Hud(level: LoadedLevel, diff: Difficulty, run: Run, chart: Chart, tick: Long, nowMs: () -> Float, onPause: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val follow = tick
    val total = level.manifest.durationMs
    val now = nowMs().coerceIn(0f, total)
    val shadow = Shadow(Color(0xE60A0420), Offset(0f, 2f), 10f)
    // A soft shade at the top keeps the numbers readable over a bright sky or moon.
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color(0x990A0420), 0.65f to Color(0x400A0420), 1f to Color.Transparent))
            .statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoundIcon(Icons.Rounded.Pause, "Pause", size = 44.dp, onClick = onPause)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(min = 76.dp)) {
            Text("SCORE", style = Type.Label.copy(color = Color.White.copy(alpha = 0.9f), fontSize = 10.sp, shadow = shadow))
            Text(scoreText(run.score), style = Type.NumberBig.copy(fontSize = 22.sp, color = Color.White, shadow = shadow), maxLines = 1)
            Spacer(Modifier.height(3.dp))
            LifeBar(run.life, now, Modifier.width(76.dp))
        }
        Spacer(Modifier.width(10.dp))
        StarBar(run.earned, now / total, Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(min = 96.dp), horizontalAlignment = Alignment.End) {
            Box(Modifier.height(30.dp), contentAlignment = Alignment.CenterEnd) {
                if (run.combo >= 2) {
                    Text(
                        "Combo x${run.combo}",
                        style = TextStyle(
                            fontFamily = Inter, fontWeight = FontWeight(900), fontStyle = FontStyle.Italic, fontSize = 20.sp,
                            brush = Brush.verticalGradient(listOf(Color(0xFFFFF1B8), Ink.Gold, Color(0xFFFF9F1C))), shadow = shadow
                        ),
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            PowerBar(run, now, Modifier.width(96.dp))
        }
    }
}

/**
 * The power meter (Run.charge), filling as the orb lands; the shields held
 * beside it. In fever the bar burns gold and runs down, x2 on it.
 */
@Composable
private fun PowerBar(run: Run, now: Float, modifier: Modifier = Modifier) {
    val fever = run.fever(now)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until Run.MAX_SHIELDS) {
            val on = i < run.shields
            Icon(
                Icons.Rounded.Shield, contentDescription = if (i == 0) "Shields ${run.shields}" else null,
                tint = if (on) Ink.Cyan else Color.White.copy(alpha = 0.25f), modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(1.dp))
        }
        Spacer(Modifier.width(3.dp))
        Icon(Icons.Rounded.Bolt, contentDescription = "Power", tint = if (fever) Ink.Gold else Color(0xFFB9A8FF), modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(2.dp))
        Box(Modifier.weight(1f).height(10.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val r = size.height / 2f
                drawRoundRect(Color(0x99100828), Offset.Zero, size, CornerRadius(r))
                val f = if (fever) run.feverLeft(now) else run.charge.coerceIn(0f, 1f)
                val pulse = if (fever) 0.75f + 0.25f * kotlin.math.abs(kotlin.math.sin(now / 120f)) else 1f
                if (f > 0.01f) drawRoundRect(
                    Brush.horizontalGradient(if (fever) listOf(Ink.Gold, Ink.Pink) else listOf(Ink.Cyan, Color(0xFF8B5CF6)), 0f, size.width),
                    Offset.Zero, Size(max(size.height, size.width * f), size.height), CornerRadius(r), alpha = pulse
                )
                drawRoundRect(Color.White.copy(alpha = 0.35f), Offset.Zero, size, CornerRadius(r), style = Stroke(1f))
            }
            if (fever) Text("x2", style = Type.Label.copy(fontSize = 9.sp, color = Color.White, shadow = Shadow(Color(0xCC12062E), Offset(0f, 1f), 4f)))
        }
    }
}

/** The run's life: a heart and a bar, green to red as it drains, beating when it is low. */
@Composable
private fun LifeBar(life: Float, now: Float, modifier: Modifier = Modifier) {
    val low = life < 0.35f
    val beat = if (low) 0.55f + 0.45f * kotlin.math.abs(kotlin.math.sin(now / 160f)) else 1f
    val col = when {
        life > 0.6f -> Ink.Good
        life > 0.35f -> Ink.Gold
        else -> Ink.Bad
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Favorite, contentDescription = "Life", tint = col.copy(alpha = beat), modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Canvas(Modifier.weight(1f).height(5.dp)) {
            val r = size.height / 2f
            drawRoundRect(Color(0x99100828), Offset.Zero, size, CornerRadius(r))
            val f = life.coerceIn(0f, 1f)
            if (f > 0.01f) drawRoundRect(col.copy(alpha = beat), Offset.Zero, Size(max(size.height, size.width * f), size.height), CornerRadius(r))
            drawRoundRect(Color.White.copy(alpha = 0.35f), Offset.Zero, size, CornerRadius(r), style = Stroke(1f))
        }
    }
}

/**
 * The stars being earned: the bar fills with the run's worth so far (Run.earned,
 * every tile counted, so it is full only at a perfect end), a star at each
 * threshold (Stars.of) lights gold as it is passed. Under it, the song's time.
 */
@Composable
private fun StarBar(earned: Float, time: Float, modifier: Modifier = Modifier) {
    val marks = floatArrayOf(0.70f, 0.85f, 0.95f)
    Canvas(modifier.height(30.dp)) {
        val bh = 10.dp.toPx()
        val y = size.height * 0.42f
        val r = bh / 2f
        drawRoundRect(Color(0x99100828), Offset(0f, y - r), Size(size.width, bh), CornerRadius(r))
        val f = earned.coerceIn(0f, 1f)
        if (f > 0.005f) {
            drawRoundRect(
                Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFFF4FD8), Ink.Gold), 0f, size.width),
                Offset(0f, y - r), Size(max(bh, size.width * f), bh), CornerRadius(r)
            )
            drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(r * 0.6f, y - r * 0.7f), Size(max(0f, size.width * f - r * 1.2f), r * 0.5f), CornerRadius(r))
        }
        drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(0f, y - r), Size(size.width, bh), CornerRadius(r), style = Stroke(1.dp.toPx()))
        for (m in marks) {
            val c = Offset(size.width * m, y)
            val on = f >= m
            if (on) drawCircle(Ink.Gold.copy(alpha = 0.35f), 13.dp.toPx(), c)
            star(c, 9.dp.toPx(), if (on) Ink.Gold else Color(0xFF2A1D55), filled = true)
            star(c, 9.dp.toPx(), if (on) Color(0xFFFFF1B8) else Color.White.copy(alpha = 0.7f), filled = false, strokeWidth = 1.5.dp.toPx())
        }
        // The song's time, a thread under the bar.
        val ty = size.height - 2.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.18f), Offset(0f, ty), Offset(size.width, ty), 2.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.7f), Offset(0f, ty), Offset(size.width * time.coerceIn(0f, 1f), ty), 2.dp.toPx(), StrokeCap.Round)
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
                Label("Level ${level.campaign.code} · ${diff.label}", color = Ink.Cyan, style = Type.LabelBig)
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
