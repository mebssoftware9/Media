package com.media.app

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ============================================================================
//  SPACE - a world you fly through, not a painting behind the path
//
//  The path runs through open space towards the giant record. Everything is
//  light, drawn: no textures to get wrong.
//
//    Stars all round, near and far, streaming past at the path's speed: dots
//    in the quiet parts, streaks in the drops (warp).
//    Nebula clouds, soft and huge, drifting by on both sides.
//    Planets, a few on the way, coming up out of the dark and growing until
//    they go by: a ringed giant in the first groove, an ice moon below in
//    the breather, a rose planet, a second giant over the finale. Lit from
//    the record, ringed, banded, their air glowing with the bass.
//    A ring of light round the path at each phrase: the orb goes through it
//    on the downbeat, and so does the camera.
//    A comet across the sky as each drop comes in.
//
//  World units are the board's: x across, in tile widths (the columns are 1
//  apart), z ahead of the orb, up above the path.
// ============================================================================

internal class Space(
    private val level: LevelManifest,
    private val look: HopLook,
    /** The path's speed, tile widths per ms. */
    private val v: Float,
    private val rich: Boolean,
    private val calm: Boolean
) {
    // ---- the camera, as the board has it this frame ----
    private var vx = 0f
    private var hy = 0f
    private var planeY = 0f
    private var unit = 1f
    private var camD = 2.4f
    private var camX = 0f
    private var lift = 0f
    private var dens = 1f
    private var w = 1f
    private var h = 1f

    fun camera(vx: Float, hy: Float, planeY: Float, unit: Float, camD: Float, camX: Float, lift: Float, density: Float, w: Float, h: Float) {
        if (h != this.h) below = null
        this.vx = vx; this.hy = hy; this.planeY = planeY; this.unit = unit; this.camD = camD
        this.camX = camX; this.lift = lift; this.dens = density; this.w = w; this.h = h
    }

    private var ox = 0f
    private var oy = 0f
    private fun p(x: Float, z: Float, up: Float) {
        val k = camD / (camD + max(z, Z_NEAR * camD))
        ox = vx + (x - camX) * unit * k
        oy = hy + (planeY - hy) * k - up * unit * k + lift
    }
    private fun k(z: Float) = camD / (camD + max(z, Z_NEAR * camD))

    private val rnd = java.util.Random(level.number * 31L + 5L)

    // ---- stars, all round ----
    private val starN = if (rich) 300 else 140
    private val sX = FloatArray(starN)
    private val sU = FloatArray(starN)
    private val sZ = FloatArray(starN)
    private val sB = FloatArray(starN)
    private val sC = IntArray(starN)
    private val starCols = intArrayOf(0xFFE4EAFF.toInt(), 0xFFE4EAFF.toInt(), 0xFFE4EAFF.toInt(), 0xFF9FF5FF.toInt(), 0xFFFFB8F2.toInt())

    private fun placeStar(i: Int, z: Float) {
        val th = rnd.nextFloat() * 2f * PI.toFloat()
        val r = 3.2f + 40f * rnd.nextFloat().pow(1.5f)
        sX[i] = cos(th) * r
        sU[i] = sin(th) * r * 0.8f + 1.5f
        sZ[i] = z
        sB[i] = 0.3f + 0.7f * rnd.nextFloat().pow(2f)
        sC[i] = starCols[rnd.nextInt(starCols.size)]
    }

    // ---- nebula clouds, drifting by ----
    private val nebN = if (rich) 14 else 8
    private val nX = FloatArray(nebN)
    private val nU = FloatArray(nebN)
    private val nZ = FloatArray(nebN)
    private val nR = FloatArray(nebN)
    private val nC = IntArray(nebN)
    private val nebCols = intArrayOf(0xFF5B3BFF.toInt(), 0xFFD946EF.toInt(), 0xFF3E7BFF.toInt(), 0xFF8B5CF6.toInt())

    private fun placeNebula(i: Int, z: Float) {
        val side = if (rnd.nextBoolean()) 1f else -1f
        nX[i] = side * (14f + rnd.nextFloat() * 36f)
        nU[i] = -22f + rnd.nextFloat() * 36f
        nZ[i] = z
        nR[i] = 9f + rnd.nextFloat() * 14f
        nC[i] = nebCols[rnd.nextInt(nebCols.size)]
    }

    init {
        for (i in 0 until starN) placeStar(i, rnd.nextFloat() * STAR_FAR)
        for (i in 0 until nebN) placeNebula(i, 10f + rnd.nextFloat() * (NEB_FAR - 10f))
    }

    // ---- planets on the way ----
    private class Planet(
        /** When it is abeam, song ms. */
        val atMs: Float,
        val x: Float, val up: Float, val r: Float,
        val lit: Int, val body: Int, val rim: Int,
        /** Its rings' colour, 0 for none. */
        val ring: Int,
        val bands: Boolean,
        /** The tilt of its rings and bands, degrees. */
        val tilt: Float
    ) {
        var shade: RadialGradient? = null
        /** Where it was drawn this frame, px, and how far off: the stars behind it are hidden. */
        var sx = 0f; var sy = 0f; var sr = 0f; var sz = -1f
        var glint: RadialGradient? = null
    }

    private val planets = run {
        val end = level.durationMs
        listOf(
            // A ringed giant on the right, through the opening and the build.
            Planet(40000f, 92f, 14f, 44f, 0xFFC9B8FF.toInt(), 0xFF5A46D6.toInt(), 0xFF9AB8FF.toInt(), 0xFFF0C8FF.toInt(), true, -16f),
            // An ice moon low on the left, in the first groove.
            Planet(80000f, -63f, -9f, 22f, 0xFFE2FBFF.toInt(), 0xFF2F6BD0.toInt(), 0xFF8FF3FF.toInt(), 0, false, 0f),
            // A rose planet over the breather and the second groove.
            Planet(112000f, 93f, 18f, 40f, 0xFFFFC8EE.toInt(), 0xFFA632CF.toInt(), 0xFFFF8AD8.toInt(), 0, true, 12f),
            // A second giant, rings and all, for the finale.
            Planet(end + 14000f, -126f, 26f, 62f, 0xFFC0CEFF.toInt(), 0xFF4B3FC8.toInt(), 0xFFA8B8FF.toInt(), 0xFFFFD6F5.toInt(), true, 18f)
        )
    }

    // ---- the rings, at the phrases ----
    private val gates: FloatArray = run {
        val out = ArrayList<Float>()
        val b = level.beatsMs
        var i = level.downbeatIndex
        while (i < b.size) {
            val t = b[i]
            val role = level.sectionAt(t)?.role
            val strong = role == "groove" || role == "advanced" || role == "finale"
            if (t > 3000f && (strong || (i - level.downbeatIndex) % 32 == 0)) out.add(t)
            i += 16
        }
        out.toFloatArray()
    }

    /** A comet as each drop comes in. */
    private val comets: FloatArray = level.sections
        .filter { it.role == "groove" || it.role == "advanced" || it.role == "finale" }
        .map { it.startMs - 300f }.toFloatArray()

    // ---- the song ----
    private var energy = 0.35f
    private var fresh = true
    private val lv = FloatArray(3)
    private var t = 0f

    /** [dz]: how far the path came on since the last step. */
    fun step(dt: Float, now: Float, dz: Float, low: Float, mid: Float, high: Float) {
        t += dt
        val target = when (val s = level.sectionAt(now)) {
            null -> if (now < 0f) 0.3f else 0.8f
            else -> when (s.role) {
                "opening" -> 0.32f + 0.12f * ((now - s.startMs) / (s.endMs - s.startMs))
                "build" -> 0.45f + 0.4f * ((now - s.startMs) / (s.endMs - s.startMs)).coerceIn(0f, 1f).pow(2f)
                "groove" -> 1f
                "breather" -> 0.5f
                "advanced" -> 1.05f
                "finale" -> 1.15f
                else -> 0.8f
            }
        }
        energy = if (fresh) target else energy + (target - energy) * (1f - exp(-dt / 0.45f))
        val b = if (fresh) 1f else 1f - exp(-dt / 0.07f)
        lv[0] += (low - lv[0]) * b
        lv[1] += (mid - lv[1]) * b
        lv[2] += (high - lv[2]) * b
        fresh = false
        for (i in 0 until starN) {
            sZ[i] -= dz
            if (sZ[i] < -1.2f) placeStar(i, sZ[i] + STAR_FAR)
        }
        for (i in 0 until nebN) {
            nZ[i] -= dz
            if (nZ[i] < 2f) placeNebula(i, nZ[i] + NEB_FAR - 2f)
        }
    }

    // ---- drawing ----
    private val add = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glows = HashMap<Int, RadialGradient>()
    private val m = Matrix()
    private val path = Path()
    private val oval = RectF()

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, col: Int, a: Float) {
        if (a < 0.008f || r < 0.5f) return
        val g = glows.getOrPut(col) {
            RadialGradient(0f, 0f, 1f, intArrayOf(col, col and 0x7FFFFFFF.toInt() or 0x40000000, col and 0x00FFFFFF), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        }
        m.setScale(r, r); m.postTranslate(x, y)
        g.setLocalMatrix(m)
        add.shader = g
        add.alpha = (a.coerceIn(0f, 1f) * 255f).toInt()
        c.drawCircle(x, y, r, add)
        add.shader = null
    }

    /** Below the sky's painting: space going on down, darker towards the bottom. */
    fun drawBelow(c: Canvas, skyBottom: Float) {
        val g = below ?: LinearGradient(0f, skyBottom - 2f, 0f, h,
            intArrayOf(0xFF1F2078.toInt(), 0xFF100E48.toInt(), 0xFF05040F.toInt()), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            .also { below = it }
        // Its own paint, always opaque: the shared one keeps the alpha of whatever it drew last.
        belowPaint.shader = g
        c.drawRect(-w * 0.2f, skyBottom - 2f, w * 1.2f, h * 1.1f, belowPaint)
    }
    private val belowPaint = Paint()

    // The far stars below the horizon: too far off to move as the path goes by.
    private val deepN = if (rich) 260 else 140
    private val dX = FloatArray(deepN) { rnd.nextFloat() }
    private val dY = FloatArray(deepN) { rnd.nextFloat().pow(0.8f) }
    private val dR = FloatArray(deepN) { 0.5f + 1.1f * rnd.nextFloat().pow(3f) }
    private val dP = FloatArray(deepN) { rnd.nextFloat() * 6.3f }

    /** The far stars, under the horizon's glow: [top] is where they start, px. */
    fun drawDeepStars(c: Canvas, top: Float, reveal: Float) {
        fill.shader = null
        val L = 0.5f + 0.5f * reveal
        for (i in 0 until deepN) {
            val x = dX[i] * w * 1.1f - w * 0.05f
            val y = top + dY[i] * (h - top)
            val tw = 0.65f + 0.35f * sin(t * (0.7f + dP[i] * 0.3f) + dP[i])
            fill.color = if (i % 7 == 0) 0xFFFFC4F2.toInt() else if (i % 5 == 0) 0xFFA8F4FF.toInt() else 0xFFE8ECFF.toInt()
            fill.alpha = (255f * L * tw * (0.35f + 0.4f * (dR[i] - 0.5f))).toInt().coerceIn(0, 255)
            c.drawCircle(x, y, dR[i] * dens, fill)
        }
    }
    private var below: LinearGradient? = null

    /** The nebula clouds and the planets: behind the stars. */
    fun drawFar(c: Canvas, now: Float, reveal: Float) {
        val e = energy * reveal
        for (i in 0 until nebN) {
            val z = nZ[i]
            p(nX[i], z, nU[i])
            val r = nR[i] * unit * k(z)
            val a = (0.2f + 0.1f * e + 0.14f * lv[0] * e) * smoothstep(NEB_FAR, NEB_FAR - 40f, z) * smoothstep(4f, 18f, z) * reveal
            glow(c, ox, oy, r, nC[i], a)
        }
    }

    /** The planets: in front of the record, which is further off than any of them. */
    fun drawPlanets(c: Canvas, now: Float, reveal: Float) {
        for (pl in planets) pl.sz = -1f
        for (j in planets.indices.reversed()) planet(c, planets[j], now, reveal)
    }

    private fun planet(c: Canvas, pl: Planet, now: Float, reveal: Float) {
        // At a set pace, whatever the path's: the same sky at any speed.
        val z = (pl.atMs - now) * PLANET_V
        if (z < 3f || z > PLANET_FAR) return
        p(pl.x, z, pl.up)
        val cx = ox; val cy = oy
        val r = pl.r * unit * k(z)
        val reach = r * (if (pl.ring != 0) 2.4f else 1.5f)
        if (cx + reach < 0f || cx - reach > w || cy + reach < 0f || cy - reach > h) return
        pl.sx = cx; pl.sy = cy; pl.sr = r * 0.97f; pl.sz = z
        val a = smoothstep(PLANET_FAR, PLANET_FAR - 120f, z) * (0.6f + 0.4f * reveal)
        val alpha = (a * 255f).toInt().coerceIn(0, 255)
        // Lit from the record, at the end of the path.
        var lx = vx - cx; var ly = hy - cy
        val ln = sqrt(lx * lx + ly * ly).coerceAtLeast(1f)
        lx /= ln; ly /= ln
        // Its air, glowing with the bass.
        glow(c, cx, cy, r * 1.32f, pl.rim, (0.28f + 0.25f * lv[0] * energy) * a)
        if (pl.ring != 0) rings(c, pl, cx, cy, r, alpha, back = true)
        // The body: flat, its bands, then the shade round to the night side.
        fill.color = pl.body
        fill.alpha = alpha
        c.drawCircle(cx, cy, r, fill)
        if (pl.bands) {
            c.save()
            path.reset(); path.addCircle(cx, cy, r, Path.Direction.CW)
            c.clipPath(path)
            c.rotate(pl.tilt, cx, cy)
            val n = 9
            for (b in 0 until n) {
                val y0 = cy - r + 2f * r * b / n
                val th = 2f * r / n * (0.45f + 0.5f * ((b * 37 % 11) / 11f))
                fill.color = if (b % 2 == 0) pl.lit else 0xFF1A1040.toInt()
                fill.alpha = (alpha * (if (b % 2 == 0) 0.22f else 0.18f)).toInt()
                c.drawRect(cx - r * 1.2f, y0, cx + r * 1.2f, y0 + th, fill)
            }
            c.restore()
        }
        val glint = pl.glint ?: RadialGradient(0f, 0f, 1f, intArrayOf(pl.lit, pl.lit and 0x00FFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP).also { pl.glint = it }
        m.setScale(r * 0.95f, r * 0.95f); m.postTranslate(cx + lx * r * 0.42f, cy + ly * r * 0.42f)
        glint.setLocalMatrix(m)
        fill.shader = glint
        fill.alpha = (alpha * 0.85f).toInt()
        c.drawCircle(cx, cy, r, fill)
        val shade = pl.shade ?: RadialGradient(0f, 0f, 1f,
            intArrayOf(0x00000000, 0x00000000, 0xB005030F.toInt(), 0xF205030F.toInt()), floatArrayOf(0f, 0.38f, 0.72f, 1f), Shader.TileMode.CLAMP).also { pl.shade = it }
        m.setScale(r * 1.6f, r * 1.6f); m.postTranslate(cx + lx * r * 0.55f, cy + ly * r * 0.55f)
        shade.setLocalMatrix(m)
        fill.shader = shade
        fill.alpha = alpha
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
        // Its rim, lit on the side to the record.
        stroke.color = pl.rim
        stroke.strokeWidth = max(dens, r * 0.03f)
        stroke.alpha = (alpha * 0.55f).toInt()
        oval.set(cx - r, cy - r, cx + r, cy + r)
        val ang = Math.toDegrees(kotlin.math.atan2(ly, lx).toDouble()).toFloat()
        c.drawArc(oval, ang - 70f, 140f, false, stroke)
        if (pl.ring != 0) rings(c, pl, cx, cy, r, alpha, back = false)
    }

    /** A planet's rings: the far half behind it, the near half in front. */
    private fun rings(c: Canvas, pl: Planet, cx: Float, cy: Float, r: Float, alpha: Int, back: Boolean) {
        c.save()
        c.rotate(pl.tilt, cx, cy)
        if (back) c.clipRect(cx - r * 3f, cy - r * 3f, cx + r * 3f, cy) else c.clipRect(cx - r * 3f, cy, cx + r * 3f, cy + r * 3f)
        val bands = floatArrayOf(1.45f, 1.62f, 1.86f, 2.12f)
        val wid = floatArrayOf(0.10f, 0.16f, 0.2f, 0.07f)
        val al = floatArrayOf(0.35f, 0.6f, 0.45f, 0.25f)
        for (b in bands.indices) {
            val rx = r * bands[b]
            val ry = rx * 0.2f
            oval.set(cx - rx, cy - ry, cx + rx, cy + ry)
            stroke.color = pl.ring
            stroke.strokeWidth = r * wid[b] * 0.5f
            stroke.alpha = (alpha * al[b] * (if (back) 0.75f else 1f)).toInt()
            c.drawOval(oval, stroke)
        }
        c.restore()
    }

    /** The stars, the rings and the comets: in front of the planets, behind the path. */
    fun drawNear(c: Canvas, now: Float, reveal: Float, beat: Float) {
        val e = energy * reveal
        val glowK = if (calm) 0.4f else 1f
        // Warp: in the drops the stars draw out into streaks.
        val warp = (((energy - 0.45f) / 0.6f).coerceIn(0f, 1f) * (0.65f + 0.35f * min(1f, lv[0] * 1.3f))) * (if (calm) 0.5f else 1f)
        val tw = 0.8f + 0.3f * beat * glowK
        for (i in 0 until starN) {
            val z = sZ[i]
            if (z < -1f) continue
            val kk = k(z)
            p(sX[i], z, sU[i])
            val x0 = ox; val y0 = oy
            if (x0 < -40f || x0 > w + 40f || y0 < -40f || y0 > h + 40f) continue
            if (behindPlanet(x0, y0, z)) continue
            val a = sB[i] * smoothstep(STAR_FAR, 50f, z) * smoothstep(-1f, 1.5f, z) * tw * (0.45f + 0.55f * reveal)
            if (a < 0.02f) continue
            val rr = max(dens * 0.9f, unit * kk * 0.035f * (0.6f + sB[i]))
            line.color = sC[i]
            // Its trail, faint, as long as the warp is strong; then the star.
            val len = 0.04f + 2.6f * warp
            p(sX[i], z + len, sU[i])
            line.strokeWidth = rr * 1.3f
            line.alpha = (min(1f, a) * 110f).toInt()
            c.drawLine(x0, y0, ox, oy, line)
            val mx = x0 + (ox - x0) * 0.22f; val my = y0 + (oy - y0) * 0.22f
            line.strokeWidth = rr * 2f
            line.alpha = (min(1f, a) * 255f).toInt()
            c.drawLine(x0, y0, mx, my, line)
            if (sB[i] > 0.75f && z < 40f) glow(c, x0, y0, rr * 7f, sC[i], a * 0.25f)
        }
        drawGates(c, now, e, beat, glowK)
        drawComets(c, now, reveal)
    }

    private fun behindPlanet(x: Float, y: Float, z: Float): Boolean {
        for (pl in planets) {
            if (pl.sz < 0f || z < pl.sz) continue
            val dx = x - pl.sx; val dy = y - pl.sy
            if (dx * dx + dy * dy < pl.sr * pl.sr) return true
        }
        return false
    }

    private fun drawGates(c: Canvas, now: Float, e: Float, beat: Float, glowK: Float) {
        if (gates.isEmpty()) return
        var lo = 0; var hi = gates.size
        val tMin = now + (Z_NEAR * camD) / v
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (gates[mid] < tMin) lo = mid + 1 else hi = mid }
        var i = lo
        while (i < gates.size) {
            val z = (gates[i] - now) * v
            if (z > 42f) break
            if (z > Z_NEAR * camD + 0.2f) {
                val near = smoothstep(-1.2f, 0.8f, z) * smoothstep(42f, 26f, z)
                val through = exp(-(z * z) / 0.8f)
                val a = (0.5f + 0.4f * beat * glowK + 0.6f * through * glowK) * (0.6f + 0.4f * e) * near
                val col = if (i % 2 == 0) look.accent.toArgb() else look.glow.toArgb()
                p(0f, z, 1.8f)
                val cx = ox; val cy = oy
                val R = 3.5f * unit * k(z)
                val wd = max(dens * 1.2f, R * 0.022f)
                line.color = col
                line.strokeWidth = wd * 6f; line.alpha = (a * 0.18f * 255f).toInt().coerceIn(0, 255)
                c.drawCircle(cx, cy, R, line)
                line.strokeWidth = wd; line.alpha = (a * 255f).toInt().coerceIn(0, 255)
                c.drawCircle(cx, cy, R, line)
                line.alpha = (a * 0.45f * 255f).toInt().coerceIn(0, 255)
                c.drawCircle(cx, cy, R * 0.9f, line)
                // Marks round it, turning.
                oval.set(cx - R * 1.07f, cy - R * 1.07f, cx + R * 1.07f, cy + R * 1.07f)
                line.strokeWidth = wd * 2.2f; line.alpha = (a * 0.8f * 255f).toInt().coerceIn(0, 255)
                val turn = (t * 30f + i * 17f) % 360f
                for (q in 0 until 6) c.drawArc(oval, turn + q * 60f, 12f, false, line)
            }
            i++
        }
    }

    private fun drawComets(c: Canvas, now: Float, reveal: Float) {
        for ((j, t0) in comets.withIndex()) {
            val u = (now - t0) / 2200f
            if (u < 0f || u > 1f) continue
            val dir = if (j % 2 == 0) 1f else -1f
            val sx = if (dir > 0) -0.1f * w else 1.1f * w
            val ex = if (dir > 0) 1.1f * w else -0.1f * w
            val sy = hy * (0.36f + 0.08f * (j % 3))
            val ey = sy + hy * 0.18f
            val x = sx + (ex - sx) * u
            val y = sy + (ey - sy) * u
            val dx = (ex - sx); val dy = (ey - sy)
            val dl = sqrt(dx * dx + dy * dy)
            val tx = -dx / dl; val ty = -dy / dl
            val a = smoothstep(0f, 0.12f, u) * smoothstep(1f, 0.8f, u) * reveal
            val tail = w * 0.42f
            for (s in 0 until 6) {
                val f0 = s / 6f; val f1 = (s + 1) / 6f
                line.color = if (s < 2) 0xFFFFFFFF.toInt() else look.accent.toArgb()
                line.strokeWidth = dens * (5f - s * 0.7f)
                line.alpha = (a * (1f - f0) * 0.8f * 255f).toInt().coerceIn(0, 255)
                c.drawLine(x + tx * tail * f0, y + ty * tail * f0, x + tx * tail * f1, y + ty * tail * f1, line)
            }
            glow(c, x, y, dens * 26f, look.accent.toArgb(), a * 0.7f)
            glow(c, x, y, dens * 9f, 0xFFFFFFFF.toInt(), a)
        }
    }

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val q = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return q * q * (3f - 2f * q)
    }

    companion object {
        /** Nearest a thing is drawn, in camera distances (behind the orb: negative). */
        const val Z_NEAR = -0.6f
        const val STAR_FAR = 160f
        const val NEB_FAR = 180f
        const val PLANET_FAR = 420f
        /** The planets' pace, tile widths per ms. */
        const val PLANET_V = 0.005f
    }
}
