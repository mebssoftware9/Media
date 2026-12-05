package com.media.app

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.exp

// ============================================================================
//  The Living Worlds (LivingWorld.kt) drawn with Compose: behind the board,
//  the song's own world, as Via's Now Playing drew it. Every soft light is
//  one draw of a 64px sprite, tinted; a frame allocates almost nothing.
// ============================================================================

/** A soft white light, 64px, made once: every glow is this sprite, tinted. */
internal val lightSprite: ImageBitmap by lazy {
    val n = 64
    val px = IntArray(n * n)
    val c = (n - 1) / 2f
    for (y in 0 until n) for (x in 0 until n) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val d2 = dx * dx + dy * dy
        val a = if (d2 >= 1f) 0f else exp(-d2 * 3.2f) * (1f - d2)
        px[y * n + x] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or 0x00FFFFFF
    }
    Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Draws a world (and the board's lights) into a Compose DrawScope; [scope] is set each frame. */
internal class GamePainter : WorldPainter {
    lateinit var scope: DrawScope
    override var fade: Float = 1f
    /** Dark theme: lights add to the backdrop. Light theme: they lie over it. */
    var additive: Boolean = true
    private val tints = HashMap<Int, ColorFilter>()
    private val path = Path()

    private fun a(alpha: Float) = (alpha * fade).coerceIn(0f, 1f)

    private fun tint(argb: Int): ColorFilter {
        if (tints.size > 48) tints.clear()
        return tints.getOrPut(argb) { ColorFilter.tint(Color(argb), BlendMode.SrcIn) }
    }

    override fun glow(x: Float, y: Float, r: Float, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f || r < 0.5f) return
        val s = (r * 2f).toInt().coerceAtLeast(2)
        scope.drawImage(
            image = lightSprite,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(lightSprite.width, lightSprite.height),
            dstOffset = IntOffset((x - r).toInt(), (y - r).toInt()),
            dstSize = IntSize(s, s),
            alpha = al,
            colorFilter = tint(argb),
            blendMode = if (additive) BlendMode.Plus else BlendMode.SrcOver,
            filterQuality = FilterQuality.Low
        )
    }

    override fun dot(x: Float, y: Float, r: Float, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f) return
        scope.drawCircle(Color(argb), radius = r, center = Offset(x, y), alpha = al)
    }

    override fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f) return
        scope.drawLine(Color(argb), Offset(x0, y0), Offset(x1, y1), strokeWidth = width, cap = StrokeCap.Round, alpha = al)
    }

    override fun ring(x: Float, y: Float, r: Float, width: Float, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f) return
        scope.drawCircle(Color(argb), radius = r, center = Offset(x, y), alpha = al, style = Stroke(width))
    }

    override fun oval(x: Float, y: Float, rx: Float, ry: Float, width: Float, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f) return
        scope.drawOval(Color(argb), topLeft = Offset(x - rx, y - ry), size = Size(rx * 2f, ry * 2f), alpha = al, style = Stroke(width))
    }

    override fun rect(left: Float, top: Float, right: Float, bottom: Float, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f || right <= left || bottom <= top) return
        scope.drawRect(Color(argb), topLeft = Offset(left, top), size = Size(right - left, bottom - top), alpha = al)
    }

    override fun band(top: Float, bottom: Float, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f || bottom <= top) return
        val c = Color(argb)
        scope.drawRect(
            Brush.verticalGradient(
                0f to c.copy(alpha = 0f), 0.5f to c.copy(alpha = al), 1f to c.copy(alpha = 0f),
                startY = top, endY = bottom
            ),
            topLeft = Offset(0f, top), size = Size(scope.size.width, bottom - top)
        )
    }

    override fun quad(
        x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float,
        argb: Int, alphaTop: Float, alphaBottom: Float
    ) {
        val at = a(alphaTop)
        val ab = a(alphaBottom)
        if (at < 0.004f && ab < 0.004f) return
        val c = Color(argb)
        path.reset()
        path.moveTo(x0, y0); path.lineTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3); path.close()
        val top = minOf(y0, y1, y2, y3)
        val bottom = maxOf(y0, y1, y2, y3).coerceAtLeast(top + 1f)
        scope.drawPath(path, Brush.verticalGradient(listOf(c.copy(alpha = at), c.copy(alpha = ab)), startY = top, endY = bottom))
    }

    override fun ribbon(n: Int, xs: FloatArray, tops: FloatArray, bottoms: FloatArray, argb: Int, alpha: Float) {
        val al = a(alpha)
        if (al < 0.004f || n < 2) return
        val c = Color(argb)
        path.reset()
        path.moveTo(xs[0], tops[0])
        var minTop = tops[0]
        var maxBottom = bottoms[0]
        for (i in 1 until n) {
            path.lineTo(xs[i], tops[i])
            if (tops[i] < minTop) minTop = tops[i]
        }
        for (i in n - 1 downTo 0) {
            path.lineTo(xs[i], bottoms[i])
            if (bottoms[i] > maxBottom) maxBottom = bottoms[i]
        }
        path.close()
        scope.drawPath(
            path,
            Brush.verticalGradient(
                0f to c.copy(alpha = 0f), 0.7f to c.copy(alpha = al), 1f to c.copy(alpha = al * 0.55f),
                startY = minTop, endY = maxBottom.coerceAtLeast(minTop + 1f)
            ),
            blendMode = if (additive) BlendMode.Plus else BlendMode.SrcOver
        )
    }
}

