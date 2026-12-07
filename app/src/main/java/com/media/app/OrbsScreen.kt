package com.media.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OndemandVideo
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.exp

// ============================================================================
//  ORBS - the collection: every orb, what it costs, and the one in play
//
//  Orbs are bought with coins, and coins are earned by playing: finishing
//  songs, stars, the day's challenges and achievements, or by choosing to
//  watch a short video (a few a day). Nothing here costs real money.
// ============================================================================

/** A coin: gold, rimmed, with an orb's ring stamped in it. */
fun DrawScope.coin(c: Offset, r: Float) {
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF1B8), Ink.Gold, Ink.GoldDeep), Offset(c.x - r * 0.3f, c.y - r * 0.35f), r * 1.4f), r, c)
    drawCircle(Color(0xFF9A5B00), r * 0.92f, c, style = Stroke(r * 0.12f))
    drawCircle(Color(0xFFB86E00), r * 0.48f, c, style = Stroke(r * 0.16f))
    drawCircle(Color.White.copy(alpha = 0.7f), r * 0.14f, Offset(c.x - r * 0.42f, c.y - r * 0.42f))
}

@Composable
fun CoinIcon(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { coin(center, this.size.minDimension / 2f) }
}

/** The player's coins, as a chip; tapping it opens the orbs when [onClick] is given. */
@Composable
fun CoinChip(coins: Int, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Row(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(Brush.verticalGradient(listOf(Color(0xE63A2A0C), Color(0xF0180F05))))
            .border(1.5.dp, Brush.horizontalGradient(listOf(Ink.Gold, Ink.GoldDeep.copy(alpha = 0.7f))), RoundedCornerShape(19.dp))
            .then(if (onClick != null) Modifier.clickable { Sfx.play(Sound.TAP); onClick() } else Modifier)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoinIcon(19.dp)
        Spacer(Modifier.width(6.dp))
        Text("%,d".format(coins), style = Type.Number.copy(fontSize = 18.sp, color = Color(0xFFFFE6A8)), maxLines = 1)
    }
}

/** [skin], turning slowly, glowing on the beat of a song only it hears. */
@Composable
fun OrbPreview(skin: OrbSkin, modifier: Modifier = Modifier, dim: Boolean = false) {
    val t by rememberInfiniteTransition(label = "orb").animateFloat(0f, 60f, infiniteRepeatable(tween(60_000, easing = LinearEasing)), label = "t")
    Canvas(modifier) {
        val r = size.minDimension * (if (skin == OrbSkin.SATURN) 0.24f else 0.34f)
        val c = Offset(size.width / 2f, size.height / 2f)
        val beat = exp(-((t % 0.5f) / 0.5f) * 4f)
        val glow = OrbArt.trail(skin, Ink.Cyan, Ink.Pink)
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = if (dim) 0.12f else 0.35f + 0.15f * beat), Color.Transparent), c, r * 2.2f), r * 2.2f, c, blendMode = BlendMode.Plus)
        OrbArt.draw(this, skin, c.x, c.y, r, r, if (dim) 0.45f else 1f, t, beat, Ink.Cyan, Ink.Pink)
    }
}

@Composable
fun OrbsScreen(onTab: (Tab) -> Unit) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    @Suppress("UNUSED_VARIABLE") val follow = progress.version
    val p = progress.profile
    var focus by remember { mutableStateOf(progress.orb) }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ink.Midnight, Ink.Ground)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Label("Collection", color = Ink.Cyan, style = Type.LabelBig)
                    Text("ORBS", style = Type.Title)
                }
                CoinChip(p.coins)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Showcase(focus, progress) { focus = it }
                Spacer(Modifier.height(14.dp))
                if (Ads.enabled) {
                    FreeCoins(progress)
                    Spacer(Modifier.height(14.dp))
                }
                for (row in OrbSkin.entries.chunked(2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (s in row) OrbCard(s, progress, s == focus, Modifier.weight(1f)) { focus = s }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Earn coins by finishing songs, earning stars, the day's challenges and achievements, or with a short video. Every orb is earned in the game; none costs money.",
                    style = Type.Small.copy(color = Ink.Faint), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                )
                Spacer(Modifier.height(20.dp))
            }
            NavBar(Tab.ORBS, onTab)
        }
    }
}

/**
 * The Orbs tab's icon: a ringed orb, the ring crossing in front of it
 * (even-odd: where ring and orb overlap is cut away, so the ring reads).
 */
val OrbIcon: ImageVector by lazy {
    ImageVector.Builder("Orb", 24.dp, 24.dp, 24f, 24f)
        .addGroup(rotate = -24f, pivotX = 12f, pivotY = 12f)
        .addPath(
            addPathNodes(
                "M5.6,12a6.4,6.4 0 1,0 12.8,0a6.4,6.4 0 1,0 -12.8,0Z" +
                    "M0.8,12a11.2,3.7 0 1,0 22.4,0a11.2,3.7 0 1,0 -22.4,0Z" +
                    "M3.1,12a8.9,2.0 0 1,0 17.8,0a8.9,2.0 0 1,0 -17.8,0Z"
            ),
            fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd
        )
        .clearGroup()
        .build()
}

/** A rewarded video for coins, Coins.ADS_PER_DAY times a day. */
@Composable
private fun FreeCoins(progress: Progress) {
    val context = LocalContext.current
    val left = progress.coinVideosLeft()
    Panel(Modifier.fillMaxWidth(), accent = Ink.Gold, padding = 14.dp, corner = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CoinIcon(34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("+${Coins.PER_AD} free coins", style = Type.Strong)
                Text(
                    if (left > 0) "Short video · $left left today" else "All used today. More tomorrow",
                    style = Type.Small.copy(color = Ink.Dim, fontSize = 12.sp), maxLines = 2
                )
            }
            Spacer(Modifier.width(8.dp))
            GlowButton(
                when { left == 0 -> "Done"; Ads.offerable -> "Watch"; else -> "Loading" },
                icon = Icons.Rounded.OndemandVideo, height = 44.dp, enabled = left > 0 && Ads.offerable,
                colors = listOf(Color(0xFFE09A1F), Color(0xFFFF8A3D), Color(0xFFFF4FD8))
            ) {
                val a = context.activity() ?: return@GlowButton
                Ads.show(a) { if (it == Ads.Result.EARNED) { progress.coinVideoWatched(); Sfx.play(Sound.STAR) } }
            }
        }
    }
}

/** The orb in focus, large, with what it takes. */
@Composable
private fun Showcase(skin: OrbSkin, progress: Progress, onBought: (OrbSkin) -> Unit) {
    val p = progress.profile
    val owned = progress.owns(skin)
    val equipped = progress.orb == skin
    val missing = if (owned) null else Coins.missing(skin, p.coins, p.level)
    Panel(Modifier.fillMaxWidth(), padding = 16.dp, corner = 26.dp) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            OrbPreview(skin, Modifier.fillMaxWidth().height(190.dp))
            Text(skin.title.uppercase(), style = Type.Hero.copy(fontSize = 32.sp), maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(skin.look, style = Type.Body.copy(color = Ink.Dim), textAlign = TextAlign.Center)
            Spacer(Modifier.height(14.dp))
            when {
                equipped -> GhostButton("In play", Modifier.fillMaxWidth(), icon = Icons.Rounded.Check, enabled = false) {}
                owned -> GlowButton("Hop with it", Modifier.fillMaxWidth(), height = 56.dp) { progress.select(skin) }
                missing == null -> GlowButton(
                    "Buy  ·  %,d".format(skin.price), Modifier.fillMaxWidth(), height = 56.dp,
                    colors = listOf(Color(0xFFE09A1F), Color(0xFFFF8A3D), Color(0xFFFF4FD8)), sound = Sound.STAR
                ) { if (progress.buy(skin)) onBought(skin) }
                else -> GhostButton(missing, Modifier.fillMaxWidth(), icon = Icons.Rounded.Lock, enabled = false) {}
            }
        }
    }
}

@Composable
private fun OrbCard(skin: OrbSkin, progress: Progress, focused: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = progress.profile
    val owned = progress.owns(skin)
    val equipped = progress.orb == skin
    val shape = RoundedCornerShape(20.dp)
    val edge = when {
        focused -> Brush.linearGradient(Ink.Edge)
        equipped -> Brush.linearGradient(listOf(Ink.Cyan, Ink.Cyan))
        else -> Brush.linearGradient(listOf(Ink.LineStrong, Ink.Line))
    }
    Column(
        modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xE61A1450), Color(0xF00A0928))))
            .border(if (focused) 2.dp else 1.5.dp, edge, shape)
            .clickable { Sfx.play(Sound.TAP); onClick() }
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OrbPreview(skin, Modifier.fillMaxWidth().aspectRatio(1.4f), dim = !owned && p.level < skin.minLevel)
        Text(skin.title.uppercase(), style = Type.Section.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(22.dp)) {
            when {
                equipped -> Label("In play", color = Ink.Cyan)
                owned -> Label("Owned", color = Ink.Good)
                p.level < skin.minLevel -> {
                    Icon(Icons.Rounded.Lock, null, tint = Ink.Faint, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Label("Level ${skin.minLevel}", color = Ink.Faint)
                }
                else -> {
                    CoinIcon(15.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("%,d".format(skin.price), style = Type.Number.copy(fontSize = 15.sp, color = if (p.coins >= skin.price) Color(0xFFFFE6A8) else Ink.Faint))
                }
            }
        }
    }
}
