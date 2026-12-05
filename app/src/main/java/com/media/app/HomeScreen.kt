package com.media.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// ============================================================================
//  HOME - a reason to play today, and every song as a level
//
//  Level and streak at the top; today's song, with double experience; the
//  difficulty; Via's Originals; then the phone's own music, each with its
//  best grade. One tap on a song plays it.
// ============================================================================

@Composable
fun HomeScreen(
    library: List<Song>,
    libraryScanned: Boolean,
    libraryAllowed: Boolean,
    onAllow: () -> Unit,
    onPlay: (Song, Boolean) -> Unit,
    onSettings: () -> Unit
) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    val settings = progress.settings
    val diff = settings.difficulty
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember(library) { Library.originals + library }
    // Chosen once the phone's music is in, then kept all day.
    val daily = remember(all, libraryScanned, progress.today()) { if (libraryScanned) progress.daily(all) else null }
    val shown = remember(library, query) {
        if (query.isBlank()) library
        else library.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    }
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // Today's song is the one most likely played next: hear it now, while the
    // list is read, so it starts at once. Leaving the screen stops it.
    LaunchedEffect(daily?.key) {
        val d = daily ?: return@LaunchedEffect
        if (d.original != null || Levels.heard(context, d)) return@LaunchedEffect
        delay(1500)
        Levels.shape(context, d)
    }

    LazyColumn(
        Modifier.fillMaxSize().background(Ink.Ground).statusBarsPadding(),
        contentPadding = PaddingValues(bottom = bottom + 24.dp)
    ) {
        item(key = "top") { TopRow(progress, onSettings) }
        item(key = "level") { LevelRow(progress) }
        if (daily != null) item(key = "daily") { DailyCard(daily, progress, diff, onPlay) }
        item(key = "diff") {
            Segmented(
                Difficulty.entries, diff, { it.label },
                { progress.update(GameSettings(settings.offsetMs, settings.speed, settings.haptics, settings.effects, it)) },
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
            )
        }
        item(key = "origHead") { Header("Via Originals") }
        items(Library.originals, key = { it.key }) { SongRow(it, progress, diff) { onPlay(it, false) } }
        item(key = "libHead") { Header("Your music") }
        if (!libraryAllowed) {
            item(key = "allow") { AllowCard(onAllow) }
        } else if (library.isEmpty()) {
            item(key = "empty") {
                Text(
                    "No songs on this phone yet. Songs you add (MP3, M4A, FLAC, OGG, WAV) show up here as levels.",
                    style = Type.Small.copy(color = Ink.Dim), modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
        } else {
            if (library.size > 8) item(key = "search") { SearchField(query) { query = it } }
            items(shown, key = { it.key }) { SongRow(it, progress, diff) { onPlay(it, false) } }
        }
    }
}

@Composable
private fun TopRow(progress: Progress, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Via", style = Type.Title, modifier = Modifier.weight(1f))
        val streak = progress.streakNow()
        val lit = progress.playedToday()
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).background(Ink.Fill).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.LocalFireDepartment, null, tint = if (lit) Ink.Flame else Ink.Faint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(streak.toString(), style = Type.Strong.copy(color = if (lit) Ink.Text else Ink.Dim))
            val freezes = progress.profile.freezes
            if (freezes > 0) {
                Spacer(Modifier.width(10.dp))
                Icon(Icons.Rounded.AcUnit, null, tint = Color7DB4, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(2.dp))
                Text(freezes.toString(), style = Type.Small.copy(color = Ink.Dim))
            }
        }
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings", tint = Ink.Dim) }
    }
}

private val Color7DB4 = androidx.compose.ui.graphics.Color(0xFF7DB4FF)

@Composable
private fun LevelRow(progress: Progress) {
    val xp = progress.profile.xp
    val level = Leveling.levelOf(xp)
    val (into, need) = Leveling.within(xp)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Level $level", style = Type.Strong, modifier = Modifier.weight(1f))
            Text("$into / $need XP", style = Type.Small.copy(color = Ink.Dim))
        }
        Spacer(Modifier.height(8.dp))
        Bar(into.toFloat() / need, Ink.Accent, Modifier.fillMaxWidth())
        val streak = progress.streakNow()
        val hint = when {
            progress.playedToday() -> "Streak kept for today."
            streak > 0 -> "Play a song today to keep your $streak-day streak."
            else -> "Play a song today to start a streak."
        }
        Spacer(Modifier.height(8.dp))
        Text(hint, style = Type.Small.copy(color = Ink.Faint))
    }
}

@Composable
private fun DailyCard(song: Song, progress: Progress, diff: Difficulty, onPlay: (Song, Boolean) -> Unit) {
    val done = progress.dailyDone()
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Ink.Card)
            .clickable { onPlay(song, !done) }
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("TODAY'S SONG", style = Type.Micro.copy(color = Ink.Accent), modifier = Modifier.weight(1f))
            Text(if (done) "Done · come back tomorrow" else "2× XP", style = Type.Micro.copy(color = if (done) Ink.Dim else Ink.Gold))
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(song, 72.dp, 14.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = Type.Section, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist.ifEmpty { durationText(song.durationMs) }, style = Type.Small.copy(color = Ink.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val best = progress.best(song, diff)
                if (best != null) Text("Best ${"%,d".format(best.score)} · ${best.grade.label}", style = Type.Small.copy(color = Ink.Faint))
            }
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(26.dp)).background(Ink.Accent),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Ink.OnAccent, modifier = Modifier.size(30.dp)) }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text.uppercase(), style = Type.Micro.copy(color = Ink.Dim), modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 6.dp))
}

@Composable
private fun SongRow(song: Song, progress: Progress, diff: Difficulty, onClick: () -> Unit) {
    val best = progress.best(song, diff)
    val meta = progress.meta(song)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumb(song, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(song.title, style = Type.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildList {
                if (song.artist.isNotEmpty()) add(song.artist)
                if (song.original == null) add(durationText(song.durationMs))
                if (meta != null && meta.bpm > 0 && song.original == null) add("${meta.bpm} BPM")
            }.joinToString(" · ")
            Text(sub, style = Type.Small.copy(color = Ink.Dim), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val lv = meta?.levels?.getOrNull(diff.ordinal) ?: 0
        if (lv > 0) {
            Text("★$lv", style = Type.Small.copy(color = Ink.Faint))
            Spacer(Modifier.width(10.dp))
        }
        GradeBadge(best)
    }
}

@Composable
private fun AllowCard(onAllow: () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .clip(RoundedCornerShape(22.dp)).background(Ink.Card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Play your own songs", style = Type.Section)
        Text(
            "Via turns every song on your phone into a level, charted from its own beat. Songs stay on your phone; nothing is uploaded.",
            style = Type.Small.copy(color = Ink.Dim)
        )
        PillButton("Allow music access", primary = true, onClick = onAllow, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().height(44.dp)
            .clip(RoundedCornerShape(22.dp)).background(Ink.Fill).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Search, null, tint = Ink.Faint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Find a song", style = Type.Body.copy(color = Ink.Faint))
            BasicTextField(
                query, onChange, singleLine = true, textStyle = Type.Body,
                cursorBrush = SolidColor(Ink.Accent), modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
