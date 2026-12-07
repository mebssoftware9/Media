package com.media.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

// ============================================================================
//  THE BOARD - the orb hopping down a path of neon tiles, through a world
//
//  Behind: the level's world, painted (WorldArt): a night sky, its centrepiece
//  on the horizon (Deep Impact's giant record, Void's portal), what stands on
//  the horizon, a sea of clouds, floating islands at the sides. It moves: the
//  layers slide with the orb, the islands bob on the beat, beams strike on
//  the bars, stars glint, music notes float up, motes stream past.
//
//  In front: the path. Every tile comes on out of the haze to land on its
//  note's time where the orb is; slabs are the long notes, ridden to their
//  end. The orb hops from one to the next on the music; the player steers it
//  across. A landing flashes the tile, rings it, throws sparks; a Perfect is
//  gold. A tile missed goes dark, cracks and sinks, and the orb dives under
//  the path to come up for the next one.
//
//  The level opens dark and close: the world draws back into view, the orb
//  bounces on its start platform through the count-in (3 2 1 GO on the
//  song's beat), then leaves for the first tile. After the last tile, one
//  impact, and the results.
//
//  Plain state and drawing: PlayScreen.kt runs it, the HUD is Compose.
// ============================================================================

/** How much sooner a count-in sound starts than its beat: a sound reaches the ear late. */
private const val COUNT_SOUND_LEAD_MS = 40f

/** Half a tile's width and depth, and its thickness, in tile widths (one column apart is 1). */
private const val HW = 0.41f
private const val HD = 0.36f
private const val THICK = 0.14f
/** The orb's radius, in tile widths. */
private const val ORB_R = 0.27f

/** A world's colours on the path. */
class HopLook(
    /** The tiles, by column. */
    val tiles: Array<Color>,
    /** Its light: the record's label, the beams, the orb's halo. */
    val glow: Color,
    /** Its second light: the orb's rim, the motes. */
    val accent: Color,
    /** The colour at its horizon, for things far off. */
    val haze: Color
) {
    companion object {
        fun of(w: World): HopLook = when (w) {
            World.DEEP_IMPACT -> HopLook(arrayOf(Color(0xFF3D7BFF), Color(0xFFA855F7), Color(0xFFFF4FD8), Color(0xFF22D3EE)), Color(0xFFFF7AD6), Color(0xFF5CF2FF), Color(0xFFC25AE6))
            World.VOID -> HopLook(arrayOf(Color(0xFFFF4FD8), Color(0xFFA855F7), Color(0xFF6366F1), Color(0xFF3EE6FF)), Color(0xFFFF8AE6), Color(0xFFB4C2FF), Color(0xFFE05AE8))
            World.OVERLOAD -> HopLook(arrayOf(Color(0xFFFFD23F), Color(0xFFFF7A2F), Color(0xFFFF3E8A), Color(0xFF2EE6D6)), Color(0xFFFFD36B), Color(0xFFFFE3A3), Color(0xFFFF9A3D))
            World.FROSTLINE -> HopLook(arrayOf(Color(0xFF3D7BFF), Color(0xFF22D3EE), Color(0xFFA5F3FC), Color(0xFF818CF8)), Color(0xFFC9FBFF), Color(0xFF67E8F9), Color(0xFF7FE6F5))
            World.AFTERSHOCK -> HopLook(arrayOf(Color(0xFFFF4D6D), Color(0xFFFFC857), Color(0xFFFF8A3D), Color(0xFFC084FC)), Color(0xFFFFB38A), Color(0xFFFFD1DA), Color(0xFFFF6A5C))
            World.MIRAGE -> HopLook(arrayOf(Color(0xFFFF5FA2), Color(0xFFFFB547), Color(0xFFFF8A5C), Color(0xFFC084FC)), Color(0xFFFFD08A), Color(0xFFFFE9D6), Color(0xFFFFB36B))
            World.REACTOR -> HopLook(arrayOf(Color(0xFF39FF88), Color(0xFF22D3EE), Color(0xFFC6FF3D), Color(0xFF5B8CFF)), Color(0xFF9DFFC9), Color(0xFFD1FAE5), Color(0xFF4BFFB0))
            World.ECLIPSE -> HopLook(arrayOf(Color(0xFFFFC94D), Color(0xFFFF8A3D), Color(0xFFF5EBD0), Color(0xFF8B9CFF)), Color(0xFFFFD27A), Color(0xFFFFF3D1), Color(0xFFC99A4A))
            World.RIPTIDE -> HopLook(arrayOf(Color(0xFF2DD4BF), Color(0xFFFF4FA8), Color(0xFFFFD166), Color(0xFF60A5FA)), Color(0xFFFF9FD0), Color(0xFFCFFFF6), Color(0xFFFF5FB0))
            World.SKYLINE -> HopLook(arrayOf(Color(0xFF8FA8FF), Color(0xFFF472B6), Color(0xFFE6ECFF), Color(0xFF7DD3FC)), Color(0xFFFFC46B), Color(0xFFF1F5FF), Color(0xFFFF8A5B))
            World.REDLINE -> HopLook(arrayOf(Color(0xFFF5F7FF), Color(0xFFB14DFF), Color(0xFFFF9F1C), Color(0xFF5EEAFF)), Color(0xFFFF6B7F), Color(0xFFFFE4E8), Color(0xFFFF3355))
        }
    }
}

class Board(
    val level: LevelManifest,
    val hopper: Hopper,
    private val bands: Bands,
    val settings: GameSettings,
    diff: Difficulty,
    private val density: Float,
    private val measurer: TextMeasurer,
    val showHowTo: Boolean,
    private val art: WorldArt?,
    private val orb: OrbSkin = OrbSkin.MIDNIGHT
) {
    val run: Run = hopper.run
    private val pads = hopper.pads
    private val beats = level.beatsMs
    val lookMs = settings.lookMs(diff)
    private val rich = settings.effects
    private val calm = settings.reducedFlash
    val world = World.of(level.worldId)
    private val look = HopLook.of(world)
    private val trail = OrbArt.trail(orb, look.accent, look.glow)
    val signal = ArenaSignal()
    private val glows = Glows()
    private val path = Path()
    private val rnd = java.util.Random(7)

    private fun dp(v: Float) = v * density

    // ---- the camera ----
    /** How far behind the orb the camera is, and how far ahead the path is seen, in tile widths. */
    private val camD = 2.4f
    private val zFar = 7.5f
    /** How fast the path comes on, tile widths per ms: a tile lookMs away is at the far end. */
    private val v = zFar / lookMs

    /** Deep Impact is open space, flown through: drawn, not painted. */
    private val space: Space? = if (art != null && world == World.DEEP_IMPACT) Space(level, look, v, rich, calm) else null

    // ---- geometry, px ----
    var w = 1f; private set
    var h = 1f; private set
    var vx = 0f; private set
    private var top = 0f
    private var bottomInset = 0f
    /** The horizon, and the plane the orb lands on. */
    private var hy = 0f
    private var planeY = 0f
    /** One column's width where the orb is, px: a drag this long moves the orb a column. */
    var unit = 1f; private set
    // Where the painting goes: its scale, and its top-left corner.
    private var artS = 1f
    private var artX = 0f
    private var artY = 0f

    fun laidOut(width: Float, height: Float, insetTop: Float, insetBottom: Float): Boolean =
        w == width && h == height && top == insetTop && bottomInset == insetBottom

    fun layout(width: Float, height: Float, insetTop: Float, insetBottom: Float) {
        w = width; h = height; top = insetTop; bottomInset = insetBottom
        vx = w / 2f
        hy = h * 0.325f
        planeY = h - insetBottom - h * 0.25f
        unit = min(w * 0.215f, dp(118f))
        // The painting covers the screen with a little over, for the layers' slide.
        artS = max(w / WorldArt.REF_W, h / WorldArt.REF_H) * 1.06f
        artX = (w - WorldArt.REF_W * artS) / 2f
        artY = hy - WorldArt.HORIZON * artS
    }

    // A point on the path, projected: x across (tile widths), z ahead of the orb, up above the plane.
    private var pk = 1f
    private var px = 0f
    private var py = 0f
    private var camX = 0f
    private var lift = 0f
    private fun proj(x: Float, z: Float, up: Float = 0f) {
        val k = camD / (camD + max(z, -camD * 0.62f))
        pk = k
        px = vx + (x - camX) * unit * k
        py = hy + (planeY - hy) * k - up * unit * k + lift
    }

    // ---- the run's moments ----
    private var t = 0f
    private var roll = 0f
    private var lastOrbX = 0f
    private var shake = 0f
    private var popJ: Judgement? = null
    private var popAge = 9f
    /** The judgement shown is a miss a shield took. */
    private var popSaved = false
    /** A power-up won (a shield, fever) and its banner's age, s. */
    private var power: Power? = null
    private var powerAge = 9f
    /** Since a shield took a miss, s: its bubble bursting. */
    private var savedAge = 9f
    private var milestone = -1
    private var milestoneAge = 9f
    /** Since the last landing that held, s: the orb's squash. */
    private var landAge = 9f
    private val ringN = 10
    private val ringPad = IntArray(ringN) { -1 }
    private val ringX = FloatArray(ringN)
    private val ringAge = FloatArray(ringN) { 9f }
    private val ringGold = BooleanArray(ringN)
    private var ringNext = 0
    private val sparkN = 140
    private val sx = FloatArray(sparkN); private val sy = FloatArray(sparkN)
    private val svx = FloatArray(sparkN); private val svy = FloatArray(sparkN)
    private val sAge = FloatArray(sparkN) { 9f }; private val sCol = IntArray(sparkN)
    private var sNext = 0
    // The orb's last moments, for its streak: song time, across, height.
    private val trailN = 12
    private val trT = FloatArray(trailN) { Float.NaN }
    private val trX = FloatArray(trailN)
    private val trH = FloatArray(trailN)
    private var trNext = 0
    // Motes in the air, streaming past: across, height, ahead.
    private val moteN = if (rich) 44 else 16
    private val mX = FloatArray(moteN) { moteX() }
    private val mY = FloatArray(moteN) { -1.6f + rnd.nextFloat() * 4.2f }
    private val mZ = FloatArray(moteN) { -1.4f + rnd.nextFloat() * (zFar + 1.4f) }
    private fun moteX() = (if (rnd.nextBoolean()) 1f else -1f) * (1.3f + rnd.nextFloat() * 4f)
    // Music notes floating up at the sides: across (0..1), height (0..1), phase, size, kind.
    private val noteN = if (rich) 9 else 4
    private val nX = FloatArray(noteN) { noteSideX(it) }
    private val nY = FloatArray(noteN) { rnd.nextFloat() }
    private val nPh = FloatArray(noteN) { rnd.nextFloat() * 6.28f }
    private val nS = FloatArray(noteN) { 0.7f + rnd.nextFloat() * 0.6f }
    private fun noteSideX(i: Int) = if (i % 2 == 0) 0.04f + rnd.nextFloat() * 0.2f else 0.76f + rnd.nextFloat() * 0.2f
    // Stars that glint: across, height (0..1 of the horizon's height), speed, phase.
    private val twN = if (rich) 30 else 12
    private val twX = FloatArray(twN) { rnd.nextFloat() }
    private val twY = FloatArray(twN) { 0.04f + rnd.nextFloat() * 0.8f }
    private val twF = FloatArray(twN) { 0.6f + rnd.nextFloat() * 1.6f }
    private val twP = FloatArray(twN) { rnd.nextFloat() * 6.28f }

    /** Song time the last tile was judged and the impact went off; NaN until then. */
    var impactAt = Float.NaN; private set

    /** The moments that have a sound: the count-in, milestones, the finale. */
    enum class Cue { COUNT, GO, MILESTONE, MILESTONE_BIG, FINALE, FULL_COMBO, SHIELD, FEVER, SAVED }
    var onCue: ((Cue) -> Unit)? = null
    private var lastCount = 0
    private var fullComboCued = false
    /** A lost run taken up again: the level's opening (its title, its count-in) is not played again. */
    private var resumed = false
    /** The song time the player has the orb again after a lost run, its count-in on the beats before; NaN when none is due. */
    private var resumeAt = Float.NaN
    private var lastResumeCount = -9
    private val lastNoteMs = pads.lastOrNull()?.timeMs ?: 0f

    private val firstBeat = beats.firstOrNull() ?: 0f
    private val beat = level.beatMs
    /** The count-in's first beat: four before the song's first. */
    val countStartMs = firstBeat - 4 * beat
    /** The world draws back into view over the three beats before the count. */
    private val openFrom = countStartMs - 3f * beat
    private val takeoff = hopper.takeoff(beats)

    /** A landing (Hopper.onLand): the tile's light, its ring, sparks from under the orb. */
    fun landed(p: Pad, j: Judgement) {
        if (j == Judgement.MISS) return
        landAge = 0f
        val twin = hopper.onTwin[p.index]
        ringPad[ringNext] = p.index; ringX[ringNext] = if (twin) p.twinX else p.x
        ringAge[ringNext] = 0f; ringGold[ringNext] = j == Judgement.PERFECT
        ringNext = (ringNext + 1) % ringN
        val col = if (j == Judgement.PERFECT) Ink.Gold else look.tiles[if (twin) p.twin else p.column]
        proj(hopper.x, 0f)
        sparks(px, py, if (j == Judgement.PERFECT) 14 else 8, col)
        signal.hit = 1f
    }

    /** The run is lost: the world shakes as the orb drops through the path. */
    fun fell() {
        popJ = null
        shake = if (calm) 0.25f else 0.7f
    }

    /**
     * A lost run taken up again (Run.rewind, Hopper.resumeAt): what was
     * flying about is gone, and a count-in runs on the beats before
     * [handBackMs], when the player has the orb again.
     */
    fun rewound(handBackMs: Float) {
        resumed = true
        resumeAt = handBackMs
        lastResumeCount = -9
        popJ = null; popAge = 9f
        power = null; powerAge = 9f; savedAge = 9f
        milestone = -1; milestoneAge = 9f
        landAge = 9f; shake = 0f
        ringAge.fill(9f); sAge.fill(9f); trT.fill(Float.NaN)
    }

    /** A judgement from the run: the word for it, and the combo's milestones. */
    fun onEvent(e: HitEvent) {
        if (e.hold) return
        popJ = e.judgement; popAge = 0f; popSaved = e.saved
        if (e.judgement == Judgement.MISS) return
        val m = Milestones.reached(run.combo)
        if (m >= 0) {
            onCue?.invoke(if (Milestones.combos[m] >= 100) Cue.MILESTONE_BIG else Cue.MILESTONE)
            milestone = m; milestoneAge = 0f
            signal.burstAge = 0f; signal.burstTier = m + 1
            proj(hopper.x, 0f)
            sparks(px, py, 18, Ink.Gold)
        }
    }

    /** A power-up from the run (Run.onPower): its banner and sparks, or a shield's bubble bursting. */
    fun powered(p: Power) {
        proj(hopper.x, 0f)
        when (p) {
            Power.SAVED -> {
                savedAge = 0f
                sparks(px, py - ORB_R * unit, 12, Ink.Cyan)
                onCue?.invoke(Cue.SAVED)
            }
            Power.SHIELD, Power.FEVER -> {
                power = p; powerAge = 0f
                sparks(px, py - ORB_R * unit, 16, if (p == Power.SHIELD) Ink.Cyan else Ink.Gold)
                onCue?.invoke(if (p == Power.SHIELD) Cue.SHIELD else Cue.FEVER)
            }
        }
    }

    private fun sparks(x: Float, y: Float, n0: Int, c: Color) {
        val n = if (rich) n0 else min(n0, 5)
        val argb = c.toArgbInt()
        for (k in 0 until n) {
            sx[sNext] = x + (rnd.nextFloat() - 0.5f) * dp(16f); sy[sNext] = y
            val a = PI.toFloat() * (1.05f + rnd.nextFloat() * 0.9f)
            val s = dp(120f) + rnd.nextFloat() * dp(260f)
            svx[sNext] = cos(a) * s; svy[sNext] = sin(a) * s - dp(80f)
            sAge[sNext] = 0f; sCol[sNext] = argb
            sNext = (sNext + 1) % sparkN
        }
    }

    /** Once a frame, before drawing: [now] is the song time this frame shows. */
    fun step(dt: Float, now: Float, playing: Boolean) {
        t += dt
        for (i in 0 until sparkN) if (sAge[i] < 1f) {
            sAge[i] += dt
            sx[i] += svx[i] * dt; sy[i] += svy[i] * dt; svy[i] += dp(900f) * dt
        }
        for (i in 0 until ringN) if (ringAge[i] < 1f) ringAge[i] += dt
        popAge += dt; milestoneAge += dt; landAge += dt; powerAge += dt; savedAge += dt
        shake = max(0f, shake - dt * 2.2f)
        signal.burstAge += dt
        signal.hit = max(0f, signal.hit - dt * 3f)
        if (signal.impactAge >= 0f) signal.impactAge += dt

        // The camera follows the orb a third of the way, and leans into its moves.
        val ox = hopper.x
        camX += (ox * 0.32f - camX) * (1f - exp(-dt / 0.12f))
        val vel = if (dt > 0f) (ox - lastOrbX) / dt else 0f
        lastOrbX = ox
        roll += ((-vel * 1.3f).coerceIn(-4.5f, 4.5f) - roll) * (1f - exp(-dt / 0.16f))
        // A dip as the orb comes down on a tile.
        lift = if (landAge < 0.25f) dp(5f) * sin(landAge / 0.25f * PI.toFloat()) else 0f

        trT[trNext] = now; trX[trNext] = ox; trH[trNext] = hopper.height(now, beats)
        trNext = (trNext + 1) % trailN

        val dz = v * dt * 1000f * (if (playing) 1f else 0.25f)
        for (i in 0 until moteN) {
            mZ[i] -= dz
            if (mZ[i] < -1.4f) { mZ[i] += zFar + 1.4f; mX[i] = moteX(); mY[i] = -1.6f + rnd.nextFloat() * 4.2f }
        }
        for (i in 0 until noteN) {
            nY[i] -= dt * 0.035f * nS[i]
            if (nY[i] < -0.05f) { nY[i] = 1.02f; nX[i] = noteSideX(i) }
        }

        // The song, as the world hears it.
        val music = playing && now >= 0f
        val k = if (music) 1f else 0f
        signal.low = bands.low(now + 20f) * k
        signal.mid = bands.mid(now + 20f) * k
        signal.high = bands.high(now + 20f) * k
        space?.step(dt, now, dz, signal.low, signal.mid, signal.high)
        val bi = beatIndexAt(now)
        val since = if (bi >= 0) now - beats[bi] else now - (firstBeat + floor((now - firstBeat) / beat) * beat)
        val idx = if (bi >= 0) bi else floor((now - firstBeat) / beat).toInt()
        signal.beat = if (now >= countStartMs) exp(-max(0f, since) / 150f) else 0f
        signal.bar = if (Math.floorMod(idx - level.downbeatIndex, 4) == 0) signal.beat else 0f
        // The kick, as the world feels it: each beat, as hard as the bass behind it.
        pump = signal.beat * (0.3f + 0.7f * min(1f, signal.low * 1.4f))
        signal.beatPos = (now - firstBeat) / beat
        signal.light = run.light
        signal.tier = run.combo.let { c -> var n = 0; for (m in Milestones.combos) if (c >= m) n++; n }
        val openEnd = level.sections.firstOrNull { it.role == "opening" }?.endMs ?: 15000f
        signal.reveal = when {
            now < countStartMs -> 0.25f * opened(now)
            now < 0f -> 0.25f + 0.2f * ((now - countStartMs) / -countStartMs).coerceIn(0f, 1f)
            else -> 0.45f + 0.55f * smooth((now / openEnd).coerceIn(0f, 1f))
        }
        // The count-in's sounds, on the beat: 3, 2, 1, GO. A little early,
        // for the time a sound takes to come out of the speaker.
        val rc = resumeAt
        if (!rc.isNaN()) {
            val c = floor((now + COUNT_SOUND_LEAD_MS - (rc - 3f * beat)) / beat).toInt()
            if (c != lastResumeCount && c in 0..3) onCue?.invoke(if (c == 3) Cue.GO else Cue.COUNT)
            lastResumeCount = c
            if (now > rc + beat) resumeAt = Float.NaN
        }
        if (!resumed && now > countStartMs - beat && now < firstBeat + beat) {
            val c = floor((now + COUNT_SOUND_LEAD_MS - countStartMs) / beat).toInt()
            if (c != lastCount && c in 1..4) onCue?.invoke(if (c == 4) Cue.GO else Cue.COUNT)
            lastCount = c
        }
        // The last tile's impact.
        if (impactAt.isNaN() && now >= lastNoteMs && run.judged == run.total) {
            impactAt = now
            signal.impactAge = 0f
            shake = if (calm) 0.3f else 1f
            proj(hopper.x, 0f)
            sparks(px, py, 40, Ink.Gold)
            sparks(px, py, 24, look.glow)
            onCue?.invoke(Cue.FINALE)
        }
        if (!impactAt.isNaN() && !fullComboCued && run.miss == 0 && now - impactAt > 450f) {
            fullComboCued = true
            onCue?.invoke(Cue.FULL_COMBO)
        }
    }

    /** 0..1, each beat: the camera's pump and the horizon's flare, as strong as the bass. */
    private var pump = 0f

    /** 0..1: how far the world has drawn back into view. */
    private fun opened(now: Float) = smooth(((now - openFrom) / (countStartMs - openFrom)).coerceIn(0f, 1f))

    private fun smooth(x: Float) = x * x * (3f - 2f * x)

    private fun beatIndexAt(now: Float): Int {
        var lo = 0; var hi = beats.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (beats[m] <= now) lo = m + 1 else hi = m }
        return lo - 1
    }

    // ------------------------------------------------------------ draw --

    /** The song time being drawn: what the set pieces keep the beat to. */
    private var songNow = 0f

    fun draw(ds: DrawScope, now: Float): Unit = with(ds) {
        songNow = now
        val open = if (resumed) 1f else opened(now)
        val sh = shake * shake * dp(7f)
        val shx = if (sh > 0.1f) sin(t * 63f) * sh else 0f
        val shy = if (sh > 0.1f) cos(t * 51f) * sh else 0f
        val zoom = 1.14f - 0.14f * open
        // On each kick the whole scene pumps towards the player.
        val kick = 1f + (if (calm) 0.004f else 0.014f) * pump + (if (calm) 0f else 0.006f) * signal.bar
        withTransform({ translate(shx, shy); scale(zoom * kick, zoom * kick, Offset(vx, hy)) }) {
            drawWorld(this, now)
        }
        // A bar's first beat lights the sky, as loud as the bass.
        if (!calm && signal.bar > 0.02f) drawRect(look.glow, alpha = 0.08f * signal.bar * min(1f, signal.low * 1.5f) * signal.reveal, blendMode = BlendMode.Plus)
        if (open < 1f) drawRect(Color(0xFF02010A), alpha = 0.7f * (1f - open))
        withTransform({ translate(shx, shy); scale(kick, kick, Offset(vx, hy)); rotate(roll, Offset(vx, planeY)) }) {
            drawRoad(this, now, (0.25f + 0.75f * open))
        }
        drawSparks(this)
        // The run lost: the world goes dark red as the orb drops away.
        val fell = hopper.fellAt
        if (!fell.isNaN() && now >= fell) drawRect(Color(0xFF3A0618), alpha = 0.55f * ((now - fell) / 700f).coerceIn(0f, 1f))
        drawWords(this, now)
    }

    // ---- the world ----

    private fun drawWorld(ds: DrawScope, now: Float): Unit = with(ds) {
        val a = art
        val ox = hopper.x
        if (a != null) {
            layer(a.sky, WorldArt.SKY_TOP, -ox * 0.004f * w, 0f)
        } else {
            drawRect(Brush.verticalGradient(0f to Color(world.deep), 0.32f to look.haze.copy(alpha = 0.9f), 0.33f to Color(world.deep), 1f to Color(world.deep)))
        }
        val sp = space
        if (a != null && sp != null) {
            sp.camera(vx, hy, planeY, unit, camD, camX, lift, density, w, h)
            val nc = drawContext.canvas.nativeCanvas
            sp.drawBelow(nc, artY + (WorldArt.SKY_TOP + a.sky.height * WorldArt.refScale(a.sky)) * artS)
            sp.drawDeepStars(nc, hy + dp(30f), signal.reveal)
            drawTwinkles(this)
            sp.drawFar(nc, now, signal.reveal)
            drawRecordInSpace(this, -ox * 0.006f * w)
            sp.drawPlanets(nc, now, signal.reveal)
            drawHorizonFlare(this)
            sp.drawNear(nc, now, signal.reveal, signal.beat)
            drawMotes(this)
            return
        }
        drawTwinkles(this)
        drawCentrepiece(this, -ox * 0.006f * w)
        drawBeams(this)
        if (a != null) {
            layer(a.far, WorldArt.FAR_TOP, -ox * 0.008f * w, 0f)
            drawHorizonFlare(this)
            layer(a.clouds, WorldArt.CLOUDS_TOP, -ox * 0.011f * w, sin(t * 0.35f) * dp(2f))
            layer(a.sides, WorldArt.SIDES_TOP, -ox * 0.013f * w, -pump * dp(7f) * (if (calm) 0.3f else 1f) + sin(t * 0.6f) * dp(3f))
        }
        drawMotes(this)
        drawMusicNotes(this)
    }

    private fun DrawScope.layer(img: ImageBitmap, refTop: Float, dx: Float, dy: Float) {
        // Placed by the reference screen, whatever size the layer was painted or decoded at.
        val k = WorldArt.refScale(img) * artS
        drawImage(
            image = img,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(img.width, img.height),
            dstOffset = IntOffset((artX + dx).roundToInt(), (artY + refTop * artS + dy).roundToInt()),
            dstSize = IntSize((img.width * k).roundToInt(), (img.height * k).roundToInt()),
            filterQuality = FilterQuality.Medium
        )
    }

    private fun drawTwinkles(ds: DrawScope): Unit = with(ds) {
        val white = Color.White.toArgbInt()
        for (i in 0 until twN) {
            val s = sin(t * twF[i] + twP[i])
            val a = max(0f, s).pow(6f)
            if (a < 0.05f) continue
            val x = twX[i] * w
            val y = twY[i] * hy
            val r = dp(2.2f) + dp(5f) * a
            glows.draw(this, x, y, r * 2.2f, white, a * 0.7f)
            drawLine(Color.White.copy(alpha = a * 0.8f), Offset(x - r, y), Offset(x + r, y), dp(1f), StrokeCap.Round)
            drawLine(Color.White.copy(alpha = a * 0.8f), Offset(x, y - r), Offset(x, y + r), dp(1f), StrokeCap.Round)
        }
    }

    /** The world's great thing on the horizon, half hidden behind what stands there. */
    private fun drawCentrepiece(ds: DrawScope, dx: Float) {
        when (world) {
            World.DEEP_IMPACT -> drawRecord(ds, dx)
            World.MIRAGE -> drawSun(ds, dx)
            World.REACTOR -> ds.clipRect(bottom = hy + dp(1f)) { drawReactor(this, dx) }
            World.ECLIPSE -> ds.clipRect(bottom = hy + dp(1f)) { drawEclipse(this, dx) }
            World.RIPTIDE -> ds.clipRect(bottom = hy + dp(1f)) { drawTide(this, dx) }
            World.SKYLINE -> ds.clipRect(bottom = hy + dp(1f)) { drawChromeSun(this, dx) }
            World.REDLINE -> ds.clipRect(bottom = hy + dp(1f)) { drawTach(this, dx) }
            else -> drawPortal(ds, dx)
        }
    }

    /** Mirage's: a low sun, solid above and slatted below, the slats drifting down into the dunes. */
    private fun drawSun(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.30f
        val cx = vx + dx
        val cy = hy - R * 0.35f
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 2f, R * 1.5f, look.glow.toArgbInt(), (0.3f + 0.3f * signal.low) * L)
        val r = R * (1f + 0.03f * signal.beat)
        val brush = Brush.verticalGradient(listOf(look.glow, look.tiles[1], look.tiles[0]), startY = cy - r, endY = cy + r)
        clipRect(top = cy - r, bottom = cy) { drawCircle(brush, r, Offset(cx, cy), alpha = 0.95f * L) }
        val n = 6
        val step = r / n
        val drift = (t * 0.35f) % 1f
        for (i in -1 until n) {
            val top = max(cy, cy + (i + drift) * step)
            val bottom = min(cy + (i + 1 + drift) * step - step * (0.12f + 0.5f * max(0f, i + drift) / n), hy + dp(1f))
            if (bottom > top) clipRect(top = top, bottom = bottom) { drawCircle(brush, r, Offset(cx, cy), alpha = 0.95f * L) }
        }
    }

    /** Reactor's: a hexagonal core in three turning rings, a spark running round each, beating with the song. */
    private fun drawReactor(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.30f
        val cx = vx + dx
        val cy = hy - R * 0.55f
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 1.7f, R * 1.4f, look.glow.toArgbInt(), (0.28f + 0.3f * signal.low) * L)
        for (k in 0 until 3) {
            rotate(k * 60f + t * (10f + 6f * k), Offset(cx, cy)) {
                drawOval(lerp(look.tiles[0], look.tiles[1], k / 2f).copy(alpha = (0.5f + 0.35f * signal.mid) * L),
                    Offset(cx - R, cy - R * 0.3f), Size(R * 2f, R * 0.6f), style = Stroke(dp(2.6f)))
                val a = t * (1.6f + 0.5f * k)
                drawCircle(Color.White.copy(alpha = 0.8f * L), dp(3f), Offset(cx + cos(a) * R, cy + sin(a) * R * 0.3f))
            }
        }
        val hr = R * (0.30f + 0.05f * signal.beat)
        path.reset()
        for (i in 0..6) {
            val a = t * 0.4f + i * PI.toFloat() / 3f
            if (i == 0) path.moveTo(cx + cos(a) * hr, cy + sin(a) * hr) else path.lineTo(cx + cos(a) * hr, cy + sin(a) * hr)
        }
        drawPath(path, look.tiles[0].copy(alpha = 0.18f * L))
        drawPath(path, look.tiles[0].copy(alpha = 0.9f * L), style = Stroke(dp(2.8f)))
        glows.draw(this, cx, cy, R * 0.45f, R * 0.45f, Color.White.toArgbInt(), (0.3f + 0.5f * signal.beat) * L)
        drawCircle(look.accent.copy(alpha = (0.6f + 0.4f * signal.beat) * L), R * 0.08f, Offset(cx, cy))
    }

    /**
     * Riptide's: a magenta moon low over the sea, swell lines rolling across
     * its lower face, and rings of the tide running out from it on the beat.
     */
    private fun drawTide(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.25f
        val cx = vx + dx
        val cy = hy - R * 0.62f
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 2.5f, R * 1.9f, look.glow.toArgbInt(), (0.3f + 0.3f * signal.low) * L)
        // The tide's rings: three, one a beat apart, on the song's own beat.
        val beats = ((songNow - firstBeat) / beat).coerceAtLeast(0f)
        for (k in 0 until 3) {
            val age = (beats / 3f + k / 3f) % 1f
            drawCircle(look.tiles[0].copy(alpha = (1f - age) * 0.55f * L), R * (1.08f + 0.9f * age), Offset(cx, cy), style = Stroke(dp(2.2f) * (1f - age) + dp(0.8f)))
        }
        val r = R * (1f + 0.025f * signal.beat)
        drawCircle(
            Brush.verticalGradient(listOf(Color(0xFFFFF0F8), look.glow, look.tiles[1]), startY = cy - r, endY = cy + r),
            r, Offset(cx, cy), alpha = 0.96f * L
        )
        // Its seas: soft darker patches.
        drawCircle(look.tiles[1].copy(alpha = 0.16f * L), r * 0.24f, Offset(cx - r * 0.36f, cy - r * 0.22f))
        drawCircle(look.tiles[1].copy(alpha = 0.12f * L), r * 0.15f, Offset(cx + r * 0.32f, cy - r * 0.02f))
        drawCircle(look.tiles[1].copy(alpha = 0.10f * L), r * 0.10f, Offset(cx + r * 0.08f, cy - r * 0.5f))
        // The swell across its lower half, rolling with the song.
        for (k in 0 until 4) {
            val y0 = cy + r * (0.18f + 0.2f * k)
            val half = kotlin.math.sqrt(max(0f, r * r - (y0 - cy) * (y0 - cy)))
            if (half < dp(4f)) continue
            path.reset()
            val steps = 24
            for (i in 0..steps) {
                val x = cx - half + 2f * half * i / steps
                val y = y0 + sin(i * 0.9f + t * (1.4f + 0.3f * k) + k) * dp(2.2f + 0.8f * signal.mid * 3f)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, look.tiles[0].copy(alpha = (0.55f - 0.08f * k) * L), style = Stroke(dp(2.4f - 0.3f * k), cap = StrokeCap.Round))
        }
    }

    /**
     * Skyline's: a chrome sun going down behind the towers, the sky and the
     * gold below mirrored in it, its rays bouncing with the song.
     */
    private fun drawChromeSun(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.24f
        val cx = vx + dx
        val cy = hy - R * 0.5f
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 2.7f, R * 1.9f, look.glow.toArgbInt(), (0.3f + 0.3f * signal.low) * L)
        // The rays: a sunburst turning slowly, long and short by turns, each on a band of the song.
        val n = if (rich) 28 else 16
        val half = PI.toFloat() / n * 0.45f
        val r0 = R * 1.06f
        for (i in 0 until n) {
            val a = 2f * PI.toFloat() * i / n + t * 0.05f
            val u = (1f + sin(a)) / 2f                       // 0 at the top, 1 at the bottom
            val lv = signal.low * u + signal.mid * (1f - abs(u - 0.5f) * 2f) + signal.high * (1f - u)
            val len = R * ((if (i % 2 == 0) 0.55f else 0.28f) + 0.45f * lv) + R * 0.22f * pump
            path.reset()
            path.moveTo(cx + cos(a - half) * r0, cy + sin(a - half) * r0)
            path.lineTo(cx + cos(a) * (r0 + len), cy + sin(a) * (r0 + len))
            path.lineTo(cx + cos(a + half) * r0, cy + sin(a + half) * r0)
            path.close()
            drawPath(path, lerp(look.glow, CHROME_SKY, 1f - u).copy(alpha = (0.28f + 0.35f * lv) * L))
        }
        // The chrome: the sky's blue to white above a hard horizon, the gold of the city below.
        val r = R * (1f + 0.03f * signal.beat)
        drawCircle(
            Brush.verticalGradient(
                0f to CHROME_SKY, 0.40f to Color(0xFFF4F6FF), 0.5f to Color(0xFF3A2A5C),
                0.62f to Color(world.primary), 1f to Color(0xFFFFE29A),
                startY = cy - r, endY = cy + r
            ),
            r, Offset(cx, cy), alpha = 0.97f * L
        )
        // Its shine, and a glint on the beat.
        drawArc(Color.White.copy(alpha = 0.55f * L), 200f, 55f, false, Offset(cx - r * 0.8f, cy - r * 0.8f), Size(r * 1.6f, r * 1.6f), style = Stroke(dp(3f), cap = StrokeCap.Round))
        val g = Offset(cx - r * 0.42f, cy - r * 0.5f)
        glows.draw(this, g.x, g.y, r * 0.4f, r * 0.4f, Color.White.toArgbInt(), (0.35f + 0.5f * signal.beat) * L)
        drawCircle(look.accent.copy(alpha = (0.6f + 0.3f * signal.beat) * L), r, Offset(cx, cy), style = Stroke(dp(2f)))
    }

    /** The chrome sun's sky: the blue mirrored in its top. */
    private val CHROME_SKY = Color(0xFF8FA8FF)

    /** The rev counter's needle, eased: 0 to 1 of the dial. */
    private var revs = 0f
    private var revsAt = 0f

    /**
     * Redline's: a rev counter over the pass, its needle the song's kick,
     * slammed into the red on the beat of a drop.
     */
    private fun drawTach(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.27f
        val cx = vx + dx
        val cy = hy - R * 0.55f
        val L = 0.45f + 0.55f * signal.reveal
        val want = (0.12f + 0.45f * signal.low + 0.15f * signal.mid + 0.35f * pump).coerceIn(0f, 1f)
        val k = ((t - revsAt) * (if (want > revs) 22f else 5f)).coerceIn(0f, 1f)
        revs += (want - revs) * k
        revsAt = t
        val red = 0.8f
        val inRed = revs >= red
        val redZone = Color(world.primary)
        glows.draw(this, cx, cy, R * 2.3f, R * 1.8f, look.glow.toArgbInt(), (0.28f + 0.3f * signal.low + (if (inRed) 0.15f else 0f)) * L)
        drawCircle(Color(0xFF0A0208), R, Offset(cx, cy), alpha = 0.88f * L)
        drawCircle(look.tiles[1].copy(alpha = 0.65f * L), R, Offset(cx, cy), style = Stroke(dp(2.2f)))
        // The dial: from the lower left over the top to the lower right, the last fifth red.
        val start = 135f
        val sweep = 270f
        val ticks = 40
        for (i in 0..ticks) {
            val f = i / ticks.toFloat()
            val a = Math.toRadians((start + sweep * f).toDouble()).toFloat()
            val major = i % 5 == 0
            val a0 = R * (if (major) 0.76f else 0.83f)
            val a1 = R * 0.91f
            val c = if (f >= red) redZone else look.accent
            drawLine(c.copy(alpha = (if (f <= revs) 0.95f else 0.22f) * L), Offset(cx + cos(a) * a0, cy + sin(a) * a0), Offset(cx + cos(a) * a1, cy + sin(a) * a1),
                dp(if (major) 3f else 1.6f), StrokeCap.Round)
        }
        val ring = R * 0.97f
        drawArc(redZone.copy(alpha = (if (inRed) 0.95f else 0.5f) * L), start + sweep * red, sweep * (1f - red), false,
            Offset(cx - ring, cy - ring), Size(ring * 2f, ring * 2f), style = Stroke(dp(4f)))
        val inner = R * 0.66f
        drawArc(lerp(look.tiles[1], redZone, revs).copy(alpha = 0.75f * L), start, sweep * revs, false,
            Offset(cx - inner, cy - inner), Size(inner * 2f, inner * 2f), style = Stroke(dp(3f), cap = StrokeCap.Round))
        // The needle.
        val na = Math.toRadians((start + sweep * revs).toDouble()).toFloat()
        val tip = Offset(cx + cos(na) * R * 0.88f, cy + sin(na) * R * 0.88f)
        if (inRed) glows.draw(this, tip.x, tip.y, R * 0.35f, R * 0.35f, redZone.toArgbInt(), 0.8f * L)
        drawLine(look.accent.copy(alpha = 0.95f * L), Offset(cx - cos(na) * R * 0.14f, cy - sin(na) * R * 0.14f), tip, dp(3.5f), StrokeCap.Round)
        drawCircle(redZone.copy(alpha = 0.95f * L), R * 0.07f, Offset(cx, cy))
        drawCircle(Color(0xFF0A0208), R * 0.03f, Offset(cx, cy))
    }

    /** Eclipse's: a black sun, its corona the song: the bass below, the highs on top. */
    private fun drawEclipse(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.22f
        val cx = vx + dx
        val cy = hy - R * 1.1f
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 3.2f, R * 2.6f, look.glow.toArgbInt(), (0.25f + 0.3f * signal.low) * L)
        glows.draw(this, cx, cy, R * 1.7f, R * 1.7f, look.accent.toArgbInt(), (0.45f + 0.35f * signal.beat) * L)
        val n = if (rich) 72 else 36
        for (i in 0 until n) {
            val a = 2f * PI.toFloat() * i / n + t * 0.06f
            val u = (1f + sin(a)) / 2f                       // 0 at the top, 1 at the bottom
            val lv = (signal.low * u + signal.mid * (1f - abs(u - 0.5f) * 2f) + signal.high * (1f - u)) * (0.7f + 0.3f * sin(t * 3f + i))
            val len = R * (0.06f + 0.5f * lv)
            val c0 = Offset(cx + cos(a) * R * 1.04f, cy + sin(a) * R * 1.04f)
            val c1 = Offset(cx + cos(a) * (R * 1.04f + len), cy + sin(a) * (R * 1.04f + len))
            drawLine(lerp(look.glow, look.accent, lv).copy(alpha = 0.7f * L), c0, c1, dp(2.2f), StrokeCap.Round)
        }
        drawCircle(Color(0xFF020208), R, Offset(cx, cy), alpha = 0.97f)
        drawCircle(look.accent.copy(alpha = (0.7f + 0.3f * signal.beat) * L), R, Offset(cx, cy), style = Stroke(dp(2.5f)))
        // The diamond ring: one bead of light breaking past the rim.
        val b = Offset(cx + cos(-0.7f) * R, cy + sin(-0.7f) * R)
        glows.draw(this, b.x, b.y, R * 0.35f, R * 0.35f, Color.White.toArgbInt(), (0.6f + 0.3f * signal.beat) * L)
        drawCircle(Color.White.copy(alpha = 0.9f * L), dp(3.5f), b)
    }

    /** Deep Impact's: a giant record turning on the horizon, the song's levels around its rim. */
    private fun drawRecord(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.40f
        val cx = vx + dx
        val cy = hy - R * 0.05f
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 1.55f, R * 1.3f, look.glow.toArgbInt(), (0.28f + 0.25f * signal.low) * L)
        // Behind the horizon: none of it shows below, where the sky's glow is.
        clipRect(bottom = hy + dp(1f)) { drawRecordDisc(this, cx, cy, R, L) }
    }

    /**
     * In open space the record lies nearly edge-on at the end of the path, like a galaxy: its
     * plane along the horizon's glow, its heart the light the planets are lit by, the path
     * running into it. It comes nearer as the song goes on.
     */
    private fun drawRecordInSpace(ds: DrawScope, dx: Float): Unit = with(ds) {
        val prog = (songNow / level.durationMs).coerceIn(0f, 1f)
        val R = w * (0.5f + 0.2f * prog)
        val cx = vx + dx
        val cy = hy - R * 0.03f
        val open = 0.2f + 0.05f * prog
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 1.45f, R * 0.55f, look.glow.toArgbInt(), (0.3f + 0.3f * signal.low) * L)
        withTransform({ scale(1f, open, Offset(cx, cy)) }) { drawRecordDisc(this, cx, cy, R, L, body = 0.8f) }
        // Its heart, beating with the bass.
        glows.draw(this, cx, cy, R * 0.55f, R * 0.32f, look.glow.toArgbInt(), (0.45f + 0.35f * signal.low) * L)
        glows.draw(this, cx, cy, R * 0.2f, R * 0.13f, Color.White.toArgbInt(), (0.4f + 0.3f * pump) * L)
    }

    private fun drawRecordDisc(ds: DrawScope, cx: Float, cy: Float, R: Float, L: Float, body: Float = 0.94f): Unit = with(ds) {
        drawCircle(Color(0xFF0A0620), R, Offset(cx, cy), alpha = body)
        for (k in 0 until 16) {
            val r = R * (0.36f + 0.62f * k / 15f)
            drawCircle(look.glow.copy(alpha = (if (k % 4 == 0) 0.16f else 0.07f) * L), r, Offset(cx, cy), style = Stroke(dp(1f)))
        }
        // The light on the grooves, turning with it.
        val ang = t * 40f
        rotate(ang, Offset(cx, cy)) {
            for (s in 0 until 2) {
                drawArc(Color.White.copy(alpha = 0.07f * L), s * 180f - 18f, 36f, true, Offset(cx - R * 0.97f, cy - R * 0.97f), Size(R * 1.94f, R * 1.94f))
            }
        }
        // The label.
        drawCircle(Brush.radialGradient(listOf(look.glow, lerp(look.glow, Color(0xFF6D28D9), 0.6f)), Offset(cx, cy), R * 0.32f), R * 0.32f, Offset(cx, cy), alpha = 0.9f * L)
        rotate(ang * 1.3f, Offset(cx, cy)) {
            drawCircle(Color.White.copy(alpha = 0.35f * L), R * 0.24f, Offset(cx, cy), style = Stroke(dp(1.5f)))
            drawArc(Color.White.copy(alpha = 0.6f * L), 20f, 60f, false, Offset(cx - R * 0.19f, cy - R * 0.19f), Size(R * 0.38f, R * 0.38f), style = Stroke(dp(3f), cap = StrokeCap.Round))
        }
        drawCircle(Color(0xFF0A0620), R * 0.035f, Offset(cx, cy))
        // Its rim, and the song around it: the bass low on the rim, the highs at the top.
        drawCircle(look.glow.copy(alpha = (0.55f + 0.35f * signal.beat) * L), R, Offset(cx, cy), style = Stroke(dp(2.5f)))
        if (rich) {
            val n = 64
            for (i in 0 until n) {
                val a = PI.toFloat() * (1f + i / (n - 1f))      // the upper half
                val u = abs(i / (n - 1f) - 0.5f) * 2f
                val lv = (signal.low * u + signal.mid * (1f - abs(u - 0.5f) * 2f) + signal.high * (1f - u)) * (0.7f + 0.3f * sin(t * 3f + i))
                val len = R * (0.02f + 0.14f * lv)
                val c0 = Offset(cx + cos(a) * (R + dp(4f)), cy + sin(a) * (R + dp(4f)))
                val c1 = Offset(cx + cos(a) * (R + dp(4f) + len), cy + sin(a) * (R + dp(4f) + len))
                drawLine(lerp(look.glow, look.accent, u).copy(alpha = 0.75f * L), c0, c1, dp(2.5f), StrokeCap.Round)
            }
        }
    }

    /** The other worlds': a portal of turning rings over the horizon, its heart beating with the bass. */
    private fun drawPortal(ds: DrawScope, dx: Float): Unit = with(ds) {
        val R = w * 0.34f
        val cx = vx + dx
        val cy = hy - R * 0.25f
        val L = 0.45f + 0.55f * signal.reveal
        glows.draw(this, cx, cy, R * 1.6f, R * 1.4f, look.glow.toArgbInt(), (0.25f + 0.3f * signal.low) * L)
        glows.draw(this, cx, cy, R * 0.6f, R * 0.6f, Color.White.toArgbInt(), (0.25f + 0.45f * signal.low) * L)
        for (k in 0 until 5) {
            val r = R * (0.35f + 0.16f * k)
            val dir = if (k % 2 == 0) 1f else -1f
            val c = if (k % 2 == 0) look.glow else look.accent
            rotate(t * (14f + k * 9f) * dir, Offset(cx, cy)) {
                val segs = 3 + k
                val sweep = 360f / segs
                for (s in 0 until segs) {
                    drawArc(c.copy(alpha = (0.55f - k * 0.07f + 0.25f * signal.beat) * L), s * sweep, sweep * 0.62f, false,
                        Offset(cx - r, cy - r), Size(r * 2f, r * 2f), style = Stroke(dp(3.5f - k * 0.4f), cap = StrokeCap.Round))
                }
            }
        }
    }

    /** Light from below the horizon, striking on the bars; more as the combo climbs. */
    /** Light along the horizon, behind the clouds: it flares with every kick. */
    private fun drawHorizonFlare(ds: DrawScope) {
        val a = signal.reveal * (if (calm) 0.5f else 1f)
        glows.draw(ds, vx, hy + dp(6f), w * 0.8f, h * 0.07f, look.glow.toArgbInt(), (0.12f + 0.55f * pump) * a)
        glows.draw(ds, vx, hy + dp(4f), w * 0.5f, h * 0.022f, Color.White.toArgbInt(), (0.05f + 0.4f * pump) * a)
    }

    private fun drawBeams(ds: DrawScope): Unit = with(ds) {
        val n = if (signal.tier >= 3) 8 else 5
        val L = (0.08f + 0.3f * signal.bar + 0.12f * pump + 0.06f * signal.tier + (if (signal.burstAge < 0.6f) 0.3f * (1f - signal.burstAge / 0.6f) else 0f)) *
            signal.reveal * (if (calm) 0.5f else 1f)
        if (L < 0.01f) return
        for (i in 0 until n) {
            val u = i / (n - 1f) - 0.5f
            val ang = u * 1.5f + sin(t * 0.4f + i) * 0.12f
            val bx = vx + u * w * 0.5f
            val len = hy * 1.1f
            val tipX = bx + sin(ang) * len
            val tipY = hy - cos(ang) * len
            val half = w * 0.035f
            path.reset()
            path.moveTo(bx - dp(6f), hy)
            path.lineTo(tipX - half, tipY)
            path.lineTo(tipX + half, tipY)
            path.lineTo(bx + dp(6f), hy)
            path.close()
            val c = if (i % 2 == 0) look.glow else look.accent
            drawPath(path, Brush.linearGradient(listOf(c.copy(alpha = 0.55f * L), c.copy(alpha = 0f)), Offset(bx, hy), Offset(tipX, tipY)), blendMode = BlendMode.Plus)
        }
    }

    /** Specks of light streaming past on both sides: the speed of it. */
    private fun drawMotes(ds: DrawScope): Unit = with(ds) {
        for (i in 0 until moteN) {
            val z = mZ[i]
            // In open space the nearest would go by as blurs: the stars do that there.
            if (space != null && z < 1.2f) continue
            proj(mX[i], z, mY[i])
            if (py < -10f || py > h + 10f) continue
            val a = smoothstepF(zFar, zFar - 4f, z) * smoothstepF(-1.4f, -0.6f, z) * 0.75f
            val r = unit * 0.07f * pk
            val c = if (i % 3 == 0) look.glow else look.accent
            glows.draw(this, px, py, r * 3f, r * 3f, c.toArgbInt(), a)
        }
    }

    private fun drawMusicNotes(ds: DrawScope): Unit = with(ds) {
        val L = 0.4f + 0.6f * signal.reveal
        for (i in 0 until noteN) {
            val x = nX[i] * w + sin(t * 0.8f + nPh[i]) * dp(10f)
            val y = hy * 0.35f + nY[i] * (h * 0.62f)
            val s = dp(13f) * nS[i] * (1f + 0.12f * signal.beat)
            val a = smoothstepF(-0.05f, 0.12f, nY[i]) * smoothstepF(1.02f, 0.85f, nY[i]) * L
            val c = if (i % 2 == 0) look.glow else look.accent
            glows.draw(this, x, y, s * 2.6f, s * 2.6f, c.toArgbInt(), 0.5f * a)
            rotate(sin(t * 1.1f + nPh[i]) * 12f, Offset(x, y)) {
                if (i % 3 == 0) {
                    // Two notes on a beam.
                    drawOval(c.copy(alpha = a), Offset(x - s * 0.95f, y + s * 0.2f), Size(s * 0.8f, s * 0.6f))
                    drawOval(c.copy(alpha = a), Offset(x + s * 0.35f, y), Size(s * 0.8f, s * 0.6f))
                    drawLine(c.copy(alpha = a), Offset(x - s * 0.2f, y + s * 0.45f), Offset(x - s * 0.2f, y - s * 1.3f), dp(2f))
                    drawLine(c.copy(alpha = a), Offset(x + s * 1.1f, y + s * 0.25f), Offset(x + s * 1.1f, y - s * 1.5f), dp(2f))
                    drawLine(c.copy(alpha = a), Offset(x - s * 0.2f, y - s * 1.3f), Offset(x + s * 1.1f, y - s * 1.5f), dp(4f))
                } else {
                    drawOval(c.copy(alpha = a), Offset(x - s * 0.5f, y), Size(s * 0.85f, s * 0.62f))
                    drawLine(c.copy(alpha = a), Offset(x + s * 0.3f, y + s * 0.3f), Offset(x + s * 0.3f, y - s * 1.35f), dp(2f))
                    path.reset()
                    path.moveTo(x + s * 0.3f, y - s * 1.35f)
                    path.quadraticBezierTo(x + s * 0.95f, y - s * 1.0f, x + s * 0.8f, y - s * 0.45f)
                    drawPath(path, c.copy(alpha = a), style = Stroke(dp(2.4f), cap = StrokeCap.Round))
                }
            }
        }
    }

    // ---- the path ----

    private fun drawRoad(ds: DrawScope, now: Float, alpha: Float) {
        val h0 = hopper.height(now, beats)
        val diving = h0 < -0.05f
        if (diving) drawOrb(ds, now, h0, alpha)
        drawPlatform(ds, now, alpha)
        // Far to near.
        val tMin = now - 1.4f / v
        val tMax = now + (zFar + 1f) / v
        var lo = 0; var hi = pads.size
        while (lo < hi) { val m = (lo + hi) ushr 1; if (pads[m].timeMs < tMin - 4000f) lo = m + 1 else hi = m }
        val first = lo
        var last = first
        while (last < pads.size && pads[last].timeMs <= tMax) last++
        for (i in last - 1 downTo first) {
            val p = pads[i]
            if (p.endMs < tMin) continue
            drawPad(ds, p, now, alpha)
        }
        drawLandingGuide(ds, now, alpha)
        drawRings(ds, now)
        if (!diving) drawOrb(ds, now, h0, alpha)
    }

    /** Where the orb waits for the song: a wide pad under it until it leaves for the first tile. */
    private fun drawPlatform(ds: DrawScope, now: Float, alpha: Float) {
        val zb = (takeoff - now) * v + 0.55f
        if (zb < -1.4f) return
        val zf = -2f
        val c = look.tiles[1]
        drawSlabShape(ds, 0f, 1.25f, zf, zb, c, lerp(c, Color.White, 0.3f), alpha * 0.95f, 0f, glowA = 0.5f, marks = false)
        // A ring on it, beating.
        proj(0f, 0f)
        val r = unit * (0.55f + 0.12f * signal.beat)
        ds.drawOval(Color.White.copy(alpha = (0.25f + 0.4f * signal.beat) * alpha), Offset(px - r, py - r * 0.3f), Size(r * 2f, r * 0.6f), style = Stroke(dp(2f)))
    }

    private fun drawPad(ds: DrawScope, p: Pad, now: Float, alpha: Float) {
        val res = run.results[p.index]
        val zf = (p.timeMs - now) * v - HD
        val zb = (p.endMs - now) * v + HD
        if (zb < -1.4f || zf > zFar + 1f) return
        val fade = smoothstepF(zFar + 0.6f, zFar - 1.4f, zf) * alpha
        val since = now - p.timeMs
        val missed = res == Judgement.MISS
        // A tile missed sinks away; the one landed on flashes.
        val sink = if (missed && since > 0f) -(since / 500f).pow(1.6f) * 1.2f else 0f
        val flash = if (res != null && !missed && since >= 0f) max(0f, 1f - since / 260f) else 0f
        val pulse = if (res == null) signal.beat * 0.5f else 0f
        val isNext = p.index == hopper.next
        for (k in 0..(if (p.twin >= 0) 1 else 0)) {
            val col = if (k == 0) p.column else p.twin
            val x = if (k == 0) p.x else p.twinX
            val on = res != null && !missed && hopper.onTwin[p.index] == (k == 1)
            val base = if (missed) Color(0xFF2B2445) else look.tiles[col]
            val bright = if (missed) Color(0xFF4A4166) else lerp(base, Color.White, 0.45f)
            val a = fade * (if (missed) max(0f, 1f - since / 900f) else 1f) * (if (res != null && !on && !missed) 0.6f else 1f)
            if (a < 0.01f) continue
            val gold = on && res == Judgement.PERFECT && flash > 0f
            drawSlabShape(ds, x, HW, zf, zb, base, bright, a, sink,
                glowA = (0.45f + pulse + (if (isNext) 0.25f else 0f)) * (if (missed) 0.2f else 1f),
                flash = if (on) flash else 0f, gold = gold, cracked = missed, marks = true, slab = p.slab,
                ridden = if (on && p.slab) ((now - p.timeMs) * v).coerceAtLeast(0f) else 0f)
        }
    }

    /**
     * One tile or slab: a glossy top from [zf] to [zb] ahead, [hw] each side of [x],
     * its front and the side the camera sees, light under it. Slabs get a
     * diamond every tile's length, and are lit where the orb has ridden.
     */
    private fun drawSlabShape(
        ds: DrawScope, x: Float, hw: Float, zf: Float, zb: Float, base: Color, bright: Color, alpha: Float, up: Float,
        glowA: Float = 0.45f, flash: Float = 0f, gold: Boolean = false, cracked: Boolean = false, marks: Boolean = true,
        slab: Boolean = false, ridden: Float = 0f
    ): Unit = with(ds) {
        val zfc = max(zf, -1.4f)
        proj(x - hw, zb, up); val blx = px; val yb = py; val kb = pk
        proj(x + hw, zb, up); val brx = px
        proj(x + hw, zfc, up); val frx = px; val fy = py; val kf = pk
        proj(x - hw, zfc, up); val flx = px
        if (fy < hy - dp(2f) || yb > h + dp(40f)) return
        val thickF = THICK * unit * kf
        val thickB = THICK * unit * kb
        // Light under it.
        proj(x, (zfc + zb) / 2f, up)
        glows.draw(this, px, py + thickF, (frx - flx) * 0.85f, max(dp(6f), (fy - yb) * 0.9f + thickF * 2f), base.toArgbInt(), glowA * alpha)
        val front = lerp(base, Color.Black, 0.45f)
        val side = lerp(base, Color.Black, 0.3f)
        // The side the camera sees: lit along its top edge, darker below.
        val rel = x - camX
        if (rel > hw) {
            path.reset(); path.moveTo(blx, yb); path.lineTo(flx, fy); path.lineTo(flx, fy + thickF); path.lineTo(blx, yb + thickB); path.close()
            drawPath(path, Brush.verticalGradient(listOf(lerp(side, bright, 0.25f), side, lerp(side, Color.Black, 0.35f)), startY = yb, endY = fy + thickF), alpha = alpha)
        } else if (rel < -hw) {
            path.reset(); path.moveTo(brx, yb); path.lineTo(frx, fy); path.lineTo(frx, fy + thickF); path.lineTo(brx, yb + thickB); path.close()
            drawPath(path, Brush.verticalGradient(listOf(lerp(side, bright, 0.25f), side, lerp(side, Color.Black, 0.35f)), startY = yb, endY = fy + thickF), alpha = alpha)
        }
        // The front: a lit lip at the top, the body going dark.
        path.reset(); path.moveTo(flx, fy); path.lineTo(frx, fy); path.lineTo(frx, fy + thickF); path.lineTo(flx, fy + thickF); path.close()
        drawPath(path, Brush.verticalGradient(listOf(lerp(base, Color.White, 0.08f), front, lerp(front, Color.Black, 0.4f)), startY = fy, endY = fy + thickF), alpha = alpha)
        // The top: glossy, lighter far, its colour near.
        path.reset(); path.moveTo(blx, yb); path.lineTo(brx, yb); path.lineTo(frx, fy); path.lineTo(flx, fy); path.close()
        drawPath(path, Brush.verticalGradient(listOf(bright, base, lerp(base, Color.Black, 0.12f)), startY = yb, endY = fy), alpha = alpha)
        if (!cracked) {
            // A panel of glass set into the top: a bevelled frame round a lit pane.
            val ins = 0.16f
            val zi0 = zb - (zb - zfc) * ins * 0.9f
            val zi1 = zfc + (zb - zfc) * ins * 0.9f
            proj(x - hw * (1f - ins), zi0, up); val p0x = px; val p0y = py
            proj(x + hw * (1f - ins), zi0, up); val p1x = px
            proj(x + hw * (1f - ins), zi1, up); val p2x = px; val p2y = py
            proj(x - hw * (1f - ins), zi1, up); val p3x = px
            path.reset(); path.moveTo(p0x, p0y); path.lineTo(p1x, p0y); path.lineTo(p2x, p2y); path.lineTo(p3x, p2y); path.close()
            drawPath(path, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), bright.copy(alpha = 0.16f), base.copy(alpha = 0f)), startY = p0y, endY = p2y), alpha = alpha)
            drawPath(path, Color.White, alpha = 0.22f * alpha, style = Stroke(max(dp(0.6f), dp(1.1f) * kf)))
            // The gloss: one bright streak across the glass, corner to corner.
            proj(x - hw * 0.95f, zb - (zb - zfc) * 0.05f, up); val s0x = px; val s0y = py
            proj(x - hw * 0.45f, zb - (zb - zfc) * 0.05f, up); val s1x = px
            proj(x + hw * 0.05f, zfc + (zb - zfc) * 0.35f, up); val s2x = px; val s2y = py
            proj(x - hw * 0.40f, zfc + (zb - zfc) * 0.35f, up); val s3x = px
            path.reset(); path.moveTo(s0x, s0y); path.lineTo(s1x, s0y); path.lineTo(s2x, s2y); path.lineTo(s3x, s2y); path.close()
            drawPath(path, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.04f)), startY = s0y, endY = s2y), alpha = alpha)
        }
        // Ridden: the slab lit from its start to under the orb.
        if (ridden > 0f) {
            val zr = min(zb, zf + ridden + HD)
            proj(x - hw * 0.7f, zr, up); val rx0 = px; val ry0 = py
            proj(x + hw * 0.7f, zr, up); val rx1 = px
            path.reset(); path.moveTo(rx0, ry0); path.lineTo(rx1, ry0); path.lineTo(frx - (frx - flx) * 0.15f, fy); path.lineTo(flx + (frx - flx) * 0.15f, fy); path.close()
            drawPath(path, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), bright.copy(alpha = 0.12f)), startY = ry0, endY = fy), alpha = alpha)
        }
        if (flash > 0f) {
            path.reset(); path.moveTo(blx, yb); path.lineTo(brx, yb); path.lineTo(frx, fy); path.lineTo(flx, fy); path.close()
            drawPath(path, if (gold) Ink.Gold else Color.White, alpha = flash * 0.5f * alpha)
        }
        // Its neon edge, blooming, and the bright line along the front.
        path.reset(); path.moveTo(blx, yb); path.lineTo(brx, yb); path.lineTo(frx, fy); path.lineTo(flx, fy); path.close()
        val edge = if (gold) Ink.Gold else bright
        if (!cracked) drawPath(path, edge, alpha = (0.22f + 0.18f * signal.beat) * alpha, style = Stroke(max(dp(3f), dp(7f) * kf)), blendMode = BlendMode.Plus)
        drawPath(path, edge, alpha = (0.8f + 0.2f * signal.beat) * alpha, style = Stroke(max(dp(1f), dp(2.2f) * kf)))
        drawLine(Color.White.copy(alpha = 0.85f * alpha), Offset(flx, fy), Offset(frx, fy), max(dp(1f), dp(2f) * kf), StrokeCap.Round)
        if (cracked) {
            proj(x - hw * 0.6f, zb - (zb - zfc) * 0.2f, up); val c0x = px; val c0y = py
            proj(x - hw * 0.05f, (zfc + zb) / 2f, up); val c1x = px; val c1y = py
            proj(x + hw * 0.15f, zfc + (zb - zfc) * 0.3f, up); val c2x = px; val c2y = py
            proj(x + hw * 0.7f, zfc + (zb - zfc) * 0.15f, up); val c3x = px; val c3y = py
            proj(x + hw * 0.35f, zb - (zb - zfc) * 0.15f, up); val c4x = px; val c4y = py
            val cc = Color(0xFF0B0716).copy(alpha = 0.9f * alpha)
            val sw = max(dp(1f), dp(2f) * kf)
            drawLine(cc, Offset(c0x, c0y), Offset(c1x, c1y), sw); drawLine(cc, Offset(c1x, c1y), Offset(c2x, c2y), sw)
            drawLine(cc, Offset(c2x, c2y), Offset(c3x, c3y), sw); drawLine(cc, Offset(c1x, c1y), Offset(c4x, c4y), sw)
            return
        }
        if (!marks) return
        // The white diamonds: one on a tile, one every length of a tile on a slab.
        val len = zb - zf
        val n = if (slab) max(1, (len / 0.95f).toInt()) else 1
        for (m in 0 until n) {
            val zc = if (n == 1) (zf + zb) / 2f else zf + HD + (len - 2 * HD) * m / (n - 1f).coerceAtLeast(1f)
            if (zc < -1.3f) continue
            diamond(this, x, zc, up, 0.13f, alpha * (if (slab && m > 0) 0.75f else 1f))
        }
    }

    private fun diamond(ds: DrawScope, x: Float, z: Float, up: Float, s: Float, alpha: Float): Unit = with(ds) {
        proj(x, z + s, up); val tx = px; val ty = py
        proj(x + s, z, up); val rx = px; val ry = py
        proj(x, z - s, up); val bx = px; val bY = py
        proj(x - s, z, up); val lx = px
        glows.draw(this, (lx + rx) / 2f, ry, (rx - lx) * 1.2f, (bY - ty) * 1.4f + dp(2f), Color.White.toArgbInt(), 0.35f * alpha)
        // A cut gem: four facets round a bright table, lit from the far left.
        val cx = (lx + rx) / 2f
        val t = 0.38f
        val ix0 = cx + (lx - cx) * t; val ix1 = cx + (rx - cx) * t
        val iy0 = ry + (ty - ry) * t; val iy1 = ry + (bY - ry) * t
        val facets = arrayOf(
            floatArrayOf(tx, ty, rx, ry, ix1, ry, cx, iy0) to 0.96f,
            floatArrayOf(rx, ry, bx, bY, cx, iy1, ix1, ry) to 0.70f,
            floatArrayOf(bx, bY, lx, ry, ix0, ry, cx, iy1) to 0.80f,
            floatArrayOf(lx, ry, tx, ty, cx, iy0, ix0, ry) to 1.00f
        )
        for ((q, v) in facets) {
            path.reset(); path.moveTo(q[0], q[1]); path.lineTo(q[2], q[3]); path.lineTo(q[4], q[5]); path.lineTo(q[6], q[7]); path.close()
            drawPath(path, Color(v, v, min(1f, v + 0.04f)), alpha = 0.95f * alpha)
        }
        path.reset(); path.moveTo(cx, iy0); path.lineTo(ix1, ry); path.lineTo(cx, iy1); path.lineTo(ix0, ry); path.close()
        drawPath(path, Color.White, alpha = alpha)
    }

    /** Where the orb would come down if it kept to where it is: a shadow on the next tile. */
    private fun drawLandingGuide(ds: DrawScope, now: Float, alpha: Float): Unit = with(ds) {
        val p = pads.getOrNull(hopper.next) ?: return
        val z = (p.timeMs - now) * v
        if (z > zFar * 0.6f || z < 0f) return
        val ox = hopper.x
        val over = abs(ox - p.x) < HW + 0.1f || (p.twin >= 0 && abs(ox - p.twinX) < HW + 0.1f)
        if (!over) return
        proj(ox, z)
        val r = ORB_R * unit * pk
        val a = (1f - z / (zFar * 0.6f)) * alpha
        drawOval(Color(0xFF07041A).copy(alpha = 0.45f * a), Offset(px - r, py - r * 0.32f), Size(r * 2f, r * 0.64f))
        drawOval(Color.White.copy(alpha = 0.55f * a), Offset(px - r * 1.15f, py - r * 0.37f), Size(r * 2.3f, r * 0.74f), style = Stroke(dp(1.5f)))
    }

    private fun drawRings(ds: DrawScope, now: Float): Unit = with(ds) {
        for (i in 0 until ringN) {
            val age = ringAge[i]
            if (age >= 0.45f) continue
            val p = pads.getOrNull(ringPad[i]) ?: continue
            val q = age / 0.45f
            val z = (p.timeMs - now) * v
            proj(ringX[i], max(z, -1.3f))
            val r = unit * (0.35f + 0.75f * q) * pk
            val c = if (ringGold[i]) Ink.Gold else Color.White
            drawOval(c.copy(alpha = (1f - q) * 0.9f), Offset(px - r, py - r * 0.3f), Size(r * 2f, r * 0.6f), style = Stroke(dp(3.5f) * (1f - q) + dp(1f)))
            if (ringGold[i]) glows.draw(this, px, py, r * 1.3f, r * 0.5f, Ink.Gold.toArgbInt(), 0.5f * (1f - q))
        }
    }

    /** The orb: a glossy dark ball with a neon rim, its halo, its streak, squashed as it lands. */
    private fun drawOrb(ds: DrawScope, now: Float, height: Float, alpha: Float): Unit = with(ds) {
        val R = ORB_R * unit
        val under = height < 0f
        val a = alpha * (if (under) (1f + height / Hopper.DIVE * 0.75f).coerceIn(0.2f, 1f) else 1f)
        // The streak: where it was, a moment ago, coming on behind it.
        for (k in 1 until trailN) {
            val i = (trNext + k) % trailN
            val tt = trT[i]
            if (tt.isNaN() || now - tt > 110f || tt > now) continue
            val z = (tt - now) * v
            proj(trX[i], z, trH[i] + ORB_R)
            val f = k / trailN.toFloat()
            glows.draw(this, px, py, R * pk * (0.5f + 0.9f * f), R * pk * (0.5f + 0.9f * f), trail.toArgbInt(), 0.32f * f * a)
        }
        proj(hopper.x, 0f, height + ORB_R)
        val cx = px
        val cy = py
        val sq = if (landAge < 0.12f) 1f - landAge / 0.12f else 0f
        val rx = R * (1f + 0.2f * sq)
        val ry = R * (1f - 0.18f * sq)
        val oy = cy + (R - ry)
        glows.draw(this, cx, oy, R * 3.2f, R * 3.2f, look.glow.toArgbInt(), (0.45f + 0.3f * signal.beat) * a)
        // Fever: a hot aura beating round it.
        if (run.fever(now)) {
            glows.draw(this, cx, oy, R * 2.7f, R * 2.7f, Ink.Gold.toArgbInt(), (0.32f + 0.3f * signal.beat) * a)
            glows.draw(this, cx, oy, R * 1.9f, R * 1.9f, Ink.Pink.toArgbInt(), (0.25f + 0.25f * signal.beat) * a)
        }
        OrbArt.draw(this, orb, cx, oy, rx, ry, a, now / 1000f, signal.beat, look.accent, look.glow)
        // Its shields: a glass bubble round it, a second ring for the second.
        val held = run.shields
        if (held > 0 && !under) {
            val rr = R * 1.5f
            glows.draw(this, cx, oy, rr * 1.25f, rr * 1.25f, Ink.Cyan.toArgbInt(), 0.14f * a)
            drawCircle(Ink.Cyan.copy(alpha = (0.55f + 0.3f * signal.beat) * a), rr, Offset(cx, oy), style = Stroke(dp(2.2f)))
            drawArc(
                Color.White.copy(alpha = 0.7f * a), 200f, 50f, false,
                Offset(cx - rr * 0.84f, oy - rr * 0.84f), Size(rr * 1.68f, rr * 1.68f), style = Stroke(dp(2f), cap = StrokeCap.Round)
            )
            if (held > 1) drawCircle(Color(0xFFB9F6FF).copy(alpha = 0.4f * a), rr * 1.17f, Offset(cx, oy), style = Stroke(dp(1.4f)))
        }
        // A shield taking a miss: its bubble bursts.
        if (savedAge < 0.45f) {
            val q = savedAge / 0.45f
            drawCircle(Ink.Cyan.copy(alpha = (1f - q) * 0.9f * alpha), R * (1.5f + 1.7f * q), Offset(cx, oy), style = Stroke(dp(3f) * (1f - q) + dp(1f)))
        }
        // Its heart, brighter as the combo climbs.
        val heart = (0.15f + 0.12f * signal.tier + 0.4f * signal.hit).coerceAtMost(0.9f)
        glows.draw(this, cx, oy, R * 0.9f, R * 0.9f, trail.toArgbInt(), heart * a * (if (orb == OrbSkin.MIDNIGHT) 1f else 0.6f))
    }

    private fun drawSparks(ds: DrawScope) {
        for (i in 0 until sparkN) {
            val age = sAge[i]
            if (age >= 0.6f) continue
            glows.draw(ds, sx[i], sy[i], dp(7f), dp(7f), sCol[i], 1f - age / 0.6f)
        }
    }

    // ------------------------------------------------------------ words --

    // Words over a bright sky and clouds: each with a soft dark shadow to stand on.
    private val shade = Shadow(Color(0xCC12062E), Offset(0f, dp(2f)), dp(10f))
    private val labelStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(800), fontSize = 12.sp, letterSpacing = 0.25.em, shadow = shade)
    private val popStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(900), fontStyle = FontStyle.Italic, fontSize = 24.sp, letterSpacing = 0.06.em, shadow = shade)
    private val bigStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(900), fontSize = 34.sp, letterSpacing = 0.06.em, shadow = shade)
    private val countStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(900), fontStyle = FontStyle.Italic, fontSize = 96.sp, shadow = shade)
    private val howStyle = TextStyle(fontFamily = Inter, fontWeight = FontWeight(700), fontSize = 15.sp, shadow = shade)

    private fun DrawScope.label(s: String, style: TextStyle, x: Float, y: Float, color: Color, alpha: Float = 1f, glow: Boolean = false) {
        if (alpha <= 0.01f) return
        val r = measurer.measure(AnnotatedString(s), style)
        if (glow) glows.draw(this, x, y, r.size.width * 0.75f, r.size.height * 0.9f, color.toArgbInt(), 0.45f * alpha)
        drawText(r, color = color, topLeft = Offset(x - r.size.width / 2f, y - r.size.height / 2f), alpha = alpha.coerceIn(0f, 1f))
    }

    private fun drawWords(ds: DrawScope, now: Float): Unit = with(ds) {
        val mid = hy + (planeY - hy) * 0.36f
        // A milestone.
        if (milestone >= 0 && milestoneAge < 1.4f) {
            val a = if (milestoneAge < 1f) min(1f, milestoneAge * 8f) else 1f - (milestoneAge - 1f) / 0.4f
            val n = Milestones.combos[milestone]
            val (text, col) = when {
                n >= 1000 -> "LEGENDARY  $n" to Ink.Gold
                n >= 500 -> "$n STREAK" to Ink.Gold
                n >= 200 -> "$n COMBO" to Ink.Gold
                n >= 50 -> "$n COMBO" to Color.White
                else -> "$n COMBO" to Color.White
            }
            label(text, bigStyle, vx, mid - milestoneAge * dp(10f), col, a, glow = true)
            if (n >= 100 && milestoneAge < 0.8f) {
                val p = milestoneAge / 0.8f
                drawCircle(col.copy(alpha = 0.6f * (1f - p)), dp(50f) + p * w * 0.45f, Offset(vx, mid), style = Stroke(dp(3f) * (1f - p) + dp(1f)))
            }
        }
        // A power-up won: its name, and what it does.
        val pw = power
        if (pw != null && powerAge < 1.7f) {
            val a = if (powerAge < 1.3f) min(1f, powerAge * 8f) else 1f - (powerAge - 1.3f) / 0.4f
            val y = mid + dp(58f) - powerAge * dp(8f)
            val (big, small, col) = when (pw) {
                Power.SHIELD -> Triple("SHIELD +1", "takes your next miss", Ink.Cyan)
                else -> Triple("FEVER ×2", "double points", Ink.Gold)
            }
            // Pale letters in the power's own glow: they read over the brightest clouds.
            val pale = if (pw == Power.SHIELD) Color(0xFFD2FAFF) else Color(0xFFFFEDB0)
            glows.draw(this, vx, y, dp(130f), dp(34f), col.toArgbInt(), 0.5f * a)
            label(big, popStyle.copy(fontSize = 30.sp), vx, y, pale, a, glow = true)
            label(small.uppercase(), labelStyle, vx, y + dp(28f), Color.White, a)
        }
        // The judgement, over the orb.
        val j = popJ
        if (j != null && popAge < 0.5f && impactAt.isNaN()) {
            val a = if (popAge < 0.3f) 1f else 1f - (popAge - 0.3f) / 0.2f
            val scale = if (popAge < 0.08f) 1.15f - popAge * 1.5f else 1f
            proj(hopper.x, 0f)
            val y = planeY - unit * 1.75f - popAge * dp(16f)
            if (popSaved) {
                glows.draw(this, px, y, dp(90f), dp(26f), Ink.Cyan.toArgbInt(), 0.45f * a)
                label("SHIELDED!", popStyle.copy(fontSize = (24f * scale).sp), px, y, Color(0xFFD2FAFF), a, glow = true)
            }
            else label(j.label.uppercase() + if (j == Judgement.PERFECT) "!" else "", popStyle.copy(fontSize = (24f * scale).sp), px, y, Ink.judgement(j), a, glow = j == Judgement.PERFECT)
        }
        // Taking a lost run up again: 3, 2, 1 on the beats before the player has the orb, GO as they do.
        val rc = resumeAt
        if (!rc.isNaN() && now > rc - 3f * beat && now < rc + beat * 0.8f) {
            val x = (now - (rc - 3f * beat)) / beat
            val k = floor(x).toInt()
            val inBeat = x - k
            val text = when (k) { 0 -> "3"; 1 -> "2"; 2 -> "1"; 3 -> "GO!"; else -> "" }
            if (text.isNotEmpty()) {
                label(text, countStyle.copy(fontSize = ((if (k == 3) 84f else 96f) * (1.2f - 0.2f * inBeat)).sp), vx, mid, if (k == 3) Ink.Gold else Color.White, (1f - inBeat).coerceIn(0f, 1f), glow = true)
            }
        }
        // The count-in, on the song's beat.
        if (!resumed && now < firstBeat + beat * 0.8f && now > countStartMs - beat) {
            val k = floor((now - countStartMs) / beat).toInt()
            val inBeat = ((now - countStartMs) / beat) - floor((now - countStartMs) / beat)
            val text = when (k) { 1 -> "3"; 2 -> "2"; 3 -> "1"; 4 -> "GO!"; else -> "" }
            if (text.isNotEmpty()) {
                val a = (1f - inBeat).coerceIn(0f, 1f)
                label(text, countStyle.copy(fontSize = ((if (k == 4) 84f else 96f) * (1.2f - 0.2f * inBeat)).sp), vx, mid, if (k == 4) Ink.Gold else Color.White, a, glow = true)
            }
        }
        // The level's title, coming out of the dark.
        if (!resumed && now < countStartMs + beat) {
            val a = ((now - openFrom) / 500f).coerceIn(0f, 1f) * (1f - ((now - countStartMs) / beat).coerceIn(0f, 1f))
            label("LEVEL %02d".format(level.number), labelStyle, vx, mid - dp(34f), look.accent, a)
            label(level.title.uppercase(), bigStyle, vx, mid, Color.White, a, glow = true)
            if (showHowTo) {
                label("Drag anywhere to steer the orb", howStyle, vx, mid + dp(40f), Color.White.copy(alpha = 0.85f), a)
                label("Land on every tile · ride the long ones", howStyle, vx, mid + dp(62f), Color.White.copy(alpha = 0.85f), a)
            }
        }
        // The impact.
        if (!impactAt.isNaN()) {
            val age = (now - impactAt) / 1000f
            val a = (age * 4f).coerceIn(0f, 1f) * (1f - ((age - 1.3f) / 0.4f).coerceIn(0f, 1f))
            label("TRACK COMPLETE", bigStyle, vx, mid, Color.White, a, glow = true)
            if (run.miss == 0) label("FULL COMBO", labelStyle.copy(fontSize = 14.sp), vx, mid + dp(34f), Ink.Gold, a)
        }
    }
}

private fun smoothstepF(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
