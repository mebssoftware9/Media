package com.media.app

import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// ============================================================================
//  THE CITY - a world built in 3D round the path, not painted behind it
//
//  The path runs high through a city of plain blocks: shaded faces going
//  dark towards the depths, their edges lit in neon, a neon grid far below.
//  No textures: shapes, light and the music. The blocks stand on both sides,
//  come on out of the haze and go by; the near rows hide the far ones.
//
//  It keeps to the song. It is laid out to it: low roofs and the record in
//  full view in the opening and the breathers, towers rising through the
//  build, a canyon in the drops. The skyline bounces to the bass, the mids
//  and the highs (each block to one of them); the edges flash on the beat;
//  a gate of light stands over the path at each phrase, the orb going
//  through it on the downbeat; the grid below pulses.
//
//  World units are the board's: x across, in tile widths (the columns are 1
//  apart), z ahead of the orb, up above the path. The city's own positions
//  are distances along the path from the song's start (the orb is at
//  now * v), so it goes by at the path's speed.
// ============================================================================

internal class City(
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
        if (hy != this.hy || planeY != this.planeY || unit != this.unit || h != this.h) { groundFog = null; groundFill = null }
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

    // ---- the colours: a deep violet city, two neons ----
    private val fogC = Color(0xFF2B1F72)
    private val deepC = Color(0xFF07041A)
    private val roofC = Color(0xFF30258A)
    private val edgeC = intArrayOf(look.accent.toArgb(), look.glow.toArgb())

    /** 0..1 haze at [z] ahead. */
    private fun fog(z: Float): Float = min(0.95f, 1f - exp(-max(0f, z - 3f) / 34f))

    // ---- the blocks ----
    // Each row of blocks (a side, near or far), in order along the path.
    private class Row(n: Int, val near: Boolean) {
        var size = 0
        val x0 = FloatArray(n)      // its face to the path, |x|
        val x1 = FloatArray(n)      // its back, |x|
        val d0 = FloatArray(n)      // its front, along the path
        val d1 = FloatArray(n)      // its back
        val top = FloatArray(n)     // its roof, above the path
        val edge = IntArray(n)      // which neon its edges are
        val band = IntArray(n)      // what it bounces to: 0 the bass, 1 the mids, 2 the highs
        val crown = BooleanArray(n) // a band of light round its top
    }

    private val rows = ArrayList<Pair<Row, Float>>()    // the row and its side (-1 left, 1 right); far rows first

    /** How deep the grid is below the path. */
    private val ground = 24f

    /**
     * How built up the city is where the orb is at song time [ms]: 0 low
     * roofs and open sky, 1 a canyon of towers.
     */
    private fun builtUp(ms: Float): Float {
        val s = level.sectionAt(ms) ?: return if (ms < 0f) 0f else 0.5f
        val u = ((ms - s.startMs) / (s.endMs - s.startMs)).coerceIn(0f, 1f)
        return when (s.role) {
            "opening" -> 0.05f + 0.15f * u
            "build" -> 0.2f + 0.55f * u
            "groove" -> 0.85f
            "breather" -> 0.15f
            "advanced" -> 0.95f
            "finale" -> 1f
            else -> 0.5f
        }
    }

    init {
        val rnd = java.util.Random(level.number * 7919L + 17L)
        val end = (level.durationMs + 6000f) * v + Z_FAR + 20f
        fun row(near: Boolean): Row {
            val r = Row(4096, near)
            var d = -12f + rnd.nextFloat() * 3f
            while (d < end && r.size < 4096) {
                val i = r.size
                val b = builtUp(d / v)
                val depth = if (near) 2.6f + rnd.nextFloat() * 4.6f else 3.5f + rnd.nextFloat() * 7f
                val x0 = if (near) 4.1f + rnd.nextFloat() * 1.2f else 11.5f + rnd.nextFloat() * 3f
                r.x0[i] = x0
                r.x1[i] = x0 + (if (near) 2.4f + rnd.nextFloat() * 3.2f else 4f + rnd.nextFloat() * 5f)
                r.d0[i] = d
                r.d1[i] = d + depth
                val q = rnd.nextFloat()
                r.top[i] = if (near) when {
                    q < 0.85f - 0.75f * b -> -12f + rnd.nextFloat() * 10f              // low: its roof seen from above
                    q < 0.95f - 0.6f * b -> 0f + rnd.nextFloat() * 7f
                    else -> 7f + rnd.nextFloat().pow(1.5f) * (12f + 14f * b)        // the towers
                } else -6f + rnd.nextFloat().pow(1.3f) * (14f + 26f * b)
                r.edge[i] = rnd.nextInt(2)
                r.band[i] = rnd.nextInt(3)
                r.crown[i] = near && rnd.nextFloat() < 0.35f
                r.size++
                // Mostly an alley between, now and then a street across, wide open.
                d += depth + if (rnd.nextFloat() < 0.12f) 3f + rnd.nextFloat() * 3f else 0.4f + rnd.nextFloat() * 1.4f
            }
            return r
        }
        rows.add(row(false) to -1f)
        rows.add(row(false) to 1f)
        rows.add(row(true) to -1f)
        rows.add(row(true) to 1f)
    }

    // ---- the gates, at the phrases ----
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

    // ---- the song ----
    private var energy = 0.35f
    private var fresh = true
    /** The bass, the mids and the highs, smoothed: what the skyline bounces to. */
    private val lv = FloatArray(3)

    fun step(dt: Float, now: Float, low: Float, mid: Float, high: Float) {
        val target = when (val s = level.sectionAt(now)) {
            null -> if (now < 0f) 0.3f else 0.8f
            else -> when (s.role) {
                "opening" -> 0.32f + 0.12f * ((now - s.startMs) / (s.endMs - s.startMs))
                "build" -> 0.45f + 0.4f * ((now - s.startMs) / (s.endMs - s.startMs)).coerceIn(0f, 1f).pow(2f)
                "groove" -> 1f
                "breather" -> 0.55f
                "advanced" -> 1.05f
                "finale" -> 1.15f
                else -> 0.8f
            }
        }
        val a = 1f - exp(-dt / 0.45f)
        energy = if (fresh) target else energy + (target - energy) * a
        val b = if (fresh) 1f else 1f - exp(-dt / 0.07f)
        lv[0] += (low - lv[0]) * b
        lv[1] += (mid - lv[1]) * b
        lv[2] += (high - lv[2]) * b
        fresh = false
    }

    // ---- drawing ----
    /** A face, light at its top and dark towards the depths. Unit space, down the face. */
    private val frontShade = LinearGradient(0f, 0f, 0f, 1f,
        intArrayOf(0xFF3E309F.toInt(), 0xFF221A6C.toInt(), 0xFF110B44.toInt(), deepC.toArgb()),
        floatArrayOf(0f, 0.03f, 0.3f, 0.85f), Shader.TileMode.CLAMP)
    /** The face to the path: in its own shade. */
    private val sideShade = LinearGradient(0f, 0f, 0f, 1f,
        intArrayOf(0xFF2C2282.toInt(), 0xFF160F52.toInt(), 0xFF0A0630.toInt(), deepC.toArgb()),
        floatArrayOf(0f, 0.03f, 0.3f, 0.85f), Shader.TileMode.CLAMP)
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val path = Path()
    private val m = Matrix()
    private val m2 = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val wc = FloatArray(12)
    private val filters = HashMap<Int, ColorMatrixColorFilter>()

    /** Its colours, [bright] times, with [fog] of the haze over them. */
    private fun filter(bright: Float, fog: Float): ColorMatrixColorFilter {
        val bi = (bright * 24f).roundToInt().coerceIn(0, 48)
        val fi = (fog * 31f).roundToInt().coerceIn(0, 31)
        return filters.getOrPut(bi * 32 + fi) {
            val f = fi / 31f
            val b = bi / 24f * (1f - f)
            ColorMatrixColorFilter(floatArrayOf(
                b, 0f, 0f, 0f, fogC.red * f * 255f,
                0f, b, 0f, 0f, fogC.green * f * 255f,
                0f, 0f, b, 0f, fogC.blue * f * 255f,
                0f, 0f, 0f, 1f, 0f
            ))
        }
    }

    /** The quad of the world in [wc] (x, z, up at each corner) into [path], and the
     * mapping from [src] (a point on the face at each corner) to the screen into [m]. */
    private fun quad(): Boolean {
        path.reset()
        for (i in 0 until 4) {
            p(wc[i * 3], wc[i * 3 + 1], wc[i * 3 + 2])
            dst[i * 2] = ox; dst[i * 2 + 1] = oy
            if (i == 0) path.moveTo(ox, oy) else path.lineTo(ox, oy)
        }
        path.close()
        return m.setPolyToPoly(src, 0, dst, 0, 4)
    }

    /** A wall (its corners in [wc], 0 at its top and 1 at its foot in [src]),
     * shaded down its height in its own perspective. */
    private fun wall(c: Canvas, shade: LinearGradient, bright: Float, fog: Float) {
        if (!quad()) return
        shade.setLocalMatrix(m)
        face.shader = shade
        face.colorFilter = filter(bright, fog)
        c.drawPath(path, face)
        face.shader = null
        face.colorFilter = null
    }

    /** The grid far below, going by; under everything. */
    fun drawGround(c: Canvas, now: Float, reveal: Float, beat: Float) {
        val at = now * v
        p(0f, 0f, -ground)
        val yNear = min(oy, h + 40f)
        val yFar = hy - 1f
        m2.reset(); m2.setTranslate(0f, lift)
        // The depths, dark near, the haze at the horizon.
        val g0 = groundFill ?: gradientDown().also { groundFill = it }
        g0.setLocalMatrix(m2)
        fill.shader = g0
        c.drawRect(-w * 0.2f, yFar, w * 1.2f, yNear, fill)
        fill.shader = null
        // The grid: lines across, going by, and lines along to the horizon.
        val e = energy * reveal
        val glowK = if (calm) 0.4f else 1f
        val a = (0.3f + 0.35f * e + 0.35f * beat * glowK) * reveal
        val cell = 3f
        val off = ((at % cell) + cell) % cell
        line.color = look.glow.toArgb()
        var z = cell - off
        while (z < 130f) {
            if (z > 4f) {
                p(-90f, z, -ground); val x0 = ox; val y = oy
                p(90f, z, -ground)
                line.strokeWidth = max(dens, unit * k(z) * 0.05f)
                line.alpha = (a * 255f).toInt().coerceIn(0, 255)
                c.drawLine(x0, y, ox, y, line)
            }
            z += cell
        }
        val n = if (rich) 16 else 10
        for (i in -n..n) {
            val x = i * cell
            p(x, 4f, -ground); val x0 = ox; val y0 = oy
            p(x, 200f, -ground)
            line.strokeWidth = max(dens, unit * k(4f) * 0.05f)
            line.alpha = (a * 0.8f * 255f).toInt().coerceIn(0, 255)
            c.drawLine(x0, y0, ox, oy, line)
        }
        // The haze over it, thicker far off. The grid's distance is the same
        // along each row of the screen, so a gradient down the screen.
        val g1 = groundFog ?: run {
            val n2 = 10
            val ys = FloatArray(n2); val cs = IntArray(n2)
            for (i in 0 until n2) {
                val zz = 2f * (300f / 2f).pow(i / (n2 - 1f))
                p(0f, zz, -ground)
                ys[i] = oy - lift
                cs[i] = fogC.copy(alpha = fog(zz + ground * 0.4f)).toArgb()
            }
            val top = ys[n2 - 1]; val bot = ys[0]
            LinearGradient(0f, top, 0f, bot, IntArray(n2) { cs[n2 - 1 - it] }, FloatArray(n2) { (ys[n2 - 1 - it] - top) / (bot - top) }, Shader.TileMode.CLAMP)
                .also { groundFog = it }
        }
        g1.setLocalMatrix(m2)
        fill.shader = g1
        c.drawRect(-w * 0.2f, yFar, w * 1.2f, yNear, fill)
        fill.shader = null
    }
    private var groundFog: LinearGradient? = null
    private var groundFill: LinearGradient? = null

    /** The depths down the screen: the haze at the horizon, dark towards the near edge. */
    private fun gradientDown(): LinearGradient {
        p(0f, 6f, -ground); val y0 = oy - lift
        p(0f, 60f, -ground); val y1 = oy - lift
        return LinearGradient(0f, hy, 0f, y0, intArrayOf(fogC.toArgb(), deepC.toArgb(), deepC.toArgb()),
            floatArrayOf(0f, ((y1 - hy) / (y0 - hy)).coerceIn(0.01f, 0.99f), 1f), Shader.TileMode.CLAMP)
    }

    /** The blocks and the gates: after the far skyline, before the path. */
    fun draw(c: Canvas, now: Float, reveal: Float, beat: Float, bar: Float) {
        val at = now * v
        val hc = (planeY - hy) / unit           // the camera's height above the path
        val e = energy * reveal
        val glowK = if (calm) 0.4f else 1f
        for ((row, side) in rows) {
            // The first in view, then far to near.
            var lo = 0; var hi = row.size
            val nearD = at + Z_NEAR * camD
            while (lo < hi) { val mid = (lo + hi) ushr 1; if (row.d1[mid] < nearD) lo = mid + 1 else hi = mid }
            var last = lo
            while (last < row.size && row.d0[last] < at + Z_FAR) last++
            for (i in last - 1 downTo lo) block(c, row, i, side, at, hc, e, beat, bar, glowK)
        }
        drawGates(c, now, e, beat, glowK)
    }

    private fun block(c: Canvas, r: Row, i: Int, side: Float, at: Float, hc: Float, e: Float, beat: Float, bar: Float, glowK: Float) {
        val z0 = r.d0[i] - at
        val z1 = r.d1[i] - at
        val zn = Z_NEAR * camD + 0.01f
        val zc = max(z0, zn)
        // The skyline bounces to the music: the near blocks more.
        val lvl = lv[r.band[i]]
        val top = r.top[i] + (if (r.near) 2.4f else 3.5f) * lvl * e * (if (calm) 0.4f else 1f)
        val xi = r.x0[i] * side
        val xo = r.x1[i] * side
        val f0 = fog(max(0f, z0))
        val fm = fog(max(0f, (zc + z1) * 0.5f))
        val bright = 0.75f + 0.35f * e
        // On a face, 0 is its top and 1 its foot, for the shade down it.
        val foot = 1f / (top + ground)
        // The face to the path.
        if (z1 > zc) {
            wc[0] = xi; wc[1] = zc; wc[2] = top
            wc[3] = xi; wc[4] = z1; wc[5] = top
            wc[6] = xi; wc[7] = z1; wc[8] = -ground
            wc[9] = xi; wc[10] = zc; wc[11] = -ground
            src[0] = zc * foot; src[1] = 0f; src[2] = z1 * foot; src[3] = 0f
            src[4] = z1 * foot; src[5] = 1f; src[6] = zc * foot; src[7] = 1f
            wall(c, sideShade, bright, fm)
        }
        // Its front.
        if (z0 > zn) {
            wc[0] = xi; wc[1] = z0; wc[2] = top
            wc[3] = xo; wc[4] = z0; wc[5] = top
            wc[6] = xo; wc[7] = z0; wc[8] = -ground
            wc[9] = xi; wc[10] = z0; wc[11] = -ground
            src[0] = xi * foot; src[1] = 0f; src[2] = xo * foot; src[3] = 0f
            src[4] = xo * foot; src[5] = 1f; src[6] = xi * foot; src[7] = 1f
            wall(c, frontShade, bright, f0)
        }
        // Its roof, seen from above.
        val roof = top < hc - 0.3f && z1 > zc
        if (roof) {
            path.reset()
            p(xi, zc, top); path.moveTo(ox, oy)
            p(xo, zc, top); path.lineTo(ox, oy)
            p(xo, z1, top); path.lineTo(ox, oy)
            p(xi, z1, top); path.lineTo(ox, oy)
            path.close()
            val d = ((2f - top) / (ground * 0.7f + 2f)).coerceIn(0f, 1f)
            fill.color = lerpC(lerpC(roofC, deepC, d * 0.8f), fogC, fm).toArgb()
            c.drawPath(path, fill)
        }
        // Its edges in neon: the outline it shows, as bright as its beat.
        if (!r.near && fm > 0.8f) return
        val col = edgeC[r.edge[i]]
        val flash = beat * (0.35f + 0.65f * min(1f, lvl * 1.4f)) * glowK
        val a = (if (r.near) 0.4f + 0.4f * e + 0.6f * flash else 0.18f + 0.22f * e + 0.25f * flash) * (1f - fm)
        if (a < 0.02f) return
        val kk = k(max(zc, z0))
        val down = top - 3.5f
        if (z0 > zn) {
            p(xi, z0, top); val ax = ox; val ay = oy
            p(xo, z0, top); val bx = ox
            neon(c, ax, ay, bx, ay, col, a, kk)
            p(xi, z0, down); neon(c, ax, ay, ox, oy, col, a, kk)
            fade(c, xi, z0, down, col, a, kk)
            if (!roof) { p(xo, z0, down); neon(c, bx, ay, ox, oy, col, a * 0.7f, kk) }
        }
        p(xi, zc, top); val sx = ox; val sy = oy
        p(xi, z1, top); val ex = ox; val ey = oy
        neon(c, sx, sy, ex, ey, col, a, kk)
        p(xi, z1, down); neon(c, ex, ey, ox, oy, col, a * 0.6f, k(z1))
        if (roof) {
            p(xo, z1, top); neon(c, ex, ey, ox, oy, col, a * 0.6f, k(z1))
            val fx = ox; val fy = oy
            p(xo, zc, top); neon(c, fx, fy, ox, oy, col, a * 0.6f, kk)
        }
        if (r.crown[i]) {
            val cu = top - 1.4f
            val ca = a * (0.5f + 0.5f * bar * glowK)
            p(xi, zc, cu); val cx0 = ox; val cy0 = oy
            p(xi, z1, cu); neon(c, cx0, cy0, ox, oy, col, ca, kk)
            if (z0 > zn) { p(xi, z0, cu); val fx = ox; val fy = oy; p(xo, z0, cu); neon(c, fx, fy, ox, oy, col, ca, kk) }
        }
    }

    /** An edge going down into the depths, fading as it goes. */
    private fun fade(c: Canvas, x: Float, z: Float, from: Float, col: Int, a: Float, kk: Float) {
        var u = from
        var f = 0.55f
        while (f > 0.06f && u > -ground) {
            p(x, z, u); val x0 = ox; val y0 = oy
            p(x, z, u - 4f)
            neon(c, x0, y0, ox, oy, col, a * f, kk)
            u -= 4f; f *= 0.55f
        }
    }

    private fun neon(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, col: Int, a: Float, kk: Float) {
        val wd = max(dens * 1.1f, unit * kk * 0.045f)
        line.color = col
        line.strokeWidth = wd * 4f; line.alpha = (a * 0.22f * 255f).toInt().coerceIn(0, 255)
        c.drawLine(x0, y0, x1, y1, line)
        line.strokeWidth = wd; line.alpha = (a * 255f).toInt().coerceIn(0, 255)
        c.drawLine(x0, y0, x1, y1, line)
    }

    private fun drawGates(c: Canvas, now: Float, e: Float, beat: Float, glowK: Float) {
        if (gates.isEmpty()) return
        // Those from just behind the orb to the haze.
        var lo = 0; var hi = gates.size
        val tMin = now + (Z_NEAR * camD) / v
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (gates[mid] < tMin) lo = mid + 1 else hi = mid }
        var i = lo
        while (i < gates.size) {
            val z = (gates[i] - now) * v
            if (z > 60f) break
            if (z > Z_NEAR * camD + 0.2f) {
                val f = fog(z)
                val near = smoothstep(-1.4f, 0.6f, z) * smoothstep(60f, 40f, z)
                // A flash as the orb goes through.
                val through = exp(-(z * z) / 0.6f)
                val a = (0.55f + 0.45f * beat * glowK + 0.6f * through * glowK) * (0.6f + 0.4f * e) * (1f - 0.6f * f) * near
                val col = edgeC[(i + 1) % 2]
                val gk = max(k(z) * 3f, 0.25f)
                val hw = 2.75f
                val topU = 3.3f
                p(-hw, z, topU); val lx = ox; val ty = oy
                p(hw, z, topU); val rx = ox
                p(-hw, z, -ground); val by = oy
                neon(c, lx, by, lx, ty, col, a, gk)
                neon(c, rx, by, rx, ty, col, a, gk)
                neon(c, lx, ty, rx, ty, col, a, gk)
                // A second frame just inside, the gate's depth.
                p(-hw + 0.25f, z + 0.3f, topU - 0.25f); val ix = ox; val iy = oy
                p(hw - 0.25f, z + 0.3f, topU - 0.25f)
                neon(c, ix, iy, ox, iy, col, a * 0.5f, gk * 0.6f)
                // A chevron on the beam, pointing the way.
                p(-0.5f, z, topU); val c0x = ox
                p(0f, z, topU - 0.5f); val c1x = ox; val c1y = oy
                p(0.5f, z, topU); val c2x = ox
                neon(c, c0x, ty, c1x, c1y, col, a, gk * 0.8f)
                neon(c, c1x, c1y, c2x, ty, col, a, gk * 0.8f)
            }
            i++
        }
    }

    private fun lerpC(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t)

    private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    companion object {
        /** Nearest a thing is drawn, in camera distances (behind the orb: negative). */
        const val Z_NEAR = -0.6f
        /** Farthest a block is drawn, tile widths. */
        const val Z_FAR = 90f
    }
}
