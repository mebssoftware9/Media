package com.media.app

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer

// ============================================================================
//  LEVELS - the campaign: every level as a card on one path, and a level's
//  own screen before it is played
//
//  A card shows the blueprint's facts: song, artist, duration, the world,
//  the difficulties, its stars and best, how it unlocks and whether its
//  files are here (Ready) or still to come.
// ============================================================================

@Composable
fun LevelsScreen(onOpen: (CampaignLevel) -> Unit, onTab: (Tab) -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    @Suppress("UNUSED_VARIABLE") val follow = progress.version
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ink.Midnight, Ink.Ground)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Label("Campaign", color = Ink.ElectricBright, style = Type.LabelBig)
                    Spacer(Modifier.height(4.dp))
                    Text("Levels", style = Type.Hero)
                }
                StatChip(Icons.Rounded.Star, "${Campaign.totalStars(progress)} / ${Campaign.levels.size * 3}", Ink.Gold)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                for ((i, l) in Campaign.levels.withIndex()) {
                    val open = Campaign.unlocked(l, progress)
                    LevelCard(l, open, progress, onClick = { if (Campaign.playable(l, progress)) onOpen(l) })
                    if (i < Campaign.levels.lastIndex) PathLink(Campaign.unlocked(Campaign.levels[i + 1], progress))
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "New levels arrive as downloads in later updates; Level 01 is in the game and plays offline.",
                    style = Type.Small.copy(color = Ink.Faint), modifier = Modifier.padding(horizontal = 6.dp)
                )
                Spacer(Modifier.height(20.dp))
            }
            NavBar(Tab.LEVELS, onTab)
        }
    }
}

/** The path between two cards: lit if the next level is open. */
@Composable
private fun PathLink(lit: Boolean) {
    Canvas(Modifier.fillMaxWidth().height(26.dp)) {
        val x = 52.dp.toPx()
        drawLine(
            if (lit) Ink.Electric else Ink.Faint.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height),
            strokeWidth = 3.dp.toPx(), pathEffect = if (lit) null else PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
        )
    }
}

@Composable
private fun LevelCard(l: CampaignLevel, open: Boolean, progress: Progress, onClick: () -> Unit) {
    val context = LocalContext.current
    val m = remember(l) { Levels.manifest(context, l) }
    val here = l.asset != null
    val c = Color(l.world.primary)
    Panel(Modifier.fillMaxWidth().clickable(enabled = open && here, onClick = onClick), accent = if (open) c else Ink.Line, padding = 0.dp) {
        Column {
            Box(Modifier.fillMaxWidth().height(if (l.number == 1) 150.dp else 104.dp)) {
                LevelArt(l.world, Modifier.fillMaxSize(), locked = !open, horizon = 0.78f, seed = l.number.toLong())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xEE070D24))))
                Row(Modifier.align(Alignment.TopStart).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(if (open) Brush.linearGradient(listOf(c, Color(l.world.secondary))) else Brush.linearGradient(listOf(Ink.Raised, Ink.Raised))).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Text(l.code, style = Type.Strong.copy(fontWeight = FontWeight(900), color = if (open) Color.White else Ink.Dim)) }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                    when {
                        here && open -> ReadyTag()
                        here -> ReadyTag("Locked", Ink.Dim)
                        else -> ReadyTag("Coming soon", Ink.Violet)
                    }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(l.title.uppercase(), style = Type.Title.copy(letterSpacing = 0.03.em, color = if (open) Ink.Text else Ink.Dim))
                        Spacer(Modifier.height(2.dp))
                        Text(l.world.look, style = Type.Small.copy(color = Ink.Faint))
                    }
                    Stars(progress.stars(l.number), 16.dp, gap = 3.dp)
                }
                Spacer(Modifier.height(10.dp))
                if (m != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Ink.Dim, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("${m.songTitle} · ${m.artist}", style = Type.Small.copy(color = Ink.Dim), modifier = Modifier.weight(1f), maxLines = 1)
                        Text(durationText(m.durationMs.toLong()), style = Type.Small.copy(color = Ink.Dim, fontWeight = FontWeight(700)))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        for (d in Difficulty.entries) {
                            val rec = progress.record(l.number, d)
                            DiffPill(d, rec)
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (open) Icons.Rounded.CloudDownload else Icons.Rounded.Lock, null, tint = Ink.Faint, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (open) "Unlocked · arrives in a later update" else l.unlock.text, style = Type.Small.copy(color = if (open) Ink.Good else Ink.Dim))
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffPill(d: Difficulty, rec: LevelRecord?) {
    val c = Ink.difficulty(d)
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(c.copy(alpha = 0.12f)).border(1.dp, c.copy(alpha = 0.35f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(d.label.uppercase(), style = Type.Label.copy(fontSize = 10.sp, color = c))
        if (rec != null) {
            Spacer(Modifier.width(5.dp))
            Stars(rec.stars, 8.dp, gap = 1.dp)
        }
    }
}

// --------------------------------------------------------------------------
//  The level's own screen: PREPARING_LEVEL. Pick a difficulty, hear the
//  track, see the chart and the records, play.
// --------------------------------------------------------------------------

@Composable
fun LevelScreen(level: CampaignLevel, onPlay: (Difficulty) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    @Suppress("UNUSED_VARIABLE") val follow = progress.version
    val m = remember { Levels.manifest(context, level) }
    var diff by remember { mutableStateOf(progress.settings.difficulty) }
    var loaded by remember { mutableStateOf<LoadedLevel?>(null) }
    androidx.compose.runtime.LaunchedEffect(level) { loaded = Levels.load(context, level) }
    // The preview: the track from its first drop, while this screen is up.
    var previewing by remember { mutableStateOf(false) }
    val preview = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) { onDispose { preview.release() } }
    androidx.activity.compose.BackHandler { onBack() }

    Box(Modifier.fillMaxSize().background(Ink.Ground)) {
        LevelArt(level.world, Modifier.fillMaxWidth().height(470.dp), animated = true, horizon = 0.56f)
        Box(Modifier.fillMaxWidth().height(470.dp).background(Brush.verticalGradient(0f to Color(0x9903050C), 0.25f to Color.Transparent, 0.7f to Color(0x6603050C), 1f to Ink.Ground)))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
                Spacer(Modifier.weight(1f))
                ReadyTag()
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(horizontal = 20.dp)) {
                Label("Level ${level.code}  ·  ${level.world.look}", color = Ink.ElectricBright, style = Type.LabelBig)
                Spacer(Modifier.height(6.dp))
                Text(level.title.uppercase(), style = Type.Display.copy(letterSpacing = 0.02.em))
                Spacer(Modifier.height(6.dp))
                if (m != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.songTitle, style = Type.Section)
                        Text("${m.artist}  ·  ${durationText(m.durationMs.toLong())}  ·  ${m.bpm.toInt()} BPM", style = Type.Small.copy(color = Ink.Dim))
                    }
                    RoundIcon(if (previewing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (previewing) "Stop preview" else "Preview", size = 48.dp, tint = Ink.ElectricBright) {
                        if (previewing) { preview.pause(); previewing = false } else {
                            val l = loaded ?: return@RoundIcon
                            if (preview.mediaItemCount == 0) {
                                preview.setMediaItem(MediaItem.Builder().setUri(l.audio).setClippingConfiguration(
                                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs((m.sections.firstOrNull { it.role == "groove" }?.startMs ?: 30000f).toLong()).build()
                                ).build())
                                preview.prepare()
                            }
                            preview.play(); previewing = true
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Panel(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = 16.dp) {
                Column {
                    DifficultyPicker(diff, { diff = it; progress.update(progress.settings.copy(difficulty = it)) }, Modifier.fillMaxWidth(), stars = { progress.record(level.number, it)?.stars ?: 0 })
                    Spacer(Modifier.height(14.dp))
                    val chart = loaded?.charts?.get(diff)
                    Row {
                        Fact("Notes", chart?.notes?.size?.toString() ?: "—", Modifier.weight(1f))
                        Fact("Holds", chart?.notes?.count { it.hold }?.toString() ?: "—", Modifier.weight(1f))
                        Fact("Doubles", chart?.let { c -> c.notes.groupBy { it.timeMs }.count { it.value.size > 1 }.toString() } ?: "—", Modifier.weight(1f))
                        Fact("Rating", chart?.level?.let { "$it / 10" } ?: "—", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(14.dp))
                    val rec = progress.record(level.number, diff)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Label("Personal best · ${diff.label}", color = Ink.Faint)
                            Spacer(Modifier.height(2.dp))
                            Text(rec?.let { scoreText(it.score) } ?: "Not played yet", style = if (rec != null) Type.Number else Type.Strong.copy(color = Ink.Dim))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Stars(rec?.stars ?: 0, 18.dp)
                            Spacer(Modifier.height(4.dp))
                            Text(rec?.let { "%.1f%%".format(it.accuracy * 100) + if (it.fullCombo) "  ·  FC" else "" } ?: "3★ at 95%", style = Type.Small.copy(color = Ink.Dim))
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            GlowButton("Play", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = Icons.Rounded.PlayArrow, height = 62.dp, enabled = loaded != null) {
                preview.pause(); previewing = false
                onPlay(diff)
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun Fact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = Type.Number.copy(fontSize = 19.sp))
        Spacer(Modifier.height(2.dp))
        Label(label, color = Ink.Faint)
    }
}
