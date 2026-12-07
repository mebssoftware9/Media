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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ============================================================================
//  LEVELS - the campaign: every level as a card on one path, and a level's
//  own screen before it is played
//
//  A card shows the blueprint's facts: song, duration, the world,
//  the difficulties, its stars and best, how it unlocks and whether its
//  files are here (Ready) or still to come.
// ============================================================================

@Composable
fun LevelsScreen(onOpen: (CampaignLevel) -> Unit, onTab: (Tab) -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    @Suppress("UNUSED_VARIABLE") val follow = progress.version
    // The campaign grows with the online catalogue: read here, so it redraws when that arrives.
    @Suppress("UNUSED_VARIABLE") val online = Online.catalogue
    LaunchedEffect(Unit) { Online.refresh(context) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ink.Midnight, Ink.Ground)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Label("Campaign", color = Ink.Cyan, style = Type.LabelBig)
                    Spacer(Modifier.height(4.dp))
                    Text("LEVELS", style = Type.Hero)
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
                    "Levels 01 and 02 are in the game and play offline; new levels arrive as downloads, and play offline once downloaded.",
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
        if (lit) drawLine(Ink.Magenta.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 9.dp.toPx())
        drawLine(
            if (lit) Brush.verticalGradient(listOf(Ink.Cyan, Ink.Magenta)) else Brush.verticalGradient(listOf(Ink.Faint.copy(alpha = 0.5f), Ink.Faint.copy(alpha = 0.5f))),
            Offset(x, 0f), Offset(x, size.height),
            strokeWidth = 3.dp.toPx(), pathEffect = if (lit) null else PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
        )
    }
}

@Composable
private fun LevelCard(l: CampaignLevel, open: Boolean, progress: Progress, onClick: () -> Unit) {
    val context = LocalContext.current
    val state = Online.state(l)
    val here = Campaign.here(l)
    val m = remember(l, Online.installed[l.number]) { Levels.manifest(context, l) }
    val c = Color(l.world.primary)
    Panel(Modifier.fillMaxWidth().clickable(enabled = open && here) { Sfx.play(Sound.TAP); onClick() }, accent = if (open) c else Ink.Line, padding = 0.dp) {
        Column {
            Box(Modifier.fillMaxWidth().height(if (here && open) 150.dp else 104.dp)) {
                LevelArt(l.world, Modifier.fillMaxSize(), locked = !open, horizon = 0.78f, seed = l.number.toLong())
                // Into the card's own colour, so the art meets its text without a seam.
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xEE0E1838))))
                Row(Modifier.align(Alignment.TopStart).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(if (open) Brush.linearGradient(listOf(c, Color(l.world.secondary))) else Brush.linearGradient(listOf(Ink.Raised, Ink.Raised))).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Text(l.code, style = Type.Number.copy(fontSize = 17.sp, color = if (open) Color.White else Ink.Dim)) }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                    when {
                        here && open -> ReadyTag()
                        here -> ReadyTag("Locked", Ink.Dim)
                        state == Online.State.DOWNLOAD || state == Online.State.NEEDS_UPDATE -> ReadyTag("Online", Ink.Cyan)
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
                    Stars(progress.stars(l.number), 20.dp, gap = 4.dp)
                }
                Spacer(Modifier.height(10.dp))
                if (m != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Ink.Dim, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(m.songTitle, style = Type.Small.copy(color = Ink.Dim), modifier = Modifier.weight(1f), maxLines = 1)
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
                    if (state == Online.State.UPDATE) {
                        Spacer(Modifier.height(10.dp))
                        Download(l, "Update", Online.catalogue[l.number])
                    }
                } else if (Online.catalogue[l.number] != null) {
                    val row = Online.catalogue.getValue(l.number)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Ink.Dim, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(row.songTitle, style = Type.Small.copy(color = Ink.Dim), modifier = Modifier.weight(1f), maxLines = 1)
                    }
                    Spacer(Modifier.height(10.dp))
                    when {
                        !open -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, tint = Ink.Faint, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(l.unlock.text, style = Type.Small.copy(color = Ink.Dim))
                        }
                        !row.playableHere -> Text("Update Hopsody to play this level", style = Type.Small.copy(color = Ink.Gold))
                        else -> Download(l, "Download", row)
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

/** A level's download: the button with its size, the bar while it comes, why it failed. */
@Composable
private fun Download(l: CampaignLevel, verb: String, row: OnlineLevel?) {
    val context = LocalContext.current
    val p = Online.progress[l.number]
    if (p != null) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CloudDownload, null, tint = Ink.Cyan, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("Downloading · ${(p * 100).toInt()}%", style = Type.Small.copy(color = Ink.Cyan, fontWeight = FontWeight(700)))
            }
            Spacer(Modifier.height(6.dp))
            Meter(p, Modifier.fillMaxWidth(), colors = listOf(Ink.Cyan, Ink.Violet), height = 6.dp)
        }
        return
    }
    Column {
        GlowButton(
            verb + (row?.let { " · %.1f MB".format(it.totalBytes / 1_000_000f) } ?: ""),
            Modifier.fillMaxWidth(), icon = Icons.Rounded.CloudDownload, height = 46.dp
        ) { Online.startDownload(context, l.number) }
        Online.failed[l.number]?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = Type.Small.copy(color = Ink.Bad))
        }
    }
}

@Composable
private fun DiffPill(d: Difficulty, rec: LevelRecord?) {
    val c = Ink.difficulty(d)
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(c.copy(alpha = 0.16f)).border(1.5.dp, c.copy(alpha = 0.75f), RoundedCornerShape(10.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(d.label.uppercase(), style = Type.Label.copy(fontSize = 11.sp, color = c))
        if (rec != null) {
            Spacer(Modifier.width(5.dp))
            Stars(rec.stars, 10.dp, gap = 1.dp)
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
    androidx.activity.compose.BackHandler { onBack() }

    // The arena fills what the level's details leave, its stage low in it,
    // so the screen has no empty floor on a tall phone or a cramped one.
    Column(Modifier.fillMaxSize().background(Ink.Ground).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            LevelArt(level.world, Modifier.fillMaxSize(), animated = true, horizon = 0.80f)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x9903050C), 0.25f to Color.Transparent, 0.78f to Color.Transparent, 1f to Ink.Ground)))
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onClick = onBack)
                Spacer(Modifier.weight(1f))
                ReadyTag()
            }
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Level ${level.code}", color = Ink.Cyan, style = Type.LabelBig)
                Spacer(Modifier.width(10.dp))
                Text(level.world.look, style = Type.Small.copy(color = Ink.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Text(level.title.uppercase(), style = Type.Display.copy(letterSpacing = 0.02.em))
            Spacer(Modifier.height(6.dp))
            if (m != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.songTitle, style = Type.Section)
                    Text("${durationText(m.durationMs.toLong())}  ·  ${m.bpm.toInt()} BPM", style = Type.Small.copy(color = Ink.Dim))
                }
                // The menus play this level's song while its screen is up.
                if (progress.settings.musicVolume > 0.001f) NowPlaying(Ink.ElectricBright)
            }
        }
        Spacer(Modifier.height(16.dp))
        Panel(Modifier.fillMaxWidth().padding(horizontal = 16.dp), padding = 16.dp) {
            Column {
                DifficultyPicker(diff, { diff = it; progress.update(progress.settings.copy(difficulty = it)) }, Modifier.fillMaxWidth(), stars = { progress.record(level.number, it)?.stars ?: 0 })
                Spacer(Modifier.height(14.dp))
                val chart = loaded?.charts?.get(diff)
                // The path the chart makes: its tiles, slabs to ride, twin tiles side by side.
                val pads = remember(chart, diff) { loaded?.charts?.let { HopPath.of(it, diff).pads } }
                Row {
                    Fact("Tiles", pads?.size?.toString() ?: "—", Modifier.weight(1f))
                    Fact("Slabs", pads?.count { it.slab }?.toString() ?: "—", Modifier.weight(1f))
                    Fact("Twins", pads?.count { it.twin >= 0 }?.toString() ?: "—", Modifier.weight(1f))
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
        GlowButton("Play", Modifier.fillMaxWidth().padding(horizontal = 16.dp), icon = Icons.Rounded.PlayArrow, height = 62.dp, enabled = loaded != null, sound = Sound.PLAY) {
            onPlay(diff)
        }
        ShieldStart(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp))
        Spacer(Modifier.height(14.dp))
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
