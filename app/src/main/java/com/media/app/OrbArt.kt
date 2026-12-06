package com.media.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin

// ============================================================================
//  THE ORBS - every orb the player can hop with, drawn in code
//
//  One function draws each: on the board (squashed as it lands), on the
//  home screen's path and in the collection. Each is drawn as a circle of
//  radius R and squashed to rx x ry. Midnight takes the world's own lights
//  for its rim; the others keep their colours in every world.
// ============================================================================

object OrbArt {
    private val clip = Path()
    private val line = Path()

    /** The colour of the streak behind [skin]: the world's accent for Midnight. */
    fun trail(skin: OrbSkin, accent: Color, glow: Color): Color = when (skin) {
        OrbSkin.MIDNIGHT -> accent
        OrbSkin.SATURN -> Color(0xFFFDBA74)
        OrbSkin.FROST -> Color(0xFFA5F3FC)
        OrbSkin.MAGMA -> Color(0xFFFF7A1A)
        OrbSkin.GALAXY -> Color(0xFFE879F9)
        OrbSkin.DISCO -> Color(0xFFFFFFFF)
        OrbSkin.PULSE -> glow
        OrbSkin.GOLD -> Color(0xFFFFD36B)
    }

    /**
     * [skin] centred at ([cx], [cy]), [rx] x [ry], at [alpha]. [t] is seconds
     * for its own motion, [beat] the beat's pulse (0..1); [rim] and [glow]
     * are the world's lights.
     */
    fun draw(ds: DrawScope, skin: OrbSkin, cx: Float, cy: Float, rx: Float, ry: Float, alpha: Float, t: Float, beat: Float, rim: Color, glow: Color) {
        if (alpha <= 0.01f || rx <= 0f || ry <= 0f) return
        val r = (rx + ry) / 2f
        val c = Offset(cx, cy)
        ds.withTransform({ scale(rx / r, ry / r, c) }) {
            clip.reset()
            clip.addOval(Rect(c, r))
            when (skin) {
                OrbSkin.MIDNIGHT -> midnight(this, c, r, alpha, rim, glow)
                OrbSkin.SATURN -> saturn(this, c, r, alpha, t)
                OrbSkin.FROST -> frost(this, c, r, alpha, t, beat)
                OrbSkin.MAGMA -> magma(this, c, r, alpha, beat)
                OrbSkin.GALAXY -> galaxy(this, c, r, alpha, t)
                OrbSkin.DISCO -> disco(this, c, r, alpha, t, glow)
                OrbSkin.PULSE -> pulse(this, c, r, alpha, beat, rim, glow)
                OrbSkin.GOLD -> gold(this, c, r, alpha, t)
            }
        }
    }

    /** The light on its glass: a soft highlight up left, a glint down right. */
    private fun shine(ds: DrawScope, c: Offset, r: Float, a: Float, k: Float = 1f) = with(ds) {
        drawOval(Color.White.copy(alpha = 0.85f * k * a), Offset(c.x - r * 0.6f, c.y - r * 0.7f), Size(r * 0.55f, r * 0.34f))
        drawCircle(Color.White.copy(alpha = 0.7f * k * a), r * 0.07f, Offset(c.x + r * 0.35f, c.y + r * 0.4f))
    }

    private fun body(ds: DrawScope, c: Offset, r: Float, a: Float, vararg cols: Long) = with(ds) {
        drawCircle(Brush.radialGradient(cols.map { Color(it) }, Offset(c.x - r * 0.3f, c.y - r * 0.35f), r * 1.45f), r, c, alpha = a)
    }

    private fun midnight(ds: DrawScope, c: Offset, r: Float, a: Float, rim: Color, glow: Color) = with(ds) {
        body(this, c, r, a, 0xFF4A3C99, 0xFF1A1048, 0xFF07051A)
        drawCircle(Brush.sweepGradient(listOf(rim, glow, Color.White, rim), c), r, c, alpha = a, style = Stroke(r * 0.14f))
        shine(this, c, r, a)
    }

    private fun saturn(ds: DrawScope, c: Offset, r: Float, a: Float, t: Float) = with(ds) {
        val ring = Brush.horizontalGradient(listOf(Color(0xFFFFF1C1), Color(0xFFF0ABFC), Color(0xFFFFF1C1)), c.x - r * 1.9f, c.x + r * 1.9f)
        val tilt = -16f + 3f * sin(t * 0.7f)
        // The ring's far half, behind the planet.
        rotate(tilt, c) { drawArc(ring, 180f, 180f, false, Offset(c.x - r * 1.85f, c.y - r * 0.48f), Size(r * 3.7f, r * 0.96f), alpha = 0.8f * a, style = Stroke(r * 0.16f)) }
        body(this, c, r, a, 0xFFFFE0A3, 0xFFF59E0B, 0xFFB45309, 0xFF3B1A0A)
        clipPath(clip) {
            for (i in -3..3) {
                val y = c.y + i * r * 0.28f + r * 0.06f * sin(t + i)
                drawRect(Color(if (i % 2 == 0) 0xFF7C2D12 else 0xFFFDE68A).copy(alpha = 0.22f * a), Offset(c.x - r, y), Size(r * 2f, r * 0.11f))
            }
        }
        shine(this, c, r, a, 0.8f)
        // Its near half, across the front.
        rotate(tilt, c) { drawArc(ring, 0f, 180f, false, Offset(c.x - r * 1.85f, c.y - r * 0.48f), Size(r * 3.7f, r * 0.96f), alpha = 0.95f * a, style = Stroke(r * 0.16f)) }
    }

    private fun frost(ds: DrawScope, c: Offset, r: Float, a: Float, t: Float, beat: Float) = with(ds) {
        body(this, c, r, a, 0xFFF0FFFF, 0xFF7FE6F5, 0xFF0E7490, 0xFF082F49)
        clipPath(clip) {
            // Facets: an inner hexagon, each corner cut out to the rim.
            val spin = t * 0.25f
            for (i in 0 until 6) {
                val ang = spin + i * PI.toFloat() / 3f
                val p = Offset(c.x + cos(ang) * r * 0.5f, c.y + sin(ang) * r * 0.5f)
                val q = Offset(c.x + cos(ang + 0.52f) * r * 1.05f, c.y + sin(ang + 0.52f) * r * 1.05f)
                val n = Offset(c.x + cos(ang + PI.toFloat() / 3f) * r * 0.5f, c.y + sin(ang + PI.toFloat() / 3f) * r * 0.5f)
                drawLine(Color.White.copy(alpha = 0.45f * a), p, n, r * 0.05f)
                drawLine(Color.White.copy(alpha = 0.3f * a), p, q, r * 0.04f)
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f + 0.35f * beat), Color.Transparent), c, r * 0.6f), r * 0.6f, c, alpha = a)
        }
        drawCircle(Color(0xFFE0FFFF).copy(alpha = 0.8f * a), r, c, style = Stroke(r * 0.08f))
        shine(this, c, r, a)
    }

    // Cracks in the rock, in the unit circle: each a polyline.
    private val cracks = arrayOf(
        floatArrayOf(-0.75f, -0.2f, -0.35f, -0.05f, -0.1f, -0.3f, 0.25f, -0.15f, 0.6f, -0.45f),
        floatArrayOf(-0.1f, -0.3f, -0.05f, 0.15f, 0.3f, 0.35f, 0.5f, 0.7f),
        floatArrayOf(-0.35f, -0.05f, -0.55f, 0.4f, -0.3f, 0.75f),
        floatArrayOf(0.25f, -0.15f, 0.72f, 0.12f),
        floatArrayOf(-0.05f, 0.15f, -0.3f, 0.35f)
    )

    private fun magma(ds: DrawScope, c: Offset, r: Float, a: Float, beat: Float) = with(ds) {
        body(this, c, r, a, 0xFF5A1A0A, 0xFF2A0A05, 0xFF0D0302)
        val heat = 0.6f + 0.4f * beat
        clipPath(clip) {
            for (k in cracks) {
                line.reset()
                line.moveTo(c.x + k[0] * r, c.y + k[1] * r)
                var i = 2
                while (i < k.size) { line.lineTo(c.x + k[i] * r, c.y + k[i + 1] * r); i += 2 }
                drawPath(line, Color(0xFFFF4500).copy(alpha = 0.35f * heat * a), style = Stroke(r * 0.24f, cap = StrokeCap.Round))
                drawPath(line, Color(0xFFFF7A1A).copy(alpha = heat * a), style = Stroke(r * 0.09f, cap = StrokeCap.Round))
                drawPath(line, Color(0xFFFFE08A).copy(alpha = heat * a), style = Stroke(r * 0.035f, cap = StrokeCap.Round))
            }
        }
        drawCircle(Color(0xFFFF5A1F).copy(alpha = 0.55f * a), r, c, style = Stroke(r * 0.06f))
        shine(this, c, r, a, 0.45f)
    }

    private fun galaxy(ds: DrawScope, c: Offset, r: Float, a: Float, t: Float) = with(ds) {
        body(this, c, r, a, 0xFF3B1D8F, 0xFF1E0B4A, 0xFF07031A)
        clipPath(clip) {
            rotate(t * 40f, c) {
                drawCircle(Brush.sweepGradient(listOf(Color(0xFFE879F9), Color.Transparent, Color(0xFF22D3EE), Color.Transparent, Color(0xFFE879F9)), c), r, c, alpha = 0.4f * a)
            }
            // Two arms of stars, winding out from the core.
            for (arm in 0..1) for (k in 0 until 22) {
                val ang = k * 0.34f + t * 0.8f + arm * PI.toFloat()
                val d = r * 0.1f * exp(k * 0.105f)
                if (d > r) continue
                val tw = 0.55f + 0.45f * sin(t * 4f + k * 1.7f + arm)
                val col = if (k % 3 == 0) Color(0xFF9EF2FF) else if (k % 3 == 1) Color(0xFFFFB8F0) else Color.White
                drawCircle(col.copy(alpha = tw * a), r * (0.03f + 0.025f * ((k * 7 + arm) % 3)), Offset(c.x + cos(ang) * d, c.y + sin(ang) * d))
            }
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), Color(0xFFF0ABFC).copy(alpha = 0.5f), Color.Transparent), c, r * 0.35f), r * 0.35f, c, alpha = a)
        }
        drawCircle(Color(0xFFC084FC).copy(alpha = 0.7f * a), r, c, style = Stroke(r * 0.06f))
        shine(this, c, r, a, 0.7f)
    }

    private val mirror = arrayOf(Color.White, Color(0xFFE4E4F0), Color(0xFF9EF2FF), Color(0xFFFFB8F0), Color(0xFFC9B3FF), Color.White)

    private fun disco(ds: DrawScope, c: Offset, r: Float, a: Float, t: Float, glow: Color) = with(ds) {
        // Dark grout between the mirrors; each mirror catching a light of its own as the ball turns.
        body(this, c, r, a, 0xFF52525B, 0xFF27272A, 0xFF09090B)
        clipPath(clip) {
            val rows = 11
            val cols = 14
            val tick = floor(t * 6f).toInt()
            for (j in 0 until rows) {
                val phi = (j - (rows - 1) / 2f) * (PI.toFloat() / (rows + 1))
                val y = c.y + sin(phi) * r
                val h = r * (PI.toFloat() / (rows + 1)) * cos(phi) * 0.84f
                for (k in 0 until cols) {
                    val th = k * 2f * PI.toFloat() / cols + t * 0.6f
                    val front = cos(th)
                    if (front <= 0.05f) continue
                    val x = c.x + sin(th) * cos(phi) * r
                    val w = r * (2f * PI.toFloat() / cols) * cos(phi) * front * 0.84f
                    val hash = (((j * 73 + k * 151 + tick * 37) * 2654435761L) ushr 9).toInt() and 255
                    // Lit from up left: brighter there, darker round the edge.
                    val lit = (0.75f + 0.5f * (-(x - c.x) / r * 0.5f - (y - c.y) / r * 0.6f)).coerceIn(0.25f, 1.2f) * (0.5f + 0.5f * front)
                    val b = (lit * (0.7f + 0.5f * hash / 255f)).coerceIn(0f, 1f)
                    val col = lerp(Color(0xFF4A4A5C), mirror[hash % mirror.size], b)
                    drawRect(lerp(col, glow, 0.1f).copy(alpha = a), Offset(x - w / 2f, y - h / 2f), Size(w, h))
                    if (hash > 244) {
                        drawCircle(Color.White.copy(alpha = 0.5f * a), r * 0.09f, Offset(x, y))
                        drawLine(Color.White.copy(alpha = a), Offset(x - r * 0.2f, y), Offset(x + r * 0.2f, y), r * 0.03f)
                        drawLine(Color.White.copy(alpha = a), Offset(x, y - r * 0.2f), Offset(x, y + r * 0.2f), r * 0.03f)
                    }
                }
            }
        }
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent), Offset(c.x - r * 0.4f, c.y - r * 0.45f), r * 0.6f), r, c, alpha = a)
        drawCircle(Color.White.copy(alpha = 0.6f * a), r, c, style = Stroke(r * 0.04f))
    }

    private fun pulse(ds: DrawScope, c: Offset, r: Float, a: Float, beat: Float, rim: Color, glow: Color) = with(ds) {
        body(this, c, r, a, 0xFF3F3F46, 0xFF18181B, 0xFF09090B)
        // The surround, then the cone, pushed out on the beat; the dust cap lit.
        drawCircle(Brush.sweepGradient(listOf(Color(0xFF52525B), Color(0xFF18181B), Color(0xFF52525B), Color(0xFF27272A), Color(0xFF52525B)), c), r * 0.86f, c, alpha = a, style = Stroke(r * 0.14f))
        val cone = r * 0.72f * (1f + 0.08f * beat)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF52525B), Color(0xFF18181B)), c, cone), cone, c, alpha = a)
        for (k in 1..2) drawCircle(Color(0xFF71717A).copy(alpha = 0.6f * a), cone * (0.45f + 0.22f * k), c, style = Stroke(r * 0.025f))
        val cap = r * 0.26f * (1f + 0.15f * beat)
        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.7f * beat + 0.2f), Color.Transparent), c, cap * 2.4f), cap * 2.4f, c, alpha = a)
        drawCircle(Brush.radialGradient(listOf(Color.White, glow, rim), c, cap), cap, c, alpha = a)
        drawCircle(Color(0xFF71717A).copy(alpha = a), r, c, style = Stroke(r * 0.05f))
        shine(this, c, r, a, 0.5f)
    }

    private fun gold(ds: DrawScope, c: Offset, r: Float, a: Float, t: Float) = with(ds) {
        body(this, c, r, a, 0xFFFFF3B0, 0xFFF5C542, 0xFFB8860B, 0xFF5C3D00)
        clipPath(clip) {
            var d = r * 0.36f
            while (d < r * 0.97f) {
                drawCircle(Color(0xFF7A5200).copy(alpha = 0.35f * a), d, c, style = Stroke(r * 0.022f))
                d += r * 0.075f
            }
            rotate(t * 60f, c) {
                for (s in 0..1) drawArc(Color.White.copy(alpha = 0.28f * a), s * 180f - 15f, 30f, true, Offset(c.x - r, c.y - r), Size(r * 2f, r * 2f))
            }
        }
        drawCircle(Brush.radialGradient(listOf(Color(0xFFB91C1C), Color(0xFF450A0A)), c, r * 0.3f), r * 0.3f, c, alpha = a)
        drawCircle(Color(0xFFFDE68A).copy(alpha = 0.8f * a), r * 0.2f, c, style = Stroke(r * 0.02f))
        drawCircle(Color.Black.copy(alpha = a), r * 0.05f, c)
        drawCircle(Color(0xFFFFE08A).copy(alpha = 0.9f * a), r, c, style = Stroke(r * 0.06f))
        shine(this, c, r, a, 0.6f)
    }
}
