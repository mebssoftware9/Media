package com.media.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

// ============================================================================
//  COVERS - each song's picture, and the world it belongs to
//
//  The cover picks the world (LivingWorld.kt reads its hue, colour and
//  light) and gives it its colours, exactly as Via's Now Playing did. A song
//  with no picture gets one made from its title; Via's Originals are
//  painted here.
// ============================================================================

/** A song's picture and its world. */
class Look(val image: ImageBitmap, val kind: WorldKind, val palette: WorldPalette)

object Covers {
    private val thumbs = LruCache<String, ImageBitmap>(120)
    private val looks = LruCache<String, Look>(6)

    fun cachedThumb(song: Song): ImageBitmap? = thumbs.get(song.key)

    /** A small picture for lists. */
    suspend fun thumb(context: Context, song: Song): ImageBitmap = thumbs.get(song.key) ?: withContext(Dispatchers.IO) {
        val bmp = bitmap(context, song, 160)
        bmp.asImageBitmap().also { thumbs.put(song.key, it) }
    }

    /** The full picture, its world and the world's colours. */
    suspend fun look(context: Context, song: Song): Look = looks.get(song.key) ?: withContext(Dispatchers.IO) {
        val bmp = bitmap(context, song, 512)
        val small = Bitmap.createScaledBitmap(bmp, 24, 24, true)
        val px = IntArray(24 * 24)
        small.getPixels(px, 0, 24, 0, 0, 24, 24)
        val kind = song.original?.world ?: chooseWorld(readCover(px))
        val p = Palette.from(bmp).maximumColorCount(12).generate()
        val accent = (p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.dominantSwatch)?.rgb?.let(::lift)
        val glow = (p.lightVibrantSwatch ?: p.mutedSwatch)?.rgb?.let(::lift)
        val tones = listOfNotNull(p.vibrantSwatch, p.darkVibrantSwatch, p.mutedSwatch, p.lightMutedSwatch, p.dominantSwatch)
            .map { lift(it.rgb) }.toIntArray()
        Look(bmp.asImageBitmap(), kind, worldPalette(kind, accent, glow, tones)).also { looks.put(song.key, it) }
    }

    /** Lights on black must be seen: a dark colour is lifted towards white. */
    private fun lift(argb: Int): Int {
        val r = (argb shr 16) and 0xff
        val g = (argb shr 8) and 0xff
        val b = argb and 0xff
        val l = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
        return if (l >= 0.42f) argb or (0xff shl 24) else mixArgb(argb or (0xff shl 24), -1, (0.42f - l) / 0.9f + 0.12f)
    }

    /** A picture whose pixels can be read: the world and its colours come from them. */
    private fun bitmap(context: Context, song: Song, px: Int): Bitmap {
        val b = decoded(context, song, px)
        return if (Build.VERSION.SDK_INT >= 26 && b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
    }

    private fun decoded(context: Context, song: Song, px: Int): Bitmap {
        song.original?.let { return paintOriginal(it, px) }
        val uri = song.uri ?: return paintBlank(song.title, px)
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching { return context.contentResolver.loadThumbnail(uri, Size(px, px), null) }
        }
        runCatching {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                val bytes = r.embeddedPicture
                if (bytes != null) {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    var s = 1
                    while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2
                    val d = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
                    if (d != null) return d
                }
            } finally {
                r.release()
            }
        }
        return paintBlank(song.title, px)
    }

    /** No picture: two colours from the title, and its first letter. */
    private fun paintBlank(title: String, px: Int): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val h = ((title.hashCode() % 360) + 360) % 360
        val a = android.graphics.Color.HSVToColor(floatArrayOf(h.toFloat(), 0.62f, 0.42f))
        val b = android.graphics.Color.HSVToColor(floatArrayOf(((h + 50) % 360).toFloat(), 0.7f, 0.16f))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, px.toFloat(), px.toFloat(), a, b, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, px.toFloat(), px.toFloat(), p)
        p.shader = null
        p.color = 0xD9FFFFFF.toInt()
        p.textSize = px * 0.42f
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textAlign = Paint.Align.CENTER
        val letter = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "♪"
        c.drawText(letter, px / 2f, px / 2f - (p.descent() + p.ascent()) / 2f, p)
        return bmp
    }

    fun paintOriginal(o: OriginalSong, px: Int): Bitmap {
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(px / 256f, px / 256f)
        when (o) {
            OriginalSong.FIRST_LIGHT -> firstLight(c)
            OriginalSong.NIGHT_DRIVE -> nightDrive(c)
            OriginalSong.EMBER_RUN -> emberRun(c)
        }
        return bmp
    }

    private fun sky(c: Canvas, top: Int, bottom: Int) {
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, 0f, 256f, top, bottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 256f, 256f, p)
    }

    /** A violet planet with a teal ring over dark hills: the cosmos. */
    private fun firstLight(c: Canvas) {
        sky(c, 0xFF140932.toInt(), 0xFF3D1A7C.toInt())
        val r = java.util.Random(42)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 70) {
            p.color = android.graphics.Color.argb((50 + r.nextInt(150)), 255, 255, 255)
            val x = r.nextFloat() * 256f; val y = r.nextFloat() * 180f
            c.drawRect(x, y, x + 1.6f, y + 1.6f, p)
        }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f }
        c.save(); c.translate(150f, 116f); c.rotate(-20f)
        ring.color = 0x8C5FE8D6.toInt()
        c.drawArc(RectF(-116f, -24f, 116f, 24f), 180f, 180f, false, ring)
        c.restore()
        p.shader = RadialGradient(126f, 96f, 80f, intArrayOf(0xFFD2C2FF.toInt(), 0xFF8A63F0.toInt(), 0xFF2A1466.toInt()), floatArrayOf(0.05f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(150f, 116f, 74f, p)
        p.shader = null
        c.save(); c.translate(150f, 116f); c.rotate(-20f)
        ring.color = 0xFF5FE8D6.toInt()
        c.drawArc(RectF(-116f, -24f, 116f, 24f), 0f, 180f, false, ring)
        c.restore()
        p.color = 0xFF0C0520.toInt()
        val hills = Path()
        hills.moveTo(0f, 256f)
        var x = 0f
        while (x <= 256f) { hills.lineTo(x, 214f - sin(x / 40f) * 10f - sin(x / 13f) * 4f); x += 8f }
        hills.lineTo(256f, 256f); hills.close()
        c.drawPath(hills, p)
    }

    /** A city at night in the rain, a road running into it. */
    private fun nightDrive(c: Canvas) {
        sky(c, 0xFF050816.toInt(), 0xFF16244F.toInt())
        val r = java.util.Random(7)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Skyline, windows lit warm.
        var x = 0f
        while (x < 256f) {
            val w = 18f + r.nextFloat() * 26f
            val top = 92f + r.nextFloat() * 70f
            p.color = 0xFF0A0F24.toInt()
            c.drawRect(x, top, x + w - 2f, 200f, p)
            p.color = 0xFFFFC46B.toInt()
            var wy = top + 6f
            while (wy < 192f) {
                var wx = x + 4f
                while (wx < x + w - 6f) {
                    if (r.nextFloat() < 0.33f) { p.alpha = 120 + r.nextInt(135); c.drawRect(wx, wy, wx + 3f, wy + 4f, p) }
                    wx += 7f
                }
                wy += 9f
            }
            p.alpha = 255
            x += w
        }
        // The road, in perspective, with tail lights.
        p.color = 0xFF070A16.toInt()
        val road = Path().apply { moveTo(0f, 256f); lineTo(112f, 200f); lineTo(144f, 200f); lineTo(256f, 256f); close() }
        c.drawRect(0f, 200f, 256f, 256f, p)
        p.color = 0xFF111832.toInt()
        c.drawPath(road, p)
        p.color = 0xFFCFE0FF.toInt()
        for (i in 0 until 5) {
            val t = i / 5f
            val y0 = 200f + 56f * t * t
            val y1 = 200f + 56f * (t + 0.1f) * (t + 0.1f)
            p.strokeWidth = 1f + 3f * t
            c.drawLine(128f, y0, 128f, y1, p)
        }
        p.color = 0xFFFF3B3B.toInt()
        c.drawCircle(118f, 222f, 3f, p); c.drawCircle(138f, 222f, 3f, p)
        // Rain.
        p.color = 0x66CFE0FF
        p.strokeWidth = 1.2f
        for (i in 0 until 90) {
            val rx = r.nextFloat() * 280f - 12f
            val ry = r.nextFloat() * 256f
            c.drawLine(rx, ry, rx - 4f, ry + 12f, p)
        }
    }

    /** A low sun in stripes, embers rising, a mountain in front. */
    private fun emberRun(c: Canvas) {
        sky(c, 0xFF1A0303.toInt(), 0xFFB8350F.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 60f, 0f, 190f, 0xFFFFE08A.toInt(), 0xFFFF5A1F.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(128f, 140f, 74f, p)
        p.shader = null
        p.color = 0xFF3A0A05.toInt()
        var y = 122f
        var h = 2f
        while (y < 214f) { c.drawRect(40f, y, 216f, y + h, p); y += 11f; h += 1.6f }
        val r = java.util.Random(11)
        for (i in 0 until 60) {
            val ex = r.nextFloat() * 256f
            val ey = r.nextFloat() * 200f
            p.color = android.graphics.Color.argb(90 + r.nextInt(160), 255, 170 + r.nextInt(70), 80)
            c.drawCircle(ex, ey, 0.8f + r.nextFloat() * 1.8f, p)
        }
        p.color = 0xFF120302.toInt()
        val m = Path()
        m.moveTo(0f, 256f); m.lineTo(0f, 200f)
        var x = 0f
        while (x <= 256f) { m.lineTo(x, 196f - 30f * sin((x / 256f * 2.2f * PI).toFloat()).coerceAtLeast(0f) - 8f * sin(x / 9f)); x += 6f }
        m.lineTo(256f, 256f); m.close()
        c.drawPath(m, p)
    }
}
