package com.media.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ============================================================================
//  RESULTS - what the run was worth
//
//  Stars first (they arrive one by one), the score counting up, a new
//  record if it is one, then the run in numbers: accuracy, max combo, each
//  judgement. Then what it earned: experience, the day's challenges,
//  achievements, levels unlocked. Replay, the next level, or the campaign.
// ============================================================================

@Composable
fun ResultsScreen(outcome: Outcome, onReplay: () -> Unit, onNext: (CampaignLevel) -> Unit, onLevels: () -> Unit) {
    val run = outcome.run
    val reward = outcome.reward
    val s = reward.summary
    val stars = s.stars
    val lit = remember { List(3) { Animatable(0f) } }
    val score = remember { Animatable(0f) }
    val rest = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { score.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
        // The count: a tick as the score climbs, rising with it, slowing as it slows.
        if (s.score > 0) launch {
            var last = -1f
            while (score.value < 0.995f) {
                val v = score.value
                if (v - last > 0.035f) { Sfx.play(Sound.TICK, rate = 0.85f + 0.65f * v); last = v }
                delay(40)
            }
        }
        delay(350)
        for (i in 0 until stars) {
            launch { lit[i].animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow)) }
            // Each star a step higher: A, B, E.
            Sfx.play(Sound.STAR, rate = STAR_RATES[i], gapMs = 0L)
            delay(280)
        }
        if (reward.newRecord) { delay(220); Sfx.play(Sound.RECORD) }
        if (reward.levelAfter > reward.levelBefore) launch { delay(900); Sfx.play(Sound.LEVEL_UP) }
        rest.animateTo(1f, tween(500))
    }
    val next = Campaign.next(outcome.level.campaign.number)
    val nextPlayable = next != null && Campaign.playable(next, Progress.get(androidx.compose.ui.platform.LocalContext.current))

    Box(Modifier.fillMaxSize().background(Ink.Ground)) {
        LevelArt(outcome.level.campaign.world, Modifier.fillMaxWidth().height(420.dp), animated = true, horizon = 0.62f, core = false)
        Box(Modifier.fillMaxWidth().height(420.dp).background(Brush.verticalGradient(0f to Color(0xCC03050C), 0.5f to Color(0x8803050C), 1f to Ink.Ground)))
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(18.dp))
            Label("Level ${outcome.level.campaign.code} · ${outcome.diff.label}", color = Ink.Cyan, style = Type.LabelBig)
            Spacer(Modifier.height(6.dp))
            Text(outcome.level.campaign.title.uppercase(), style = Type.Hero.copy(letterSpacing = 0.04.em))
            Spacer(Modifier.height(4.dp))
            Label(
                when {
                    run.allPerfect -> "All perfect"
                    run.fullCombo -> "Full combo"
                    stars == 0 -> "Track complete · 70% for a star"
                    else -> "Track complete"
                },
                color = if (run.fullCombo) Ink.Gold else Ink.Dim
            )
            Spacer(Modifier.height(18.dp))
            Stars(stars, 64.dp, gap = 14.dp, lit = FloatArray(3) { lit[it].value })
            Spacer(Modifier.height(18.dp))
            Text(scoreText((s.score * score.value).toLong()), style = Type.Display.copy(fontSize = 48.sp, letterSpacing = (-0.01).em))
            Spacer(Modifier.height(6.dp))
            if (reward.newRecord) {
                Box(
                    Modifier.scale(0.9f + 0.1f * rest.value).clip(RoundedCornerShape(12.dp))
                        .background(Brush.horizontalGradient(listOf(Ink.GoldDeep, Ink.Gold)))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) { Text(if (reward.previous == null) "FIRST CLEAR" else "NEW RECORD", style = Type.Label.copy(color = Color(0xFF2A1A00), fontSize = 12.sp)) }
            } else if (reward.previous != null) {
                Label("Best ${scoreText(reward.previous.score)}", color = Ink.Faint)
            }
            Spacer(Modifier.height(20.dp))

            Panel(Modifier.fillMaxWidth(), padding = 16.dp) {
                Column {
                    Row {
                        Big("Accuracy", "%.2f%%".format(s.accuracy * 100f), Modifier.weight(1f))
                        Big("Max combo", "${s.maxCombo}", Modifier.weight(1f))
                        Big("Tiles", "${run.total}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(16.dp))
                    for (j in Judgement.entries) {
                        val n = run.counts[j.ordinal]
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                            Text(j.label.uppercase(), style = Type.Label.copy(color = Ink.judgement(j)), modifier = Modifier.width(72.dp))
                            Meter(if (run.total == 0) 0f else n.toFloat() / run.total * rest.value, Modifier.weight(1f), colors = listOf(Ink.judgement(j).copy(alpha = 0.7f), Ink.judgement(j)), height = 6.dp)
                            Text("$n", style = Type.Strong.copy(fontWeight = FontWeight(800)), modifier = Modifier.width(48.dp).padding(start = 10.dp))
                        }
                    }
                    if (run.early + run.late > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text("Early ${run.early}  ·  Late ${run.late}", style = Type.Small.copy(color = Ink.Faint))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Rewards(reward, rest.value)
            Spacer(Modifier.height(18.dp))
            if (next != null) {
                if (nextPlayable) {
                    GlowButton("Next level", Modifier.fillMaxWidth(), icon = Icons.Rounded.SkipNext) { onNext(next) }
                } else {
                    GlowButton("Replay", Modifier.fillMaxWidth(), icon = Icons.Rounded.Replay, sound = Sound.PLAY, onClick = onReplay)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (nextPlayable) GhostButton("Replay", Modifier.weight(1f), icon = Icons.Rounded.Replay, onClick = onReplay)
                GhostButton("Levels", Modifier.weight(1f), icon = Icons.Rounded.Map, onClick = onLevels)
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

private val STAR_RATES = floatArrayOf(1f, 1.1225f, 1.4983f)

@Composable
private fun Big(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = Type.Number)
        Spacer(Modifier.height(2.dp))
        Label(label, color = Ink.Faint)
    }
}

@Composable
private fun Rewards(r: Reward, k: Float) {
    Panel(Modifier.fillMaxWidth(), accent = Ink.Gold, padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Rewards", color = Ink.Text, style = Type.LabelBig)
                Spacer(Modifier.weight(1f))
                Text("+${(r.xp * k).toInt()} XP", style = Type.Strong.copy(color = Ink.Gold, fontWeight = FontWeight(900)))
            }
            val (into, need) = Leveling.within(Progress.get(androidx.compose.ui.platform.LocalContext.current).profile.xp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                LevelRing(r.levelAfter, into.toFloat() / need, 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (r.levelAfter > r.levelBefore) "Level up! Player level ${r.levelAfter}" else "Player level ${r.levelAfter}", style = Type.Strong.copy(color = if (r.levelAfter > r.levelBefore) Ink.Gold else Ink.Text))
                    Spacer(Modifier.height(4.dp))
                    Meter(into.toFloat() / need, Modifier.fillMaxWidth(), height = 5.dp)
                }
            }
            if (r.coins > 0) CoinsLine(r, k)
            if (r.streakGrew) RewardLine(Icons.Rounded.LocalFireDepartment, "Streak: ${r.streak} day${if (r.streak == 1) "" else "s"}", Ink.Amber)
            for (c in r.challengesDone) RewardLine(Icons.Rounded.TaskAlt, "Challenge complete · ${c.title}", Ink.Good, "+${c.xp} XP")
            for (a in r.achievements) RewardLine(Icons.Rounded.EmojiEvents, "Achievement · ${a.title}", Ink.Gold)
            for (l in r.unlocked) RewardLine(Icons.Rounded.LockOpen, "Unlocked · Level ${l.code} ${l.title}", Ink.Violet, if (!Campaign.here(l)) (if (Online.catalogue.containsKey(l.number)) "Download it in Levels" else "Coming soon") else null)
        }
    }
}

/** The coins the run earned, the next orb they go towards, and a video for as many again. */
@Composable
private fun CoinsLine(r: Reward, k: Float) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val progress = Progress.get(context)
    var doubled by remember { mutableStateOf(false) }
    val p = progress.profile
    val next = OrbSkin.entries.firstOrNull { !progress.owns(it) && p.level >= it.minLevel }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CoinIcon(30.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("Coins · %,d".format(p.coins), style = Type.Strong.copy(fontSize = 14.sp))
            if (next != null) Text(
                if (p.coins >= next.price) "Enough for the ${next.title} orb" else "${next.title} orb: ${"%,d".format(next.price - p.coins)} to go",
                style = Type.Small.copy(color = Ink.Faint, fontSize = 12.sp), maxLines = 1
            )
        }
        Text("+${((if (doubled) 2 else 1) * r.coins * k).toInt()}", style = Type.Strong.copy(color = Color(0xFFFFE6A8), fontWeight = FontWeight(900)))
    }
    // Once the count is in: a rewarded video for the same coins again, if one is ready.
    if (!doubled && k >= 0.99f && Ads.offerable) {
        GlowButton(
            "Watch video: 2× coins", Modifier.fillMaxWidth(), icon = Icons.Rounded.OndemandVideo, height = 50.dp,
            colors = listOf(Color(0xFFE09A1F), Color(0xFFFF8A3D), Color(0xFFFF4FD8)), sound = Sound.TAP
        ) {
            val a = context.activity() ?: return@GlowButton
            Ads.show(a) { if (it == Ads.Result.EARNED && !doubled) { progress.addCoins(r.coins); doubled = true; Sfx.play(Sound.STAR) } }
        }
    }
}

@Composable
private fun RewardLine(icon: ImageVector, text: String, c: Color, tail: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(c.copy(alpha = 0.16f)).border(1.dp, c.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = Type.Strong.copy(fontSize = 14.sp), modifier = Modifier.weight(1f))
        if (tail != null) Text(tail, style = Type.Label.copy(color = Ink.Faint))
    }
}
