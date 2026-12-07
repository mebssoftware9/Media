package com.media.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.IOException

/**
 * A world's painted layers (tools/make_worlds.py writes them to
 * assets/worlds/<id>/), each placed on a reference screen of 1080 x 2400 with
 * the horizon at y = 780: the sky, what stands on the horizon, the floating
 * islands at the sides, the sea of clouds below. The board draws them in
 * that order, things that move between them.
 *
 * They are painted at 4/3 of the reference (1440 wide) so a QHD screen
 * shows them sharp; [load] decodes them straight to the size this screen
 * draws them at, so a 1080p phone holds no more than it shows. Whatever
 * size they come in, they are placed by the reference: [refScale].
 */
class WorldArt(
    val sky: ImageBitmap,
    val far: ImageBitmap,
    val sides: ImageBitmap,
    val clouds: ImageBitmap,
    /** Its city kit, if it is a world built in 3D round the path (City.kt). */
    val city: CityKit? = null
) {
    companion object {
        const val REF_W = 1080f
        const val REF_H = 2400f
        const val HORIZON = 780f
        const val SKY_TOP = 0f
        const val FAR_TOP = 380f
        const val SIDES_TOP = 180f
        const val CLOUDS_TOP = 860f

        private val postcards = HashMap<World, ImageBitmap>()

        /** The world's postcard, if it has been made: see [postcard]. */
        fun cachedPostcard(world: World): ImageBitmap? = synchronized(postcards) { postcards[world] }

        /**
         * The whole world in one picture at half the reference size, for the
         * menus: its layers stacked as the board stacks them. Made once
         * (off the main thread: [warm]) and kept.
         */
        fun postcard(context: Context, world: World): ImageBitmap? {
            cachedPostcard(world)?.let { return it }
            return try {
                val s = 0.5f
                val out = Bitmap.createBitmap((REF_W * s).toInt(), (REF_H * s).toInt(), Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                c.drawColor(world.deep)
                val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }  // the menus' picture: a quarter of the pixels is plenty
                for ((name, top) in listOf("sky" to SKY_TOP, "far" to FAR_TOP, "clouds" to CLOUDS_TOP, "sides" to SIDES_TOP)) {
                    val b = context.assets.open("worlds/${world.id}/$name.webp").use { BitmapFactory.decodeStream(it, null, opts) }
                        ?: throw IOException("worlds/${world.id}/$name.webp did not decode")
                    c.drawBitmap(b, null, RectF(0f, top * s, REF_W * s, top * s + b.height * (REF_W * s / b.width)), paint)
                    b.recycle()
                }
                out.asImageBitmap().also { synchronized(postcards) { postcards[world] = it } }
            } catch (e: Exception) {
                Log.w("Hopsody", "no postcard for ${world.id}", e)
                null
            }
        }

        /** Makes every world's postcard: at start, off the main thread, so the menus have them. */
        fun warm(context: Context) {
            for (w in World.entries) postcard(context, w)
        }

        /** Reference pixels per pixel of [img]: how much to scale it to place it on the reference screen. */
        fun refScale(img: ImageBitmap): Float = REF_W / img.width

        /**
         * The width the board draws a layer at on this screen (the painting
         * covers the screen with a little over, as Board.layout has it).
         */
        private fun drawnWidth(context: Context): Int {
            val m = context.resources.displayMetrics
            val w = minOf(m.widthPixels, m.heightPixels).toFloat()
            val h = maxOf(m.widthPixels, m.heightPixels).toFloat()
            return (maxOf(w / REF_W, h / REF_H) * 1.06f * 1.02f * REF_W).toInt()
        }

        /** The world's layers, or null if they cannot be read: the board then paints a plain sky. */
        fun load(context: Context, world: World): WorldArt? = try {
            val want = drawnWidth(context)
            fun img(name: String): ImageBitmap {
                val path = "worlds/${world.id}/$name.webp"
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.assets.open(path).use { BitmapFactory.decodeStream(it, null, bounds) }
                // Down to the drawn size when the screen is smaller than the painting; never up.
                val opts = BitmapFactory.Options()
                if (bounds.outWidth > want && want > 0) {
                    opts.inScaled = true
                    opts.inDensity = bounds.outWidth
                    opts.inTargetDensity = want
                }
                return context.assets.open(path).use {
                    BitmapFactory.decodeStream(it, null, opts) ?: throw IOException("$path did not decode")
                }.asImageBitmap()
            }
            WorldArt(img("sky"), img("far"), img("sides"), img("clouds"), CityKit.load(context, world))
        } catch (e: Exception) {
            Log.w("Hopsody", "no painted layers for ${world.id}", e)
            null
        }
    }
}
