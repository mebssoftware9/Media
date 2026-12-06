package com.media.app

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ============================================================================
//  PLAYER HUB - the player's side of the game: who they are in numbers,
//  the day's challenges, the achievements, and the leaderboards
// ============================================================================

@Composable
fun HubScreen(onTab: (Tab) -> Unit, onOrbs: () -> Unit = {}) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    @Suppress("UNUSED_VARIABLE") val follow = progress.version
    var page by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ink.Midnight, Ink.Ground)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            PlayerBar(progress, onCoins = onOrbs)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(6.dp))
                Label("Player hub", color = Ink.Cyan, style = Type.LabelBig)
                Spacer(Modifier.height(4.dp))
                Text("YOUR MUSIC UNIVERSE", style = Type.Title)
                Spacer(Modifier.height(14.dp))
                StatsGrid(progress)
                Spacer(Modifier.height(16.dp))
                PageTabs(listOf("Challenges", "Achievements", "Leaderboards"), page) { page = it }
                Spacer(Modifier.height(14.dp))
                when (page) {
                    0 -> Challenges(progress)
                    1 -> Achievements(progress)
                    else -> Leaderboards(progress)
                }
                Spacer(Modifier.height(20.dp))
            }
            NavBar(Tab.HUB, onTab)
        }
    }
}

@Composable
private fun StatsGrid(progress: Progress) {
    val p = progress.profile
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stat("Stars", "${Campaign.totalStars(progress)}", Ink.Gold, Modifier.weight(1f))
        Stat("Levels", "${progress.levelsCompleted()}/${Campaign.levels.size}", Ink.ElectricBright, Modifier.weight(1f))
        Stat("Combo", "${p.bestCombo}", Ink.Violet, Modifier.weight(1f))
        Stat("Perfects", compact(p.perfects), Ink.Cyan, Modifier.weight(1f))
    }
}

private fun compact(v: Long): String = when {
    v >= 1_000_000 -> "%.1fM".format(v / 1e6)
    v >= 10_000 -> "%.1fk".format(v / 1e3)
    else -> "$v"
}

@Composable
private fun Stat(label: String, value: String, c: Color, modifier: Modifier) {
    Panel(modifier, accent = c, corner = 16.dp, padding = 10.dp) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = Type.Number.copy(fontSize = 20.sp, color = Ink.Text), maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(label.uppercase(), style = Type.Label.copy(fontSize = 9.sp, color = c), maxLines = 1)
        }
    }
}

@Composable
fun PageTabs(pages: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC0B0830))
            .border(1.5.dp, Brush.horizontalGradient(Ink.Edge.map { it.copy(alpha = 0.55f) }), RoundedCornerShape(16.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for ((i, p) in pages.withIndex()) {
            val on = i == selected
            Box(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) Brush.horizontalGradient(Ink.Glossy) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .then(if (on) Modifier.border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(12.dp)) else Modifier)
                    .clickable { if (i != selected) Sfx.play(Sound.TAP); onSelect(i) },
                contentAlignment = Alignment.Center
            ) { Text(p.uppercase(), style = Type.Label.copy(fontSize = 13.sp, color = if (on) Color.White else Color(0xFFA9B4FF)), maxLines = 1) }
        }
    }
}

@Composable
private fun Challenges(progress: Progress) {
    val left = progress.msToNextDay()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = Ink.Gold, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text("TODAY", style = Type.Heading)
            Spacer(Modifier.weight(1f))
            Label("New in ${left / 3_600_000}h ${(left / 60_000) % 60}m", color = Ink.Cyan)
        }
        for ((c, v) in progress.challenges()) {
            val done = v >= c.target
            Panel(Modifier.fillMaxWidth(), accent = if (done) Ink.Gold else Ink.Violet, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Badge(if (done) Icons.Rounded.TaskAlt else Icons.Rounded.Bolt, if (done) Ink.Gold else Ink.Violet)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.title, style = Type.Strong.copy(fontWeight = FontWeight(800)))
                        Text(c.text, style = Type.Small.copy(color = Ink.Dim))
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Meter(v.toFloat() / c.target, Modifier.weight(1f), colors = if (done) listOf(Ink.GoldDeep, Ink.Gold) else listOf(Ink.Electric, Ink.Violet), height = 5.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("${v.coerceAtMost(c.target)}/${c.target}", style = Type.Label.copy(color = Ink.Dim))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("+${c.xp}\nXP", style = Type.Label.copy(color = Ink.Gold, lineHeight = 14.sp), textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun Badge(icon: androidx.compose.ui.graphics.vector.ImageVector, c: Color, locked: Boolean = false) {
    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .background(if (locked) Brush.linearGradient(listOf(Ink.Raised, Ink.Raised)) else Brush.linearGradient(listOf(c.copy(alpha = 0.45f), c.copy(alpha = 0.12f))))
            .border(1.dp, if (locked) Ink.Line else c.copy(alpha = 0.8f), CircleShape),
        contentAlignment = Alignment.Center
    ) { Icon(if (locked) Icons.Rounded.Lock else icon, null, tint = if (locked) Ink.Faint else Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun Achievements(progress: Progress) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("${progress.achievementsDone()} of ${Achievement.entries.size} earned", color = Ink.Text, style = Type.LabelBig)
        }
        for (a in Achievement.entries) {
            val v = progress.achievement(a)
            val done = v >= a.target
            Panel(Modifier.fillMaxWidth(), accent = if (done) Ink.Gold else Ink.Line, padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Badge(Icons.Rounded.EmojiEvents, Ink.Gold, locked = !done && v == 0)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.title, style = Type.Strong.copy(fontWeight = FontWeight(800), color = if (done) Ink.Gold else Ink.Text))
                        Text(a.text, style = Type.Small.copy(color = Ink.Dim))
                        if (!done && a.target > 1) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Meter(v.toFloat() / a.target, Modifier.weight(1f), height = 5.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("$v/${a.target}", style = Type.Label.copy(color = Ink.Dim))
                            }
                        }
                    }
                    if (done) Text("EARNED", style = Type.Label.copy(color = Ink.Gold))
                }
            }
        }
    }
}

@Composable
private fun Leaderboards(progress: Progress) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(Modifier.fillMaxWidth(), accent = Ink.Violet, padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(Icons.Rounded.Leaderboard, Ink.Violet)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Global, weekly and per-song boards", style = Type.Strong.copy(fontWeight = FontWeight(800)))
                    Text("They open with player accounts. Until then, here are your own bests.", style = Type.Small.copy(color = Ink.Dim))
                }
            }
        }
        Label("Your bests", color = Ink.Text, style = Type.LabelBig)
        for (l in Campaign.levels.filter { Campaign.here(it) }) {
            for (d in Difficulty.entries) {
                val r = progress.record(l.number, d)
                Panel(Modifier.fillMaxWidth(), accent = Ink.difficulty(d), corner = 16.dp, padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l.code, style = Type.Strong.copy(fontWeight = FontWeight(900), color = Ink.Dim), modifier = Modifier.width(30.dp))
                        Column(Modifier.weight(1f)) {
                            Text(l.title.uppercase(), style = Type.Strong.copy(fontWeight = FontWeight(800)))
                            Text(d.label.uppercase(), style = Type.Label.copy(color = Ink.difficulty(d)))
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(r?.let { scoreText(it.score) } ?: "—", style = Type.Number.copy(fontSize = 18.sp))
                            if (r != null) Stars(r.stars, 11.dp, gap = 2.dp)
                        }
                    }
                }
            }
        }
    }
}
