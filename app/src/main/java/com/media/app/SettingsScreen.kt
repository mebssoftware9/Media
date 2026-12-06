package com.media.app

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================================
//  SETTINGS - how the game plays on this phone: note speed, audio timing
//  (with a tap test to measure it), feel, and the effects for accessibility
//  and older devices
// ============================================================================

@Composable
fun SettingsScreen(onCalibrate: () -> Unit, onTab: (Tab) -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    val s = progress.settings
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ink.Midnight, Ink.Ground)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Label("Your game", color = Ink.Cyan, style = Type.LabelBig)
                Spacer(Modifier.height(4.dp))
                Text("SETTINGS", style = Type.Hero)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Group("Gameplay") {
                    Setting("Path speed", "How fast the tiles come at you. 5 is the normal speed for each difficulty; higher is faster.") {
                        Stepper("${s.speed}", { progress.update(s.copy(speed = (s.speed - 1).coerceAtLeast(1))) }, { progress.update(s.copy(speed = (s.speed + 1).coerceAtMost(10))) })
                    }
                    Divider()
                    Setting("Starting difficulty", "The difficulty a level opens on.") {}
                    DifficultyPicker(s.difficulty, { progress.update(s.copy(difficulty = it)) }, Modifier.fillMaxWidth().padding(top = 8.dp))
                }
                Group("Sound") {
                    Level("Menu music", "The song of the level you played last.", s.musicVolume) { progress.update(s.copy(musicVolume = it)) }
                    Divider()
                    Level("Sound effects", "Count-in, combo milestones and menu sounds.", s.effectsVolume, onDone = { Sfx.play(Sound.STAR) }) { progress.update(s.copy(effectsVolume = it)) }
                }
                Group("Audio timing") {
                    Setting("Offset", "Raise it if the music reaches you late, as with Bluetooth headphones.") {
                        Stepper("${if (s.offsetMs > 0) "+" else ""}${s.offsetMs} ms", { progress.update(s.copy(offsetMs = (s.offsetMs - 5).coerceAtLeast(-300))) }, { progress.update(s.copy(offsetMs = (s.offsetMs + 5).coerceAtMost(500))) })
                    }
                    Spacer(Modifier.height(10.dp))
                    GhostButton("Measure with a tap test", Modifier.fillMaxWidth(), icon = Icons.Rounded.Headphones, onClick = onCalibrate)
                }
                Group("Feel and effects") {
                    Toggle("Vibration on hits", s.haptics) { progress.update(s.copy(haptics = it)) }
                    Divider()
                    Toggle("Full effects", s.effects, "Sparks, haze and the arena's detail. Off for older phones.") { progress.update(s.copy(effects = it)) }
                    Divider()
                    Toggle("Reduced flashing", s.reducedFlash, "Softer bursts and beams.") { progress.update(s.copy(reducedFlash = it)) }
                }
                Group("About") {
                    Text("Hopsody ${BuildConfig.VERSION_NAME}", style = Type.Strong)
                    Spacer(Modifier.height(4.dp))
                    Text("Level 01 \"Deep Impact\": Hypnotic Dark Beat by secretsafe_cc.", style = Type.Small.copy(color = Ink.Dim))
                    Text("Level 02 \"Void\": Obsidian Impact by unearthlychurchchoirs8420.", style = Type.Small.copy(color = Ink.Dim))
                    // Where the consent form asks for a way back to it (the EEA, the UK).
                    if (Ads.privacyOptions) {
                        Spacer(Modifier.height(12.dp))
                        GhostButton("Privacy choices", Modifier.fillMaxWidth(), icon = Icons.Rounded.PrivacyTip) { context.activity()?.let { Ads.privacyChoices(it) } }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
            NavBar(Tab.SETTINGS, onTab)
        }
    }
}

@Composable
private fun Group(title: String, content: @Composable () -> Unit) {
    Column {
        Label(title, color = Ink.Dim, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Panel(Modifier.fillMaxWidth(), padding = 16.dp) { Column { content() } }
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(1.dp).background(Ink.Line))
}

@Composable
private fun Setting(title: String, sub: String, control: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.Strong.copy(fontWeight = FontWeight(700)))
            Text(sub, style = Type.Small.copy(color = Ink.Dim))
        }
        Spacer(Modifier.width(12.dp))
        control()
    }
}

/** A volume, 0..1, as a slider with its percentage. [onDone]: when the finger lifts. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun Level(title: String, sub: String, value: Float, onDone: (() -> Unit)? = null, onChange: (Float) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.Strong.copy(fontWeight = FontWeight(700)))
                Text(sub, style = Type.Small.copy(color = Ink.Dim))
            }
            Text(if (value <= 0.001f) "Off" else "${(value * 100).roundToInt()}%", style = Type.Strong.copy(fontWeight = FontWeight(800), color = if (value <= 0.001f) Ink.Faint else Ink.Text))
        }
        Slider(
            value = value, onValueChange = { onChange((it * 20).roundToInt() / 20f) }, onValueChangeFinished = onDone,
            thumb = {
                Box(
                    Modifier.size(24.dp).neonGlow(Ink.Magenta, 12.dp, 0.9f, 7.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Color.White, Color(0xFFFFD6F6))))
                        .border(2.dp, Ink.Magenta, CircleShape)
                )
            },
            track = {
                // The glossy gradient up to the value, the dark groove after it.
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF1A1550)).border(1.dp, Ink.Violet.copy(alpha = 0.35f), RoundedCornerShape(4.dp))) {
                    Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Brush.horizontalGradient(Ink.Glossy)))
                }
            }
        )
    }
}

@Composable
private fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StepKey(Icons.Rounded.Remove, "Less", onMinus)
        Text(value, style = Type.Strong.copy(fontWeight = FontWeight(800)), textAlign = TextAlign.Center, modifier = Modifier.width(70.dp))
        StepKey(Icons.Rounded.Add, "More", onPlus)
    }
}

@Composable
private fun StepKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(Ink.FillStrong).border(1.dp, Ink.Line, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = label, tint = Ink.Text, modifier = Modifier.size(18.dp)) }
}

@Composable
private fun Toggle(label: String, on: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.Strong.copy(fontWeight = FontWeight(700)))
            if (sub != null) Text(sub, style = Type.Small.copy(color = Ink.Dim))
        }
        Switch(
            checked = on, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Ink.Magenta, uncheckedThumbColor = Ink.Dim, uncheckedTrackColor = Ink.Raised, uncheckedBorderColor = Ink.Line)
        )
    }
}

// ---------------------------------------------------------------------------
//  The tap test: a steady beat; the player taps on it; the median offset of
//  the steady taps is how late the sound reaches them.
// ---------------------------------------------------------------------------

private const val CLICK_BPM = 100.0
private const val CLICKS = 36
private const val FIRST_CLICK_MS = 1000.0
private const val WARMUP = 4

private suspend fun clickTrack(dir: File): Uri = withContext(Dispatchers.Default) {
    val f = File(dir, "tap-test-v2.wav")
    if (!f.exists()) {
        val rate = 44100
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
        val b = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(pcm.size * 2)
        for (v in pcm) b.putShort((v.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        f.writeBytes(b.array())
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
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ink.Midnight, Ink.Ground))).statusBarsPadding().navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
            Spacer(Modifier.width(12.dp))
            Text("TAP TEST", style = Type.Title)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            when (phase) {
                0 -> "Put on the headphones you play with. You will hear a steady beat: tap anywhere on each one. Listen rather than watch."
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
                    Modifier.size(200.dp).scale(bounce.value).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Ink.Electric.copy(alpha = 0.4f), Ink.Violet.copy(alpha = 0.1f))))
                        .border(2.dp, Ink.Electric, CircleShape),
                    contentAlignment = Alignment.Center
                ) { Text("${taps.size}", style = Type.Hero) }
            }
        }
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (phase) {
                0 -> GlowButton("Start", Modifier.fillMaxWidth()) { taps.clear(); phase = 1 }
                1 -> GhostButton("Stop", Modifier.fillMaxWidth()) { finish() }
                else -> {
                    val r = result
                    if (r != null) GlowButton("Use ${if (r > 0) "+" else ""}$r ms", Modifier.fillMaxWidth()) {
                        progress.update(progress.settings.copy(offsetMs = r.coerceIn(-300, 500)))
                        onBack()
                    }
                    GhostButton("Try again", Modifier.fillMaxWidth()) { taps.clear(); phase = 1 }
                }
            }
        }
    }
}
