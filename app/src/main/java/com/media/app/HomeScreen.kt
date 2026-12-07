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
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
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
    LEVELS("Levels", Icons.Rounded.BarChart),
    ORBS("Orbs", OrbIcon),
    HUB("Hub", Icons.Rounded.EmojiEvents),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

@Composable
fun HomeScreen(onPlay: (CampaignLevel, Difficulty) -> Unit, onTab: (Tab) -> Unit, onOrbs: () -> Unit = {}) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    @Suppress("UNUSED_VARIABLE") val follow = progress.version
    val featured = Campaign.featured(progress)
    val manifest = remember(featured) { Levels.manifest(context, featured) }
    var diff by remember { mutableStateOf(progress.settings.difficulty) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ink.Ground)) {
        // Deep Impact's world, alive; the game's name in its sky, under the player's bar; a
        // path of tiles running out of its horizon with the orb hopping down it on the beat.
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val titleWidth = (maxWidth * 0.88f).coerceAtMost(440.dp)
        val titleTop = statusTop + PlayerBarHeight - 6.dp
        val horizon = titleTop + titleWidth * TitleAspect + 34.dp
        val artHeight = maxOf(ArtHeight, horizon + 260.dp)
        LevelArt(World.DEEP_IMPACT, Modifier.fillMaxWidth().height(artHeight), animated = true, horizon = horizon / artHeight, core = false)
        Box(
            Modifier.fillMaxWidth().height(artHeight)
                .background(Brush.verticalGradient(0f to Color(0x8803050C), 0.16f to Color.Transparent, 0.70f to Color.Transparent, 1f to Ink.Ground))
        )
        HopPathHero(progress.orb, Modifier.fillMaxWidth().padding(top = horizon - 6.dp).height(150.dp))
        Title(titleWidth, Modifier.fillMaxWidth().padding(top = titleTop))
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            PlayerBar(progress, onCoins = onOrbs)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // The card starts under the path's first tiles, wherever the status bar ends.
                Spacer(Modifier.height((horizon + 112.dp - statusTop - PlayerBarHeight).coerceAtLeast(12.dp)))
                FeaturedCard(featured, manifest, progress, diff, onDiff = { diff = it; progress.update(progress.settings.copy(difficulty = it)) }, onPlay = { onPlay(featured, diff) })
                Spacer(Modifier.height(20.dp))
                DailyStrip(progress, onOpen = { onTab(Tab.HUB) })
                Spacer(Modifier.height(16.dp))
            }
            NavBar(Tab.HOME, onTab)
        }
    }
}

private val ArtHeight = 560.dp
private val PlayerBarHeight = 66.dp
private const val TitleAspect = 532f / 1368f   // hopsody_title.webp, height over width

/** The title (tools/make_logo.py paints it) over the world's sky, and the line under it. */
@Composable
internal fun Title(width: Dp, modifier: Modifier = Modifier) {
    val shade = Shadow(Color(0xDD1A0640), Offset(0f, 4f), 14f)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painterResource(R.drawable.hopsody_title), contentDescription = "Hopsody",
            modifier = Modifier.width(width).height(width * TitleAspect), contentScale = ContentScale.FillWidth
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(34.dp).height(1.5.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Color.White))))
            Spacer(Modifier.width(12.dp))
            Text("HOP TO THE BEAT", style = Type.LabelBig.copy(color = Color.White, fontSize = 17.sp, letterSpacing = 0.34.em, shadow = shade), modifier = Modifier.padding(start = 6.dp))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.width(34.dp).height(1.5.dp).background(Brush.horizontalGradient(listOf(Color.White, Color.Transparent))))
        }
    }
}

/**
 * The home's stage: glowing tiles running from the horizon towards the
 * player, coming on one a beat, and the orb hopping from each to the next.
 */
@Composable
internal fun HopPathHero(orb: OrbSkin, modifier: Modifier = Modifier) {
    // Nine beats round, the path's nine bends with them, so the loop has no seam.
    val time by rememberInfiniteTransition(label = "hop").animateFloat(
        0f, 9f, infiniteRepeatable(tween(560 * 9, easing = LinearEasing)), label = "beats"
    )
    val tile = Path()
    Canvas(modifier) {
        val n = time.toInt().coerceIn(0, 8)
        val beat = time - n
        val w = size.width
        val h = size.height
        val cx = w / 2f
        // Depth 0 is the near edge (the card's top); each tile one step further, the path weaving.
        val lanes = floatArrayOf(0f, -0.55f, 0.35f, -0.2f, 0.6f, -0.45f, 0.15f, 0.5f, -0.3f)
        fun k(z: Float) = 1f / (1f + z * 0.62f)
        val unit = w * 0.36f
        for (i in 8 downTo 0) {
            val z = i + 0.55f - beat
            if (z < -0.2f) continue
            val kk = k(z)
            val x = cx + lanes[(i + n) % 9] * unit * kk
            val yy = h * (0.04f + 0.96f * (kk - k(9f)) / (1f - k(9f)))
            val hw = unit * 0.36f * kk
            val hd = unit * 0.13f * kk
            val a = ((9f - z) / 3f).coerceIn(0f, 1f)
            // The side, then the glossy top, then its neon rim.
            tile.reset()
            tile.moveTo(x - hw, yy); tile.lineTo(x + hw, yy); tile.lineTo(x + hw * 0.98f, yy + hd * 0.55f); tile.lineTo(x - hw * 0.98f, yy + hd * 0.55f); tile.close()
            drawPath(tile, Color(0xFF3A1488).copy(alpha = a))
            tile.reset()
            tile.moveTo(x - hw * 0.9f, yy - hd); tile.lineTo(x + hw * 0.9f, yy - hd); tile.lineTo(x + hw, yy); tile.lineTo(x - hw, yy); tile.close()
            drawPath(tile, Brush.verticalGradient(listOf(Color(0xFFB17CFF), Color(0xFF6D28D9)), yy - hd, yy), alpha = a)
            drawPath(tile, Brush.horizontalGradient(listOf(Ink.Pink, Color(0xFFFFB8F0), Ink.Cyan), x - hw, x + hw), alpha = a, style = Stroke(2.2f * kk + 0.8f))
            drawCircle(Ink.Pink.copy(alpha = 0.18f * a), radius = hw * 1.15f, center = Offset(x, yy - hd * 0.5f), blendMode = BlendMode.Plus)
        }
        // The orb: on tile 0 at the beat, up between, down on the next.
        val t = beat
        val z0 = 0.55f - t
        val x0 = cx + lanes[n % 9] * unit * k(z0.coerceAtLeast(0f))
        val z1 = 1.55f - t
        val x1 = cx + lanes[(n + 1) % 9] * unit * k(z1)
        val oz = z0 + (z1 - z0) * t
        val ok = k(oz.coerceAtLeast(0f))
        val ox = x0 + (x1 - x0) * (t * t * (3f - 2f * t))
        val baseY = h * (0.04f + 0.96f * (ok - k(9f)) / (1f - k(9f)))
        val lift = 4f * t * (1f - t) * unit * 0.55f * ok
        val r = unit * 0.2f * ok
        val oy = baseY - unit * 0.13f * ok * 0.5f - r - lift
        drawOval(Color.Black.copy(alpha = 0.35f * (1f - lift / (unit * 0.6f))), topLeft = Offset(ox - r, baseY - unit * 0.06f * ok - r * 0.22f), size = androidx.compose.ui.geometry.Size(r * 2f, r * 0.44f))
        drawCircle(OrbArt.trail(orb, Ink.Cyan, Ink.Pink).copy(alpha = 0.25f), radius = r * 1.5f, center = Offset(ox, oy), blendMode = BlendMode.Plus)
        // The player's own orb, landing on the beat.
        OrbArt.draw(this, orb, ox, oy, r, r, 1f, time * 0.56f, kotlin.math.exp(-t * 5f), Ink.Cyan, Ink.Pink)
    }
}

@Composable
fun PlayerBar(progress: Progress, onCoins: (() -> Unit)?) {
    val p = progress.profile
    val (into, need) = Leveling.within(p.xp)
    Row(Modifier.fillMaxWidth().height(PlayerBarHeight).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        LevelRing(p.level, into.toFloat() / need, 52.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Label("Player level", color = Ink.Dim)
            Text("$into / $need XP", style = Type.Number.copy(fontSize = 15.sp), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
            Spacer(Modifier.height(3.dp))
            Meter(into.toFloat() / need, Modifier.width(96.dp), height = 5.dp)
        }
        StatChip(Icons.Rounded.LocalFireDepartment, "${progress.streakNow()}", Ink.Amber)
        Spacer(Modifier.width(6.dp))
        StatChip(Icons.Rounded.Star, "${Campaign.totalStars(progress)}", Ink.Gold)
        Spacer(Modifier.width(6.dp))
        // The coins open the orbs; Settings has its own tab below.
        CoinChip(p.coins, onClick = onCoins)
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
    Panel(Modifier.fillMaxWidth(), padding = 18.dp, corner = 26.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("LEVEL ${level.code}", style = Type.LabelBig.copy(color = Ink.Cyan, fontSize = 18.sp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(5.dp).clip(CircleShape).background(Ink.Dim))
                Spacer(Modifier.width(8.dp))
                Label(
                    when {
                        progress.completed(level.number) -> "Campaign"
                        level.number == 1 -> "Start here"
                        else -> "Up next"
                    },
                    color = Ink.Dim, style = Type.LabelBig
                )
                Spacer(Modifier.weight(1f))
                ReadyTag()
            }
            Spacer(Modifier.height(6.dp))
            Text(level.title.uppercase(), style = Type.Hero.copy(fontSize = 42.sp))
            if (m != null) Text(m.songTitle, style = Type.Body.copy(color = Ink.Dim, fontSize = 16.sp, fontWeight = FontWeight(500)), maxLines = 1)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Stars(rec?.stars ?: 0, 30.dp, gap = 8.dp)
                Spacer(Modifier.weight(1f))
                if (rec != null) {
                    Text("BEST", style = Type.LabelBig.copy(color = Color(0xFFD08CFF)))
                    Spacer(Modifier.width(10.dp))
                    Text(scoreText(rec.score), style = Type.NumberBig.copy(fontSize = 26.sp))
                } else {
                    Label("Not cleared on ${diff.label}", color = Ink.Faint, style = Type.LabelBig.copy(fontSize = 13.sp))
                }
            }
            Spacer(Modifier.height(16.dp))
            DifficultyPicker(diff, onDiff, Modifier.fillMaxWidth(), stars = { progress.record(level.number, it)?.stars ?: 0 })
            Spacer(Modifier.height(18.dp))
            GlowButton("Play", Modifier.fillMaxWidth(), icon = Icons.Rounded.PlayArrow, height = 66.dp, sound = Sound.PLAY, onClick = onPlay)
            ShieldStart(Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

/**
 * The rewarded start: a short video, and the next run begins with both
 * shields (Progress.shieldBoost, Run.giveShield). Shown only when a video is
 * loaded to show, or once the shields are waiting for the run.
 */
@Composable
internal fun ShieldStart(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val progress = remember { Progress.get(context) }
    val ready = progress.shieldBoost
    if (!ready && !Ads.offerable) return
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier.height(52.dp).clip(shape)
            .background(Brush.horizontalGradient(listOf(Color(0xDD0B2E4E), Color(0xDD1E1858))))
            .border(1.5.dp, Brush.horizontalGradient(listOf(Ink.Cyan, Ink.Violet)), shape)
            .clickable(enabled = !ready) {
                Sfx.play(Sound.TAP)
                val a = context.activity() ?: return@clickable
                Ads.show(a) { if (it == Ads.Result.EARNED) { progress.giveShieldBoost(); Sfx.play(Sound.STAR) } }
            }
            .padding(start = 14.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(34.dp)) {
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = Ink.Cyan.copy(alpha = 0.6f), modifier = Modifier.size(22.dp))
            Icon(Icons.Rounded.Shield, contentDescription = null, tint = Ink.Cyan, modifier = Modifier.padding(start = 12.dp).size(22.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(if (ready) "2 shields ready" else "Start with 2 shields", style = Type.Strong, maxLines = 1)
            Text(if (ready) "They come with you into your next run" else "Each one takes a miss for you", style = Type.Small.copy(color = Ink.Dim, fontSize = 12.sp), maxLines = 1)
        }
        if (ready) {
            Icon(Icons.Rounded.Check, contentDescription = "Ready", tint = Ink.Good, modifier = Modifier.size(22.dp))
        } else {
            Icon(Icons.Rounded.OndemandVideo, contentDescription = null, tint = Ink.Gold, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(5.dp))
            Text("WATCH", style = Type.Button.copy(fontSize = 15.sp, color = Ink.Gold), maxLines = 1)
        }
    }
}

/** The blueprint's download state; the bundled level is always Ready. */
@Composable
fun ReadyTag(text: String = "Ready", color: Color = Ink.Good) {
    Row(
        Modifier.neonGlow(color, 14.dp, 0.8f, 6.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.14f))
            .border(1.5.dp, color.copy(alpha = 0.9f), RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text.uppercase(), style = Type.Label.copy(color = color, fontSize = 13.sp))
    }
}

@Composable
private fun DailyStrip(progress: Progress, onOpen: () -> Unit) {
    val list = progress.challenges()
    val left = progress.msToNextDay()
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.EmojiEvents, contentDescription = null, tint = Ink.Gold, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text("DAILY CHALLENGES", style = Type.Heading)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.Schedule, contentDescription = null, tint = Ink.Cyan, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(5.dp))
            Label("Resets in ${left / 3_600_000}h ${(left / 60_000) % 60}m", color = Ink.Cyan)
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
    Panel(modifier.height(140.dp), accent = if (done) Ink.Gold else Ink.Violet, corner = 18.dp, padding = 12.dp, glow = false) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("+${c.xp} XP", style = Type.Number.copy(fontSize = 16.sp, color = Ink.Gold))
                Spacer(Modifier.weight(1f))
                if (done) Icon(Icons.Rounded.CheckCircle, contentDescription = "Done", tint = Ink.Gold, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(c.title, style = Type.Strong.copy(fontSize = 14.sp, fontWeight = FontWeight(800)), maxLines = 1)
            Spacer(Modifier.height(2.dp))
            Text(c.text, style = Type.Small.copy(fontSize = 11.sp, color = Ink.Dim, lineHeight = 14.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Meter(value.toFloat() / c.target, Modifier.fillMaxWidth(), colors = if (done) listOf(Ink.GoldDeep, Ink.Gold) else Ink.Glossy, height = 6.dp)
        }
    }
}

/** An icon painted in a gradient: the nav bar's. */
@Composable
private fun GradientIcon(icon: ImageVector, colors: List<Color>, size: androidx.compose.ui.unit.Dp, description: String) {
    Icon(
        icon, contentDescription = description, tint = Color.White,
        modifier = Modifier.size(size)
            .drawWithCache {
                // The icon in a layer of its own, then the gradient kept only where the icon is.
                val b = Brush.verticalGradient(colors)
                val layer = Paint()
                onDrawWithContent {
                    drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, this.size), layer) }
                    drawContent()
                    drawRect(b, blendMode = BlendMode.SrcIn)
                    drawIntoCanvas { it.restore() }
                }
            }
    )
}

@Composable
fun NavBar(selected: Tab, onTab: (Tab) -> Unit) {
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xF7120D3E), Color(0xFF06051A))))
            .navigationBarsPadding()
    ) {
        Box(Modifier.fillMaxWidth().height(1.5.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Ink.Violet, Ink.Magenta, Ink.Violet, Color.Transparent))))
        Row(Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (t in Tab.entries) {
                val on = t == selected
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { if (t != selected) Sfx.play(Sound.TAP); onTab(t) }.padding(top = 8.dp, bottom = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GradientIcon(
                        t.icon,
                        if (on) listOf(Color(0xFFFFB8F0), Ink.Magenta, Ink.Violet) else listOf(Color(0xFF8FB4FF), Color(0xFF6D5CF6)),
                        30.dp, t.label
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(t.label.uppercase(), style = Type.Label.copy(fontSize = 12.sp, color = if (on) Color.White else Color(0xFFA9B4FF)), textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.width(44.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (on) Brush.horizontalGradient(listOf(Ink.Violet, Ink.Magenta, Ink.Violet)) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
                    )
                }
            }
        }
    }
}
