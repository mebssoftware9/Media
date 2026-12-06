package com.media.app

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// ============================================================================
//  LOSE - the orb fell: where to take the run up again
//
//  The song's timeline, played up to the fall; a handle on it, snapped to the
//  tiles a run can be taken up at, picks the moment. Try again shows a
//  rewarded ad (Ads.kt), then the run goes on from there with the score it
//  had. With no ad to show it is free. Restart from the top and Quit cost
//  nothing.
// ============================================================================

/** How long Try again waits for an ad still loading before it lets the player go on free. */
private const val AD_WAIT_MS = 5000L

@Composable
internal fun LoseCard(
    level: LoadedLevel,
    diff: Difficulty,
    lostAtMs: Float,
    /** The song time of each take-up point (Hopper.takeUpPoints), in order. */
    times: FloatArray,
    initial: Int,
    onTryAgain: (point: Int) -> Unit,
    onRestart: () -> Unit,
    onQuit: () -> Unit
) {
    val context = LocalContext.current
    var pick by remember { mutableIntStateOf(initial.coerceIn(0, (times.size - 1).coerceAtLeast(0))) }
    var waiting by remember { mutableStateOf(false) }
    var closedEarly by remember { mutableStateOf(false) }
    val total = level.manifest.durationMs
    val canTakeUp = times.isNotEmpty()

    fun shown(r: Ads.Result) {
        if (r == Ads.Result.CLOSED) closedEarly = true else onTryAgain(pick)
    }
    fun tryAgain() {
        val activity = context.activity()
        closedEarly = false
        when {
            !Ads.enabled || activity == null -> onTryAgain(pick)
            Ads.ready -> Ads.show(activity, ::shown)
            else -> { Ads.load(); waiting = true }
        }
    }
    // An ad still on its way: a few seconds for it, then free.
    LaunchedEffect(waiting) {
        if (!waiting) return@LaunchedEffect
        val until = SystemClock.uptimeMillis() + AD_WAIT_MS
        while (!Ads.ready && SystemClock.uptimeMillis() < until) delay(100)
        waiting = false
        val activity = context.activity()
        if (Ads.ready && activity != null) Ads.show(activity, ::shown) else onTryAgain(pick)
    }

    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xB0140210), Color(0xEE04020C))))
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        contentAlignment = Alignment.Center
    ) {
        Panel(Modifier.widthIn(max = 380.dp).fillMaxWidth().padding(20.dp), padding = 22.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Label("Level ${level.campaign.code} · ${diff.label}", color = Ink.Cyan, style = Type.LabelBig)
                Text(
                    "YOU FELL",
                    style = Type.Hero.copy(letterSpacing = 0.1.em, brush = Brush.horizontalGradient(listOf(Ink.Bad, Ink.Pink, Ink.Magenta)))
                )
                val made = (lostAtMs / total).coerceIn(0f, 1f)
                Text(
                    "Made it to ${durationText(lostAtMs.toLong().coerceAtLeast(0))} of ${durationText(total.toLong())} · ${(made * 100).toInt()}%",
                    style = Type.Small.copy(color = Ink.Dim), textAlign = TextAlign.Center
                )
                if (canTakeUp) {
                    Spacer(Modifier.height(4.dp))
                    TakeUpPicker(times, pick, lostAtMs, total) { pick = it }
                    Spacer(Modifier.height(4.dp))
                    TryAgainButton(waiting, enabled = !waiting && !Ads.showing, onClick = ::tryAgain)
                    Text(
                        when {
                            waiting -> "Getting the ad ready…"
                            closedEarly -> "Watch the ad to the end to try again from ${durationText(times[pick].toLong())}."
                            Ads.enabled -> "Watch a short ad to pick up from ${durationText(times[pick].toLong())} with your score."
                            else -> "Pick up from ${durationText(times[pick].toLong())} with your score."
                        },
                        style = Type.Small.copy(color = if (closedEarly) Ink.Gold else Ink.Faint, fontSize = 12.sp),
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(2.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostButton("Restart", Modifier.weight(1f), icon = Icons.Rounded.Replay, enabled = !Ads.showing, onClick = onRestart)
                    GhostButton("Quit", Modifier.weight(1f), icon = Icons.AutoMirrored.Rounded.ExitToApp, enabled = !Ads.showing, onClick = onQuit)
                }
            }
        }
    }
}

/** The big button, with its AD tag: an ad plays before the run goes on. */
@Composable
private fun TryAgainButton(waiting: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        GlowButton(if (waiting) "Loading ad" else "Try again", Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow, enabled = enabled, sound = Sound.PLAY, onClick = onClick)
        if (Ads.enabled) {
            Text(
                "AD",
                style = Type.Label.copy(color = Color(0xFF1A0E00), fontSize = 11.sp, letterSpacing = 0.08.em),
                modifier = Modifier.align(Alignment.TopEnd).offset(x = (-14).dp, y = (-7).dp)
                    .background(Brush.verticalGradient(listOf(Color(0xFFFFE08A), Ink.Gold, Ink.GoldDeep)), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
    }
}

/** "Try again from 1:23", the timeline to pick it on, and a step either way. */
@Composable
private fun TakeUpPicker(times: FloatArray, pick: Int, lostAtMs: Float, total: Float, onPick: (Int) -> Unit) {
    val view = LocalView.current
    fun choose(i: Int) {
        val c = i.coerceIn(0, times.size - 1)
        if (c != pick) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onPick(c)
        }
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Label("Try again from", color = Ink.Faint)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.Rounded.ChevronLeft, "Earlier", size = 36.dp) { choose(stepFrom(times, pick, -1)) }
            Text(durationText(times[pick].toLong()), style = Type.NumberBig.copy(fontSize = 30.sp), modifier = Modifier.width(108.dp), textAlign = TextAlign.Center)
            RoundIcon(Icons.Rounded.ChevronRight, "Later", size = 36.dp) { choose(stepFrom(times, pick, 1)) }
        }
        Spacer(Modifier.height(6.dp))
        Scrubber(times, pick, lostAtMs, total, ::choose)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text("0:00", style = Type.Label.copy(color = Ink.Faint))
            Spacer(Modifier.weight(1f))
            Text(durationText(total.toLong()), style = Type.Label.copy(color = Ink.Faint))
        }
    }
}

/** A step of about two seconds either way, to the next point past it. */
private fun stepFrom(times: FloatArray, pick: Int, dir: Int): Int {
    val target = times[pick] + dir * 2000f
    return if (dir < 0) (times.indexOfLast { it <= target }).let { if (it < 0) 0 else it }
    else (times.indexOfFirst { it >= target }).let { if (it < 0) times.size - 1 else it }
}

/** The nearest point to song time [t]. */
private fun nearest(times: FloatArray, t: Float): Int {
    var lo = 0; var hi = times.size - 1
    while (lo < hi) { val m = (lo + hi) ushr 1; if (times[m] < t) lo = m + 1 else hi = m }
    return if (lo > 0 && t - times[lo - 1] < times[lo] - t) lo - 1 else lo
}

/**
 * The song as a line: what was played in the level's colours, the part to
 * play again dimmed, the fall marked in red, the handle on the point picked.
 * Dragged or tapped anywhere, the handle snaps to the nearest point.
 */
@Composable
private fun Scrubber(times: FloatArray, pick: Int, lostAtMs: Float, total: Float, onPick: (Int) -> Unit) {
    Canvas(
        Modifier.fillMaxWidth().height(40.dp).pointerInput(times) {
            fun at(x: Float) = onPick(nearest(times, (x / size.width).coerceIn(0f, 1f) * total))
            awaitEachGesture {
                val down = awaitFirstDown()
                at(down.position.x)
                down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    at(c.position.x)
                    c.consume()
                }
            }
        }
    ) {
        val w = size.width
        val y = size.height / 2f
        val bh = 8.dp.toPx()
        val r = bh / 2f
        fun x(t: Float) = (t / total).coerceIn(0f, 1f) * w
        val px = x(times[pick])
        val fx = x(lostAtMs)
        drawRoundRect(Color(0x99100828), Offset(0f, y - r), Size(w, bh), CornerRadius(r))
        // Kept: the run up to the point picked.
        if (px > 1f) drawRoundRect(Brush.horizontalGradient(Ink.Glossy, 0f, w), Offset(0f, y - r), Size(px, bh), CornerRadius(r))
        // To play again: from the point to the fall.
        if (fx > px) drawRoundRect(Ink.Bad.copy(alpha = 0.35f), Offset(px, y - r), Size(fx - px, bh), CornerRadius(r))
        drawRoundRect(Color.White.copy(alpha = 0.35f), Offset(0f, y - r), Size(w, bh), CornerRadius(r), style = Stroke(1.dp.toPx()))
        // The fall: a red notch over the line.
        val n = 6.dp.toPx()
        drawPath(Path().apply { moveTo(fx - n, y - r - n * 1.5f); lineTo(fx + n, y - r - n * 1.5f); lineTo(fx, y - r - 1f); close() }, Ink.Bad)
        drawLine(Ink.Bad, Offset(fx, y - r), Offset(fx, y + r), 2.dp.toPx())
        // The handle.
        val hr = 11.dp.toPx()
        drawCircle(Ink.Pink.copy(alpha = 0.28f), hr * 1.9f, Offset(px, y))
        drawCircle(Color.White, hr, Offset(px, y))
        drawCircle(Ink.Magenta, hr, Offset(px, y), style = Stroke(3.dp.toPx()))
    }
}
