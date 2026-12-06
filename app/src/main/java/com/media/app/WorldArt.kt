package com.media.app

import android.content.Context
import android.graphics.BitmapFactory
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
 */
class WorldArt(val sky: ImageBitmap, val far: ImageBitmap, val sides: ImageBitmap, val clouds: ImageBitmap) {
    companion object {
        const val REF_W = 1080f
        const val REF_H = 2400f
        const val HORIZON = 780f
        const val SKY_TOP = 0f
        const val FAR_TOP = 380f
        const val SIDES_TOP = 180f
        const val CLOUDS_TOP = 860f

        /** The world's layers, or null if they cannot be read: the board then paints a plain sky. */
        fun load(context: Context, world: World): WorldArt? = try {
            fun img(name: String): ImageBitmap = context.assets.open("worlds/${world.id}/$name.webp").use {
                BitmapFactory.decodeStream(it) ?: throw IOException("worlds/${world.id}/$name.webp did not decode")
            }.asImageBitmap()
            WorldArt(img("sky"), img("far"), img("sides"), img("clouds"))
        } catch (e: Exception) {
            Log.w("Hopsody", "no painted layers for ${world.id}", e)
            null
        }
    }
}
