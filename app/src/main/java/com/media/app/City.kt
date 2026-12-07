package com.media.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.IOException
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A world's city kit, painted by tools/make_city.py into
 * assets/worlds/<id>/city/: four kinds of tower face, a roof, the streets
 * far below, lit billboards. Every texture tiles. A world that has one is
 * built in 3D round the path: see [City].
 */
class CityKit(val facades: List<Bitmap>, val roof: Bitmap, val streets: Bitmap, val boards: List<Bitmap>) {
    companion object {
        fun load(context: Context, world: World): CityKit? {
            val dir = "worlds/${world.id}/city"
            val names = try { context.assets.list(dir)?.toSet() ?: emptySet() } catch (e: IOException) { emptySet() }
            if ("streets.webp" !in names) return null
            return try {
                fun bmp(n: String): Bitmap = context.assets.open("$dir/$n").use {
                    BitmapFactory.decodeStream(it) ?: throw IOException("$dir/$n did not decode")
                }.also { it.setHasMipMap(true) }
                CityKit((0 until 4).map { bmp("facade-$it.webp") }, bmp("roof.webp"), bmp("streets.webp"), (0 until 2).map { bmp("board-$it.webp") })
            } catch (e: Exception) {
                Log.w("Hopsody", "no city for ${world.id}", e)
                null
            }
        }
    }
}

// ============================================================================
//  THE CITY - a world built in 3D round the path, not painted behind it
//
//  The path runs high through a canyon of towers: they stand on both sides
//  from the streets far below, come on out of the haze and go by. Each is a
//  box drawn in true perspective (its faces mapped with the kit's textures),
//  the near rows in front of the far ones, darker towards the depths, lost in
//  the haze far off. The streets below go by under the path.
//
//  It keeps to the song: its windows light up with the music, dim in the
//  breathers and blaze in the drops; neon edges and billboards beat; a gate
//  of light stands over the path at each phrase, the orb going through it on
//  the downbeat; beacons on the tall towers flash on the bars; cars stream
//  below, both ways.
//
//  World units are the board's: x across, in tile widths (the columns are 1
//  apart), z ahead of the orb, up above the path. The city's own positions
//  are distances along the path from the song's start (the orb is at
//  now * v), so it goes by at the path's speed.
// ============================================================================

internal class City(
    private val kit: CityKit,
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
        if (hy != this.hy || planeY != this.planeY || unit != this.unit || h != this.h) groundFog = null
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

    // ---- the colours ----
    private val fogC = Color(0xFF3B2A9E)
    /** The haze over the streets: darker, the depths between the towers. */
    private val deepC = Color(0xFF1A1252)
    private val abyss = Color(0xFF03020C)
    private val neon = intArrayOf(look.accent.toArgb(), look.glow.toArgb(), look.tiles[1].toArgb(), look.tiles[0].toArgb())

    /** 0..1 haze at [z] ahead. */
    private fun fog(z: Float): Float = min(0.94f, 1f - exp(-max(0f, z - 3f) / 34f))

    // ---- the towers ----
    // Each row of towers (a side, near or far), in order along the path.
    private class Row(n: Int) {
        var size = 0
        val x0 = FloatArray(n)      // its face to the path, |x|
        val x1 = FloatArray(n)      // its back, |x|
        val d0 = FloatArray(n)      // its front, along the path
        val d1 = FloatArray(n)      // its back
        val top = FloatArray(n)     // its roof, above the path
        val style = IntArray(n)
        val u = FloatArray(n)       // where its face's texture starts
        val neon = IntArray(n)      // its neon edge's colour, 0 for none
        val board = IntArray(n)     // its billboard, -1 for none
    }

    private val rows = ArrayList<Pair<Row, Float>>()    // the row and its side (-1 left, 1 right); outer rows first

    /** How deep the streets are below the path. */
    private val ground = 30f

    /**
     * How built up the city is where the orb is at song time [ms]: 0 low
     * roofs and open sky, 1 a canyon of towers. The city is laid out to the
     * song: it opens low (the record in full view), rises through the build,
     * is a canyon in the drops, opens out again in the breathers.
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
            val r = Row(4096)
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
                val s = rnd.nextFloat()
                r.style[i] = when { s < 0.4f -> 0; s < 0.65f -> 1; s < 0.9f -> 2; else -> 3 }
                r.u[i] = (rnd.nextInt(8) * 64).toFloat()
                r.neon[i] = if (near && rnd.nextFloat() < 0.38f) neon[rnd.nextInt(neon.size)] else 0
                r.board[i] = if (near && r.top[i] > 9f && rnd.nextFloat() < 0.35f) rnd.nextInt(kit.boards.size) else -1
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

    // ---- traffic, below the path ----
    private val carN = if (rich) 16 else 7
    private val cX = FloatArray(carN)
    private val cUp = FloatArray(carN)
    private val cD = FloatArray(carN)       // along the path
    private val cV = FloatArray(carN)       // its own speed along the path, tile widths per ms (negative: coming)
    private val carRnd = java.util.Random(5)
    private var spawned = false
    private fun spawn(i: Int, at: Float, anywhere: Boolean) {
        val coming = carRnd.nextFloat() < 0.5f
        cX[i] = (if (carRnd.nextBoolean()) 1f else -1f) * (1.6f + carRnd.nextFloat() * 1.8f)
        cUp[i] = -6f - carRnd.nextFloat() * 16f
        cV[i] = if (coming) -v * (0.8f + carRnd.nextFloat() * 1.2f) else v * (0.3f + carRnd.nextFloat() * 1.6f)
        val z = when {
            anywhere -> carRnd.nextFloat() * 70f
            coming || cV[i] > v -> if (coming) 55f + carRnd.nextFloat() * 25f else -1.5f
            else -> 55f + carRnd.nextFloat() * 25f
        }
        cD[i] = at + z
    }

    // ---- the song ----
    private var energy = 0.35f
    private var fresh = true
    private var t = 0f
    private var lastNow = 0f

    fun step(dt: Float, now: Float) {
        t += dt
        lastNow = now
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
        energy = if (fresh) target else energy + (target - energy) * (1f - exp(-dt / 0.45f))
        fresh = false
        val at = now * v
        if (!spawned) { for (i in 0 until carN) spawn(i, at, true); spawned = true }
        for (i in 0 until carN) {
            cD[i] += cV[i] * dt * 1000f
            val z = cD[i] - at
            if (z < -2f || z > 90f) spawn(i, at, false)
        }
    }

    // ---- drawing ----
    private val shaders = kit.facades.map { BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    private val roofShader = BitmapShader(kit.roof, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    private val streetShader = BitmapShader(kit.streets, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    private val boardShaders = kit.boards.map { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    /** Dark towards the depths: clear above the path, the abyss's colour far below. Unit space, down. */
    private val depthShade = LinearGradient(0f, 0f, 0f, 1f,
        intArrayOf(0x00000000, abyss.copy(alpha = 0.55f).toArgb(), abyss.copy(alpha = 0.92f).toArgb()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
    private val tex = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val add = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD) }
    private val glowShaders = HashMap<Int, RadialGradient>()
    private val path = Path()
    private val m = Matrix()
    private val m2 = Matrix()
    private val src = FloatArray(8)
    private val dst = FloatArray(8)
    private val filters = HashMap<Int, ColorMatrixColorFilter>()

    /** Its texture's colours, [bright] times, with [fog] of the haze over them. */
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

    /**
     * A quad of the world, its corners (x, z, up) in [wc], textured by
     * [shader] with the texture's (u, v) at each corner in [tc]: drawn in true
     * perspective. Leaves [m] the texture-to-screen matrix, for more passes.
     */
    private fun quad(c: Canvas, wc: FloatArray, tc: FloatArray, paint: Paint) {
        path.reset()
        for (i in 0 until 4) {
            p(wc[i * 3], wc[i * 3 + 1], wc[i * 3 + 2])
            dst[i * 2] = ox; dst[i * 2 + 1] = oy
            if (i == 0) path.moveTo(ox, oy) else path.lineTo(ox, oy)
        }
        path.close()
        if (!m.setPolyToPoly(tc, 0, dst, 0, 4)) return
        (paint.shader as? BitmapShader)?.setLocalMatrix(m)
        c.drawPath(path, paint)
    }

    private val wc = FloatArray(12)

    /** The streets far below, going by; under everything. */
    fun drawGround(c: Canvas, now: Float, reveal: Float) {
        val at = now * v
        val ppu = kit.streets.width / 32f
        val z0 = 2f; val z1 = 40f
        // Any four points of the plane give its mapping; the streets cover the
        // band of the screen between the near edge and the horizon.
        val xs = floatArrayOf(-10f, 10f, 10f, -10f)
        val zs = floatArrayOf(z0, z0, z1, z1)
        for (i in 0 until 4) {
            p(xs[i], zs[i], -ground)
            dst[i * 2] = ox; dst[i * 2 + 1] = oy
            src[i * 2] = xs[i] * ppu + ppu * 0f
            src[i * 2 + 1] = -(at + zs[i]) * ppu
        }
        if (!m.setPolyToPoly(src, 0, dst, 0, 4)) return
        streetShader.setLocalMatrix(m)
        tex.shader = streetShader
        tex.alpha = 255
        tex.colorFilter = filter(0.45f + 0.35f * min(1f, energy) * reveal, 0f)
        p(0f, 0f, -ground)
        val yNear = min(oy, h + 40f)
        val yFar = hy + 1f
        c.drawRect(-w * 0.2f, yFar, w * 1.2f, yNear, tex)
        tex.colorFilter = null
        // The haze over it, thicker far off: a gradient down the screen, the
        // streets' distance being the same along each row.
        val g = groundFog ?: run {
            val n = 10
            val ys = FloatArray(n); val cs = IntArray(n)
            for (i in 0 until n) {
                val z = 2f * (300f / 2f).pow(i / (n - 1f))
                p(0f, z, -ground)
                ys[i] = oy - lift
                val f = fog(z + ground * 0.6f)
                cs[i] = lerpC(deepC, fogC, smoothstep(30f, 200f, z)).copy(alpha = f * 0.98f).toArgb()
            }
            val top = ys[n - 1]; val bot = ys[0]
            val pos = FloatArray(n) { (ys[n - 1 - it] - top) / (bot - top) }
            val col = IntArray(n) { cs[n - 1 - it] }
            LinearGradient(0f, top, 0f, bot, col, pos, Shader.TileMode.CLAMP).also { groundFog = it }
        }
        m2.reset(); m2.setTranslate(0f, lift)
        g.setLocalMatrix(m2)
        shade.shader = g
        c.drawRect(-w * 0.2f, yFar - 2f, w * 1.2f, yNear, shade)
        shade.shader = null
    }
    private var groundFog: LinearGradient? = null

    /** The towers, the gates, the traffic: after the far skyline, before the path. */
    fun draw(c: Canvas, now: Float, reveal: Float, beat: Float, bar: Float, pump: Float) {
        val at = now * v
        val hc = (planeY - hy) / unit           // the camera's height above the path
        val e = energy * reveal
        val glowK = if (calm) 0.5f else 1f
        for ((row, side) in rows) {
            // The first in view, then far to near.
            var lo = 0; var hi = row.size
            val nearD = at + Z_NEAR * camD
            while (lo < hi) { val mid = (lo + hi) ushr 1; if (row.d1[mid] < nearD) lo = mid + 1 else hi = mid }
            var last = lo
            while (last < row.size && row.d0[last] < at + Z_FAR) last++
            for (i in last - 1 downTo lo) tower(c, row, i, side, at, hc, e, beat, bar, pump, glowK)
        }
        traffic(c, at, e)
        drawGates(c, now, e, beat, glowK)
    }

    private fun tower(c: Canvas, r: Row, i: Int, side: Float, at: Float, hc: Float, e: Float, beat: Float, bar: Float, pump: Float, glowK: Float) {
        val z0 = r.d0[i] - at
        val z1 = r.d1[i] - at
        val zc = max(z0, Z_NEAR * camD + 0.01f)
        val top = r.top[i]
        val xi = r.x0[i] * side
        val xo = r.x1[i] * side
        val sh = shaders[r.style[i]]
        val f0 = fog(max(0f, z0))
        val px = PX
        // How bright: the face to the path catches less light than the front.
        val lit = 0.5f + 0.24f * e
        val pulse = (0.08f + 0.3f * e + 0.3f * pump * glowK) * e
        // The face to the path.
        if (z1 > zc) {
            wc[0] = xi; wc[1] = zc; wc[2] = top
            wc[3] = xi; wc[4] = z1; wc[5] = top
            wc[6] = xi; wc[7] = z1; wc[8] = -ground
            wc[9] = xi; wc[10] = zc; wc[11] = -ground
            val ua = r.u[i] + (r.d0[i] + (zc - z0)) * px * -side
            val ub = r.u[i] + r.d1[i] * px * -side
            src[0] = ua; src[1] = 0f; src[2] = ub; src[3] = 0f
            src[4] = ub; src[5] = (top + ground) * px; src[6] = ua; src[7] = (top + ground) * px
            val fm = fog(max(0f, (zc + z1) * 0.5f))
            face(c, sh, lit * 0.72f, fm, pulse * 0.85f, top)
            val b = r.board[i]
            if (b >= 0 && z1 - zc > 2.8f) board(c, b, xi - side * 0.02f, z0, top, fm, e, beat, glowK)
        }
        // Its front.
        if (z0 > Z_NEAR * camD + 0.01f) {
            wc[0] = xi; wc[1] = z0; wc[2] = top
            wc[3] = xo; wc[4] = z0; wc[5] = top
            wc[6] = xo; wc[7] = z0; wc[8] = -ground
            wc[9] = xi; wc[10] = z0; wc[11] = -ground
            val ua = r.u[i] + 37f
            val ub = ua + (r.x1[i] - r.x0[i]) * px
            src[0] = ua; src[1] = 0f; src[2] = ub; src[3] = 0f
            src[4] = ub; src[5] = (top + ground) * px; src[6] = ua; src[7] = (top + ground) * px
            face(c, sh, lit, f0, pulse, top)
        }
        // Its roof, seen from above.
        if (top < hc - 0.3f && z1 > zc) {
            wc[0] = xi; wc[1] = zc; wc[2] = top
            wc[3] = xo; wc[4] = zc; wc[5] = top
            wc[6] = xo; wc[7] = z1; wc[8] = top
            wc[9] = xi; wc[10] = z1; wc[11] = top
            for (j in 0 until 4) { src[j * 2] = wc[j * 3] * px; src[j * 2 + 1] = -(wc[j * 3 + 1] + at) * px }
            tex.shader = roofShader
            tex.colorFilter = filter((0.5f + 0.3f * e) * (1f - depthAt(top) * 0.9f), fog(max(0f, (zc + z1) * 0.5f)))
            quad(c, wc, src, tex)
            tex.colorFilter = null
        }
        // Neon down its edge to the path and round its crown; a beacon on the tall ones.
        val nc = r.neon[i]
        if (nc != 0 && z0 > Z_NEAR * camD) {
            val a = (0.35f + 0.55f * e + 0.3f * beat * glowK) * (1f - f0)
            if (a > 0.02f) {
                val kk = k(z0)
                p(xi, z0, top); val tx = ox; val ty = oy
                p(xi, z0, max(-ground, top - 26f)); val by = oy
                p(xo, z0, top); val rx = ox
                neonLine(c, tx, by, tx, ty, nc, a, kk)
                neonLine(c, tx, ty, rx, ty, nc, a, kk)
                p(xi, max(zc, z0), top); val ax = ox; val ay = oy
                p(xi, z1, top)
                neonLine(c, ax, ay, ox, oy, nc, a * 0.8f, kk)
            }
        }
        if (top > 16f && z0 > 0f) {
            val a = (0.25f + 0.75f * bar) * (1f - f0) * min(1f, e * 1.5f)
            p(xi, z0, top + 0.15f)
            glow(c, ox, oy, max(dens * 3f, unit * k(z0) * 0.45f), 0xFFFF2E4D.toInt(), a)
        }
    }

    /** 0..1: how far down into the dark a height is. */
    private fun depthAt(up: Float) = ((2f - up) / (ground * 0.7f + 2f)).coerceIn(0f, 1f)

    /** A face (its corners in [wc], its texture in [src]): its texture, darker
     * towards the depths, its windows lit to the music. */
    private fun face(c: Canvas, sh: BitmapShader, bright: Float, fog: Float, pulse: Float, top: Float) {
        tex.shader = sh
        tex.colorFilter = filter(bright, fog)
        quad(c, wc, src, tex)
        tex.colorFilter = null
        // The depths: a gradient down the face, in its own perspective.
        val va = (top - 2f) * PX
        val vb = (top + ground * 0.7f) * PX
        m2.set(m)
        m2.preTranslate(0f, va)
        m2.preScale(1f, vb - va)
        depthShade.setLocalMatrix(m2)
        shade.shader = depthShade
        shade.alpha = ((1f - fog) * 255f).toInt()
        c.drawPath(path, shade)
        shade.shader = null
        shade.alpha = 255
        // The windows, lit again on top: as bright as the music.
        if (pulse > 0.02f && fog < 0.85f) {
            sh.setLocalMatrix(m)
            add.shader = sh
            add.alpha = (pulse * (1f - fog) * 255f).toInt().coerceIn(0, 255)
            c.drawPath(path, add)
            add.shader = null
        }
    }

    private fun board(c: Canvas, b: Int, x: Float, z0: Float, top: Float, fog: Float, e: Float, beat: Float, glowK: Float) {
        val za = z0 + 0.4f
        val zb = za + 2.6f
        val ub = min(top - 1f, 7.4f)
        val ua = ub - 5.2f
        if (za < Z_NEAR * camD) return
        wc[0] = x; wc[1] = za; wc[2] = ub
        wc[3] = x; wc[4] = zb; wc[5] = ub
        wc[6] = x; wc[7] = zb; wc[8] = ua
        wc[9] = x; wc[10] = za; wc[11] = ua
        val bm = kit.boards[b]
        src[0] = 0f; src[1] = 0f; src[2] = bm.width.toFloat(); src[3] = 0f
        src[4] = bm.width.toFloat(); src[5] = bm.height.toFloat(); src[6] = 0f; src[7] = bm.height.toFloat()
        tex.shader = boardShaders[b]
        tex.colorFilter = filter(0.55f + 0.5f * e, fog)
        quad(c, wc, src, tex)
        tex.colorFilter = null
        val a = (0.15f + 0.45f * beat * glowK) * e * (1f - fog)
        if (a > 0.02f) {
            boardShaders[b].setLocalMatrix(m)
            add.shader = boardShaders[b]
            add.alpha = (a * 255f).toInt().coerceIn(0, 255)
            c.drawPath(path, add)
            add.shader = null
        }
    }

    private fun neonLine(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, col: Int, a: Float, kk: Float) {
        val wd = max(dens * 1.2f, unit * kk * 0.05f)
        line.color = col
        line.strokeWidth = wd * 7f; line.alpha = (a * 0.16f * 255f).toInt().coerceIn(0, 255)
        c.drawLine(x0, y0, x1, y1, line)
        line.strokeWidth = wd * 2.6f; line.alpha = (a * 0.45f * 255f).toInt().coerceIn(0, 255)
        c.drawLine(x0, y0, x1, y1, line)
        line.color = 0xFFFFFFFF.toInt()
        line.strokeWidth = wd; line.alpha = (a * 0.8f * 255f).toInt().coerceIn(0, 255)
        c.drawLine(x0, y0, x1, y1, line)
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, col: Int, a: Float) {
        if (a < 0.01f || r < 0.5f) return
        val g = glowShaders.getOrPut(col) {
            RadialGradient(0f, 0f, 1f, intArrayOf(0xFFFFFFFF.toInt(), col, col and 0x00FFFFFF), floatArrayOf(0f, 0.18f, 1f), Shader.TileMode.CLAMP)
        }
        m2.reset(); m2.setScale(r, r); m2.postTranslate(x, y)
        g.setLocalMatrix(m2)
        glowPaint.shader = g
        glowPaint.alpha = (a.coerceIn(0f, 1f) * 255f).toInt()
        c.drawCircle(x, y, r, glowPaint)
        glowPaint.shader = null
    }

    private fun traffic(c: Canvas, at: Float, e: Float) {
        for (i in 0 until carN) {
            val z = cD[i] - at
            if (z < 0.3f || z > 85f) continue
            val coming = cV[i] < 0f
            val f = fog(z)
            val a = (0.35f + 0.35f * e) * (1f - f * 0.8f)
            if (a < 0.03f) continue
            val col = if (coming) 0xFFEAF2FF.toInt() else 0xFFFF3355.toInt()
            val kk = k(z)
            val r = max(dens * 1.1f, unit * kk * 0.045f)
            for (j in 0 until 2) {
                p(cX[i] + (if (j == 0) -0.1f else 0.1f), z, cUp[i])
                glow(c, ox, oy, r * 3f, col, a)
            }
            p(cX[i], z, cUp[i])
            glow(c, ox, oy, r * 9f, col, a * 0.22f)
        }
    }

    private fun abs1(x: Float) = if (x < 0f) -x else x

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
                val col = if (i % 2 == 0) look.glow.toArgb() else look.accent.toArgb()
                val kk = k(z)
                val hw = 2.75f
                val topU = 3.3f
                p(-hw, z, topU); val lx = ox; val ty = oy
                p(hw, z, topU); val rx = ox
                p(-hw, z, -ground); val by = oy
                val gk = max(kk * 3f, 0.25f)
                neonLine(c, lx, by, lx, ty, col, a, gk)
                neonLine(c, rx, by, rx, ty, col, a, gk)
                neonLine(c, lx, ty, rx, ty, col, a, gk)
                // A second frame just inside, the gate's depth.
                p(-hw + 0.25f, z + 0.3f, topU - 0.25f); val ix = ox; val iy = oy
                p(hw - 0.25f, z + 0.3f, topU - 0.25f); val jx = ox
                neonLine(c, ix, iy, jx, iy, col, a * 0.5f, gk * 0.6f)
                // A chevron on the beam, pointing the way.
                p(-0.5f, z, topU); val c0x = ox
                p(0f, z, topU - 0.5f); val c1x = ox; val c1y = oy
                p(0.5f, z, topU); val c2x = ox
                neonLine(c, c0x, ty, c1x, c1y, col, a, gk * 0.8f)
                neonLine(c, c1x, c1y, c2x, ty, col, a, gk * 0.8f)
                glow(c, (lx + rx) / 2f, ty, (rx - lx) * 0.4f, col, a * 0.3f)
                glow(c, lx, ty, (rx - lx) * 0.12f, col, a * 0.5f)
                glow(c, rx, ty, (rx - lx) * 0.12f, col, a * 0.5f)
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
        /** Farthest a tower is drawn, tile widths. */
        const val Z_FAR = 90f
        /** The facades' pixels per world unit: a floor is 64 px, so 0.4 of a column. */
        const val PX = 160f
    }
}
