package com.media.app

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min

// ============================================================================
//  MENU MUSIC - the last level's song, under the menus
//
//  Home, the campaign, the hub and the settings play the song of the level
//  played last (Level 01 to begin with), from its first groove, looping
//  with a fade where it turns round. A level's own screen plays that level.
//  It fades out for a run, pauses when the app leaves the screen, and never
//  talks over music the player is already listening to in another app.
// ============================================================================

/** A song and the stretch of it the menus loop. */
data class MenuTrack(val uri: String, val startMs: Long, val endMs: Long) {
    companion object {
        fun of(context: Context, level: CampaignLevel): MenuTrack? {
            val m = Levels.manifest(context, level) ?: return null
            val start = m.sections.firstOrNull { it.role == "groove" }?.startMs ?: 0f
            val end = if (m.finaleMs > start + 20_000f) m.finaleMs else m.durationMs - 1500f
            val uri = Levels.uri(context, level, m.audio.path) ?: return null
            return MenuTrack(uri.toString(), start.toLong(), end.toLong())
        }
    }
}

/** Loudest the menus play, of the player's music volume: under a level's own mix. */
private const val MENU_LEVEL = 0.7f
private const val FADE_IN_MS = 1600f
private const val FADE_OUT_MS = 500f
private const val TURN_MS = 1400L

@Composable
fun MenuMusic(track: MenuTrack?, volume: Float, delayMs: Long = 0L) {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context)
            // No audio focus: the menus' music must not stop someone's podcast.
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_GAME).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false)
            .build().also { it.volume = 0f }
    }
    val loaded = remember { arrayOfNulls<String>(1) }
    DisposableEffect(Unit) { onDispose { player.release() } }

    var foreground by remember { mutableStateOf(true) }
    // Someone's own music was already on when the game came to the screen:
    // the menus stay quiet until the next time it does. Asked only then, so
    // the game's own song winding down after a run never counts.
    var othersPlaying by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) foreground = false
            if (e == Lifecycle.Event.ON_START) {
                othersPlaying = !player.isPlaying && audio.isMusicActive
                foreground = true
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val level by rememberUpdatedState(volume * MENU_LEVEL)
    val want = track != null && volume > 0.001f && foreground && !othersPlaying

    LaunchedEffect(track, want) {
        if (!want || track == null) {
            fadeTo(player, 0f, FADE_OUT_MS)
            player.pause()
            return@LaunchedEffect
        }
        if (loaded[0] != track.uri) {
            if (player.isPlaying) { fadeTo(player, 0f, FADE_OUT_MS); player.pause() }
            player.setMediaItem(MediaItem.fromUri(Uri.parse(track.uri)))
            player.prepare()
            player.seekTo(track.startMs)
            player.volume = 0f
            loaded[0] = track.uri
        }
        if (!player.isPlaying) delay(delayMs)
        player.play()
        var last = System.nanoTime()
        while (true) {
            delay(40)
            val now = System.nanoTime()
            val dt = (now - last) / 1e6f
            last = now
            val pos = player.currentPosition
            if (pos >= track.endMs - TURN_MS || pos < track.startMs - 2000) {
                // Round the loop: out, back to the groove, in again.
                fadeTo(player, 0f, TURN_MS.toFloat() * 0.8f)
                player.seekTo(track.startMs)
                continue
            }
            val target = level
            val v = player.volume
            player.volume = if (v < target) min(target, v + dt / FADE_IN_MS) else max(target, v - dt / FADE_OUT_MS)
        }
    }
}

private suspend fun fadeTo(p: ExoPlayer, to: Float, ms: Float) {
    val from = p.volume
    if (from == to) return
    var t = 0f
    while (t < ms) {
        delay(30)
        t += 30f
        p.volume = from + (to - from) * min(1f, t / ms)
    }
    p.volume = to
}
