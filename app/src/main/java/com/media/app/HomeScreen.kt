package com.media.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import kotlin.math.min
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ============================================================================
//  HOME - the music universe: the featured level, the player, the day
//
//  Deep Impact's arena plays behind it all, to a steady beat, with the
//  game's name in its arch. The card under it is the level to play next;
//  one big button plays it; the player's level, streak and stars are always
//  in view; the day's challenges sit underneath.
// ============================================================================

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    LEVELS("Levels", Icons.Rounded.Map),
    HUB("Hub", Icons.Rounded.EmojiEvents),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

@Composable
fun HomeScreen(onPlay: (CampaignLevel, Difficulty) -> Unit, onTab: (Tab) -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    @Suppress("UNUSED_VARIABLE") val follow = progress.version
    val featured = Campaign.featured(progress)
    val manifest = remember(featured) { Levels.manifest(context, featured) }
    var diff by remember { mutableStateOf(progress.settings.difficulty) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ink.Ground)) {
        // The game's own arena, alive, and its name inside the arch, whatever
        // level is next. The arch's size follows Arena.drawArch: radius 0.40
        // of the width (at most 0.8 of the horizon's depth), the inner ring
        // 0.56 of it.
        val horizon = ArtHeight * 0.50f
        val inner = min(maxWidth.value * 0.40f, horizon.value * 0.80f).dp * 0.56f
        LevelArt(World.DEEP_IMPACT, Modifier.fillMaxWidth().height(ArtHeight), animated = true, horizon = 0.50f, core = false)
        Box(
            Modifier.fillMaxWidth().height(ArtHeight)
                .background(Brush.verticalGradient(0f to Color(0x8803050C), 0.18f to Color.Transparent, 0.62f to Color.Transparent, 1f to Ink.Ground))
        )
        Wordmark(inner, Modifier.fillMaxWidth().padding(top = horizon - inner * 0.42f - inner * 0.30f))
        Label(
            "Music universe", color = Ink.ElectricBright.copy(alpha = 0.9f), style = Type.LabelBig,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = horizon + 22.dp)
        )
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            PlayerBar(progress, onSettings = { onTab(Tab.SETTINGS) })
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // The card starts under the stage and its name, wherever the
                // status bar ends.
                Spacer(Modifier.height((horizon + 56.dp - statusTop - PlayerBarHeight).coerceAtLeast(12.dp)))
                FeaturedCard(featured, manifest, progress, diff, onDiff = { diff = it; progress.update(progress.settings.copy(difficulty = it)) }, onPlay = { onPlay(featured, diff) })
                Spacer(Modifier.height(18.dp))
                DailyStrip(progress, onOpen = { onTab(Tab.HUB) })
                Spacer(Modifier.height(16.dp))
            }
            NavBar(Tab.HOME, onTab)
        }
    }
}

private val ArtHeight = 560.dp
private val PlayerBarHeight = 66.dp

/** HOPSODY, sized to sit inside an arch whose inner ring is [inner] across the middle. */
@Composable
private fun Wordmark(inner: Dp, modifier: Modifier = Modifier) {
    val size = with(LocalDensity.current) { (inner * 0.165f).toSp() }
    Box(modifier.height(inner * 0.60f), contentAlignment = Alignment.Center) {
        Text(
            "HOPSODY",
            style = Type.Display.copy(
                fontSize = size, lineHeight = size, letterSpacing = 0.12.em,
                brush = Brush.verticalGradient(listOf(Color.White, Color(0xFFCFE0FF), Ink.ElectricBright))
            ),
            maxLines = 1, softWrap = false,
            // The letter spacing trails the last letter; this centres the word.
            modifier = Modifier.padding(start = inner * 0.02f)
        )
    }
}

@Composable
fun PlayerBar(progress: Progress, onSettings: (() -> Unit)?) {
    val p = progress.profile
    val (into, need) = Leveling.within(p.xp)
    Row(Modifier.fillMaxWidth().height(PlayerBarHeight).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        LevelRing(p.level, into.toFloat() / need, 46.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Label("Player level", color = Ink.Dim)
            Spacer(Modifier.height(3.dp))
            Text("$into / $need XP", style = Type.Small.copy(color = Ink.Text, fontWeight = FontWeight(700)))
        }
        StatChip(Icons.Rounded.LocalFireDepartment, "${progress.streakNow()}", Ink.Amber)
        Spacer(Modifier.width(8.dp))
        StatChip(Icons.Rounded.Star, "${Campaign.totalStars(progress)}", Ink.Gold)
        if (onSettings != null) {
            Spacer(Modifier.width(8.dp))
            RoundIcon(Icons.Rounded.Settings, "Settings", size = 36.dp, onClick = onSettings)
        }
    }
}

@Composable
private fun FeaturedCard(
    level: CampaignLevel,
    m: LevelManifest?,
    progress: Progress,
    diff: Difficulty,
    onDiff: (Difficulty) -> Unit,
    onPlay: () -> Unit
) {
    val rec = progress.record(level.number, diff)
    Panel(Modifier.fillMaxWidth(), padding = 18.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Level ${level.code}", color = Ink.ElectricBright, style = Type.LabelBig)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(4.dp).clip(CircleShape).background(Ink.Faint))
                Spacer(Modifier.width(8.dp))
                Label(
                    when {
                        progress.completed(level.number) -> "Campaign"
                        level.number == 1 -> "Start here"
                        else -> "Up next"
                    },
                    color = Ink.Dim
                )
                Spacer(Modifier.weight(1f))
                ReadyTag()
            }
            Spacer(Modifier.height(8.dp))
            Text(level.title.uppercase(), style = Type.Hero.copy(letterSpacing = 0.02.em))
            Spacer(Modifier.height(4.dp))
            if (m != null) Text(
                "${m.songTitle}  ·  ${m.artist}  ·  ${durationText(m.durationMs.toLong())}  ·  ${m.bpm.toInt()} BPM",
                style = Type.Small.copy(color = Ink.Dim), maxLines = 1
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Stars(rec?.stars ?: 0, 20.dp, gap = 4.dp)
                Spacer(Modifier.weight(1f))
                if (rec != null) {
                    Label("Best", color = Ink.Faint)
                    Spacer(Modifier.width(8.dp))
                    Text(scoreText(rec.score), style = Type.Number.copy(fontSize = 18.sp))
                } else {
                    Label("Not cleared on ${diff.label}", color = Ink.Faint)
                }
            }
            Spacer(Modifier.height(12.dp))
            DifficultyPicker(diff, onDiff, Modifier.fillMaxWidth(), stars = { progress.record(level.number, it)?.stars ?: 0 })
            Spacer(Modifier.height(14.dp))
            GlowButton("Play", Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow, height = 62.dp, sound = Sound.PLAY, onClick = onPlay)
        }
    }
}

/** The blueprint's download state; the bundled level is always Ready. */
@Composable
fun ReadyTag(text: String = "Ready", color: Color = Ink.Good) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.12f)).border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(text.uppercase(), style = Type.Label.copy(color = color, fontSize = 10.sp))
    }
}

@Composable
private fun DailyStrip(progress: Progress, onOpen: () -> Unit) {
    val list = progress.challenges()
    val left = progress.msToNextDay()
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Daily challenges", color = Ink.Text, style = Type.LabelBig)
            Spacer(Modifier.weight(1f))
            Label("Resets in ${left / 3_600_000}h ${(left / 60_000) % 60}m", color = Ink.Faint)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((c, v) in list) ChallengeTile(c, v, Modifier.weight(1f).clickable { Sfx.play(Sound.TAP); onOpen() })
        }
    }
}

@Composable
fun ChallengeTile(c: Challenge, value: Int, modifier: Modifier = Modifier) {
    val done = value >= c.target
    Panel(modifier.height(136.dp), accent = if (done) Ink.Gold else Ink.Violet, corner = 16.dp, padding = 12.dp) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("+${c.xp} XP", style = Type.Label.copy(color = Ink.Gold))
                Spacer(Modifier.weight(1f))
                if (done) Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = Ink.Gold, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(c.title, style = Type.Strong.copy(fontSize = 14.sp, fontWeight = FontWeight(800)), maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(c.text, style = Type.Small.copy(fontSize = 11.sp, color = Ink.Dim, lineHeight = 14.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Meter(value.toFloat() / c.target, Modifier.fillMaxWidth(), colors = if (done) listOf(Ink.GoldDeep, Ink.Gold) else listOf(Ink.Electric, Ink.Violet), height = 5.dp)
        }
    }
}

@Composable
fun NavBar(selected: Tab, onTab: (Tab) -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xF0060B1E), Color(0xFF03050C))))
            .navigationBarsPadding()
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Ink.LineStrong, Color.Transparent))))
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (t in Tab.entries) {
                val on = t == selected
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { if (t != selected) Sfx.play(Sound.TAP); onTab(t) }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.size(width = 48.dp, height = 28.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (on) Brush.horizontalGradient(listOf(Ink.Electric.copy(alpha = 0.35f), Ink.Violet.copy(alpha = 0.35f))) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(t.icon, contentDescription = t.label, tint = if (on) Color.White else Ink.Faint, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(t.label.uppercase(), style = Type.Label.copy(fontSize = 10.sp, color = if (on) Color.White else Ink.Faint), textAlign = TextAlign.Center)
                }
            }
        }
    }
}
