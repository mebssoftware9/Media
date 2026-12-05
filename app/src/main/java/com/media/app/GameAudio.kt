package com.media.app

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs
import kotlin.math.max

// ============================================================================
//  GAME AUDIO - the song, and the clock every note is judged against
//
//  The player's position is what you hear; it moves in steps and lags at
//  the start. The game's clock runs on the frame clock between readings and
//  is pulled gently towards the player's position, so notes glide and never
//  jump, and a press's own event time maps to a song time exactly.
//
//  Before the music starts the clock runs alone from below zero: a lead-in,
//  so the first notes have room to fall.
//
//  Times here are the uptime clock in ms (a frame's and a touch's time base).
// ============================================================================

class GameAudio(context: Context) {
    enum class State { IDLE, LEAD_IN, PLAYING, PAUSED }

    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_GAME).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            /* handleAudioFocus = */ true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    var state = State.IDLE
        private set
    private var anchorUp = 0L
    private var anchorSong = 0.0
    private var startedUp = 0L

    /** The music stopped on its own (a call, headphones out): the game should pause. */
    var interrupted = false
        private set

    val ended: Boolean get() = player.playbackState == Player.STATE_ENDED
    val ready: Boolean get() = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_ENDED

    fun load(uri: Uri) {
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
    }

    /** Start at [fromMs] of the song; below zero is a lead-in before the music. */
    fun start(fromMs: Double, now: Long) {
        interrupted = false
        anchorSong = fromMs
        anchorUp = now
        volume = 1f
        player.volume = 1f
        if (fromMs < 0) {
            player.seekTo(0)
            state = State.LEAD_IN
        } else {
            player.seekTo(fromMs.toLong())
            player.play()
            startedUp = now
            state = State.PLAYING
        }
    }

    /** Once a frame: the lead-in hands over to the music, and the clock follows the player. */
    fun frame(now: Long) {
        when (state) {
            State.LEAD_IN -> {
                val song = anchorSong + (now - anchorUp)
                if (song >= 0.0) {
                    anchorSong = song
                    anchorUp = now
                    player.play()
                    startedUp = now
                    state = State.PLAYING
                }
            }
            State.PLAYING -> {
                val predicted = anchorSong + (now - anchorUp)
                if (!player.isPlaying) {
                    if (ended) return
                    // Still starting: keep running on the frame clock.
                    if (now - startedUp < 1500) { anchorSong = predicted; anchorUp = now; return }
                    interrupted = true
                    pause()
                    return
                }
                val reported = player.currentPosition.toDouble()
                val err = reported - predicted
                var next = if (abs(err) > 250.0) reported else predicted + err * 0.1
                // Never backwards: a press must never land before one already judged.
                next = max(next, anchorSong)
                anchorSong = next
                anchorUp = now
            }
            else -> {}
        }
    }

    /** The song time at uptime [t], in ms. */
    fun songMsAt(t: Long): Double = when (state) {
        State.LEAD_IN, State.PLAYING -> anchorSong + (t - anchorUp)
        else -> anchorSong
    }

    fun pause() {
        if (state == State.PLAYING) player.pause()
        if (state == State.PLAYING || state == State.LEAD_IN) state = State.PAUSED
    }

    fun resume(now: Long) {
        if (state != State.PAUSED) return
        interrupted = false
        anchorUp = now
        if (anchorSong < 0) {
            state = State.LEAD_IN
        } else {
            player.play()
            startedUp = now
            state = State.PLAYING
        }
    }

    private var volume = 1f

    /** Called every frame; the player only hears about real changes. */
    fun setVolume(v: Float) {
        val c = v.coerceIn(0f, 1f)
        if (c == volume || (abs(c - volume) < 0.004f && c != 0f && c != 1f)) return
        volume = c
        player.volume = c
    }

    fun release() {
        state = State.IDLE
        player.release()
    }
}
