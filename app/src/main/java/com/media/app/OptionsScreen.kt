package com.media.app

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================================
//  OPTIONS - timing, speed, feel
//
//  Timing is the one that matters: Bluetooth headphones play everything a
//  little late, and a game that does not know it judges every press as
//  late. The tap test measures it by ear alone - nothing on the screen moves
//  with the beat, so the eyes cannot help - and the first taps, and any far
//  from the rest, are left out.
// ============================================================================

@Composable
fun OptionsScreen(onBack: () -> Unit, onCalibrate: () -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    val s = progress.settings
    BackHandler { onBack() }
    fun set(n: GameSettings) = progress.update(n)

    Column(Modifier.fillMaxSize().background(Ink.Ground).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Ink.Text) }
            Text("Options", style = Type.Title)
        }
        Group("Timing") {
            Text(
                "If notes feel early or late, set this. With Bluetooth headphones it is usually +100 to +250 ms.",
                style = Type.Small.copy(color = Ink.Dim)
            )
            Stepper(
                value = (if (s.offsetMs > 0) "+" else "") + "${s.offsetMs} ms",
                onMinus = { set(GameSettings((s.offsetMs - 5).coerceIn(-300, 500), s.speed, s.haptics, s.effects, s.difficulty)) },
                onPlus = { set(GameSettings((s.offsetMs + 5).coerceIn(-300, 500), s.speed, s.haptics, s.effects, s.difficulty)) }
            )
            PillButton("Tap test", primary = true, onClick = onCalibrate, modifier = Modifier.fillMaxWidth())
        }
        Group("Note speed") {
            Text("How fast notes fall. Faster spreads them out; slower gives more time to read.", style = Type.Small.copy(color = Ink.Dim))
            Stepper(
                value = s.speed.toString(),
                onMinus = { set(GameSettings(s.offsetMs, (s.speed - 1).coerceIn(1, 10), s.haptics, s.effects, s.difficulty)) },
                onPlus = { set(GameSettings(s.offsetMs, (s.speed + 1).coerceIn(1, 10), s.haptics, s.effects, s.difficulty)) }
            )
        }
        Group("Feel") {
            Toggle("Vibrate on hits", s.haptics) { set(GameSettings(s.offsetMs, s.speed, it, s.effects, s.difficulty)) }
            Toggle("Full effects", s.effects) { set(GameSettings(s.offsetMs, s.speed, s.haptics, it, s.difficulty)) }
        }
        Text(
            "Via ${BuildConfig.VERSION_NAME}. Everything stays on this phone.",
            style = Type.Small.copy(color = Ink.Faint), modifier = Modifier.padding(20.dp)
        )
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(20.dp)).background(Ink.Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(title, style = Type.Section)
        content()
    }
}

@Composable
private fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RoundKey("−", onMinus)
        Text(value, style = Type.Number, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        RoundKey("+", onPlus)
    }
}

@Composable
private fun RoundKey(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Ink.FillStrong).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, style = Type.Title) }
}

@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.Body, modifier = Modifier.weight(1f))
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Ink.Accent, checkedThumbColor = Ink.OnAccent)
        )
    }
}

// ------------------------------------------------------------ tap test --

private const val CLICK_BPM = 100
private const val CLICKS = 36
private const val FIRST_CLICK_MS = 1000.0
private const val WARMUP = 4

/** A metronome: a soft thump and a click on every beat. */
private suspend fun clickTrack(dir: File): Uri = withContext(Dispatchers.Default) {
    val f = File(dir, "tap-test-v1.wav")
    if (!f.exists()) {
        val rate = Synth.RATE
        val beat = 60.0 / CLICK_BPM
        val pcm = FloatArray(((FIRST_CLICK_MS / 1000.0 + CLICKS * beat + 1.0) * rate).toInt())
        for (k in 0 until CLICKS) {
            val i0 = ((FIRST_CLICK_MS / 1000.0 + k * beat) * rate).toInt()
            val accent = k % 4 == 0
            for (j in 0 until (0.12 * rate).toInt()) {
                val i = i0 + j
                if (i >= pcm.size) break
                val t = j.toDouble() / rate
                val click = sin(2 * PI * (if (accent) 1760.0 else 1320.0) * t) * exp(-t / 0.012)
                val thump = sin(2 * PI * 90.0 * t) * exp(-t / 0.05)
                pcm[i] += (0.5 * click + 0.45 * thump).toFloat()
            }
        }
        Synth.writeWav(pcm, f)
    }
    Uri.fromFile(f)
}

@Composable
fun CalibrateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    val audio = remember { GameAudio(context) }
    DisposableEffect(Unit) { onDispose { audio.release() } }
    val scope = rememberCoroutineScope()
    var phase by remember { mutableIntStateOf(0) } // 0 ready, 1 tapping, 2 result
    val taps = remember { mutableStateListOf<Double>() }
    var result by remember { mutableStateOf<Int?>(null) }
    val bounce = remember { Animatable(1f) }
    BackHandler { onBack() }

    LaunchedEffect(Unit) { audio.load(clickTrack(context.cacheDir)) }

    fun finish() {
        audio.pause()
        val beat = 60000.0 / CLICK_BPM
        val offsets = taps.mapNotNull { t ->
            val k = ((t - FIRST_CLICK_MS) / beat).roundToInt()
            if (k < WARMUP || k >= CLICKS) null else t - (FIRST_CLICK_MS + k * beat)
        }
        result = if (offsets.size < 10) null else {
            val sorted = offsets.sorted()
            val median = sorted[sorted.size / 2]
            val kept = offsets.filter { abs(it - median) <= 90.0 }
            if (kept.size < 8) null else kept.average().roundToInt()
        }
        phase = 2
    }

    LaunchedEffect(phase) {
        if (phase != 1) return@LaunchedEffect
        withFrameNanos { ns -> audio.start(0.0, ns / 1_000_000L) }
        val endMs = FIRST_CLICK_MS + CLICKS * 60000.0 / CLICK_BPM + 300
        while (true) {
            val now = withFrameNanos { it / 1_000_000L }
            audio.frame(now)
            if (audio.songMsAt(now) > endMs || audio.ended) break
        }
        finish()
    }

    Column(
        Modifier.fillMaxSize().background(Ink.Ground).statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Ink.Text) }
            Text("Tap test", style = Type.Title)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            when (phase) {
                0 -> "Put on the headphones you play with. You will hear a steady beat: tap anywhere on each one. Listen rather than watch - closing your eyes helps."
                1 -> "Tap on every beat."
                else -> result?.let { "Your timing: ${if (it > 0) "+" else ""}$it ms" } ?: "Not enough steady taps to tell. Try again, tapping on every beat."
            },
            style = if (phase == 2) Type.Section else Type.Body.copy(color = Ink.Dim),
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 28.dp)
        )
        Box(
            Modifier.weight(1f).fillMaxWidth().pointerInput(phase) {
                if (phase != 1) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        for (c in ev.changes) if (c.changedToDownIgnoreConsumed()) {
                            taps.add(audio.songMsAt(c.uptimeMillis))
                            c.consume()
                            scope.launch { bounce.snapTo(0.9f); bounce.animateTo(1f, tween(160)) }
                        }
                    }
                }
            },
            contentAlignment = Alignment.Center
        ) {
            if (phase == 1) {
                Box(
                    Modifier.size(200.dp).scale(bounce.value).clip(CircleShape).background(Ink.Fill),
                    contentAlignment = Alignment.Center
                ) { Text("${taps.size}", style = Type.Hero.copy(color = Ink.Dim)) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (phase) {
                0 -> PillButton("Start", primary = true, onClick = { taps.clear(); phase = 1 }, modifier = Modifier.fillMaxWidth())
                1 -> PillButton("Stop", onClick = { finish() }, modifier = Modifier.fillMaxWidth())
                else -> {
                    val r = result
                    if (r != null) PillButton("Use ${if (r > 0) "+" else ""}$r ms", primary = true, onClick = {
                        val s = progress.settings
                        progress.update(GameSettings(r.coerceIn(-300, 500), s.speed, s.haptics, s.effects, s.difficulty))
                        onBack()
                    }, modifier = Modifier.fillMaxWidth())
                    PillButton("Try again", primary = r == null, onClick = { taps.clear(); phase = 1 }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        Spacer(Modifier.width(1.dp))
    }
}
