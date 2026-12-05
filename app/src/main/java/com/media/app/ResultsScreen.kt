package com.media.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

// ============================================================================
//  RESULTS - how it went, what it earned, and one tap to go again
//
//  The grade lands first, then the numbers. Early and late are counted, and
//  when the hits lean one way the screen offers to fix the timing there and
//  then. "Play again" is the big button: the next try is the point.
// ============================================================================

@Composable
fun ResultsScreen(
    outcome: Outcome,
    onAgain: () -> Unit,
    onHarder: (Difficulty) -> Unit,
    onSongs: () -> Unit
) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    val run = outcome.run
    val acc = run.finalAccuracy
    val grade = Grade.of(acc)
    val reward = outcome.reward
    val landed = remember { Animatable(1.6f) }
    LaunchedEffect(Unit) { landed.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
    BackHandler { onSongs() }
    val glow = Color(outcome.look.palette.main)

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(glow.copy(alpha = 0.28f), Ink.Ground, Ink.Ground))
        )
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            GradeBlock(outcome, landed.value)
            Spacer(Modifier.height(16.dp))
            ScoreBlock(outcome, reward)
            Spacer(Modifier.height(18.dp))
            Stats(run)
            TimingHint(run, progress)
            Spacer(Modifier.height(18.dp))
            RewardBlock(reward)
            Spacer(Modifier.height(24.dp))
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Play again", primary = true, onClick = onAgain, modifier = Modifier.fillMaxWidth())
                val next = Difficulty.entries.getOrNull(outcome.diff.ordinal + 1)
                if (!run.failed && next != null && acc >= 0.9f) {
                    PillButton("Try it on ${next.label}", onClick = { onHarder(next) }, modifier = Modifier.fillMaxWidth())
                }
                PillButton("Songs", onClick = onSongs, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun GradeBlock(outcome: Outcome, landed: Float) {
    val run = outcome.run
    val grade = Grade.of(run.finalAccuracy)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Image(
                outcome.look.image, null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(outcome.song.title, style = Type.Strong, maxLines = 1)
                Text(outcome.diff.label + " · ★" + outcome.chart.level, style = Type.Small.copy(color = Ink.Dim))
            }
        }
        Spacer(Modifier.height(20.dp))
        if (run.failed) {
            Text("The light went out", style = Type.Title, textAlign = TextAlign.Center)
            Text("${(run.judged * 100f / run.total).roundToInt()}% of the song played", style = Type.Small.copy(color = Ink.Dim))
        } else {
            Text(
                grade.label, style = Type.Hero.copy(fontSize = 96.sp, color = gradeColor(grade)),
                modifier = Modifier.scale(landed)
            )
            val tag = when {
                run.allPerfect -> "ALL PERFECT"
                run.fullCombo -> "FULL COMBO"
                else -> null
            }
            if (tag != null) Text(tag, style = Type.Micro.copy(color = Ink.Gold))
        }
    }
}

@Composable
private fun ScoreBlock(outcome: Outcome, reward: Reward) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("%,d".format(outcome.run.score), style = Type.Title)
        val prev = reward.previous
        when {
            reward.newBest && prev != null -> Text(
                "New best · +${"%,d".format(outcome.run.score - prev.score)}", style = Type.Small.copy(color = Ink.Good)
            )
            reward.newBest -> Text("First clear", style = Type.Small.copy(color = Ink.Good))
            prev != null -> Text(
                "Best ${"%,d".format(prev.score)} · ${"%,d".format(prev.score - outcome.run.score)} to go",
                style = Type.Small.copy(color = Ink.Dim)
            )
        }
    }
}

@Composable
private fun Stats(run: Run) {
    Column(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row {
            Stat("Accuracy", "%.1f%%".format(run.finalAccuracy * 100f), Modifier.weight(1f))
            Stat("Max combo", "${run.maxCombo} / ${run.total}", Modifier.weight(1f))
            Stat("Surges", run.surges.toString(), Modifier.weight(1f))
        }
        Row {
            Stat("Perfect", run.counts[0].toString(), Modifier.weight(1f), Ink.Accent)
            Stat("Great", run.counts[1].toString(), Modifier.weight(1f))
            Stat("Good", run.counts[2].toString(), Modifier.weight(1f), Ink.Dim)
            Stat("Miss", (run.total - run.counts[0] - run.counts[1] - run.counts[2]).toString(), Modifier.weight(1f), Ink.Bad)
        }
        Row {
            Stat("Early", run.early.toString(), Modifier.weight(1f), Ink.Dim)
            Stat("Late", run.late.toString(), Modifier.weight(1f), Ink.Dim)
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, color: Color = Ink.Text) {
    Column(modifier) {
        Text(label, style = Type.Small.copy(color = Ink.Faint))
        Text(value, style = Type.Number.copy(color = color))
    }
}

/** When the hits lean one way, offer to move the timing by that much. */
@Composable
private fun TimingHint(run: Run, progress: Progress) {
    var applied by remember { mutableStateOf(false) }
    if (run.hitCount < 30) return
    val median = run.medianOffsetMs()
    if (abs(median) < 22f) return
    val ms = median.roundToInt()
    Spacer(Modifier.height(12.dp))
    Column(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.Fill).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            if (applied) "Timing moved by ${if (ms > 0) "+" else ""}$ms ms. Notes will line up next run."
            else "You hit ${abs(ms)} ms ${if (ms > 0) "late" else "early"} on average. Bluetooth headphones often do this.",
            style = Type.Small.copy(color = Ink.Dim)
        )
        if (!applied) {
            PillButton("Fix my timing", onClick = {
                val s = progress.settings
                progress.update(GameSettings((s.offsetMs + ms).coerceIn(-300, 500), s.speed, s.haptics, s.effects, s.difficulty))
                applied = true
            }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun RewardBlock(reward: Reward) {
    Column(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("+${reward.xp} XP", style = Type.Section.copy(color = Ink.Accent), modifier = Modifier.weight(1f))
            if (reward.daily) Text("Today's song · 2×", style = Type.Micro.copy(color = Ink.Gold))
        }
        if (reward.levelAfter > reward.levelBefore) {
            Text("Level up! You are level ${reward.levelAfter}.", style = Type.Strong.copy(color = Ink.Gold))
        }
        val streakText = when {
            reward.usedFreeze -> "A freeze kept your streak: ${reward.streak} days."
            reward.streakGrew && reward.streak == 1 -> "Streak started. Come back tomorrow for day 2."
            reward.streakGrew -> "${reward.streak}-day streak!"
            else -> "${reward.streak}-day streak, kept for today."
        }
        Text(streakText, style = Type.Small.copy(color = Ink.Flame))
        if (reward.earnedFreeze) Text("A week in a row: you earned a streak freeze.", style = Type.Small.copy(color = Ink.Dim))
    }
}
