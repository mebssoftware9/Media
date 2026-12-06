package com.media.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock

// ============================================================================
//  SOUND EFFECTS - the game's own sounds, over the music
//
//  Short sounds made for Hopsody (tools/make_sounds.py), loaded once into a
//  SoundPool, which plays them with the least delay Android offers without
//  native code. Each has its own level, so hits sit under the music and the
//  finale lands over it; the player's effects volume scales them all.
//
//  Before init, and in tests, every call does nothing.
// ============================================================================

/**
 * The tiles make no sound: a sound on every landing fought the song. The
 * orb's fall, when a run is lost, is the one sound play makes on its own.
 */
enum class Sound(val res: Int, val gain: Float) {
    FALL(R.raw.sfx_miss, 0.55f),
    COUNT(R.raw.sfx_count, 0.60f),
    GO(R.raw.sfx_go, 0.75f),
    MILESTONE(R.raw.sfx_milestone, 0.45f),
    MILESTONE_BIG(R.raw.sfx_milestone_big, 0.60f),
    FINALE(R.raw.sfx_finale, 0.75f),
    FULL_COMBO(R.raw.sfx_full_combo, 0.60f),
    TICK(R.raw.sfx_tick, 0.32f),
    STAR(R.raw.sfx_star, 0.55f),
    RECORD(R.raw.sfx_record, 0.70f),
    LEVEL_UP(R.raw.sfx_level_up, 0.70f),
    TAP(R.raw.sfx_tap, 0.45f),
    PLAY(R.raw.sfx_play, 1.00f)
}

object Sfx {
    private var pool: SoundPool? = null
    private val ids = IntArray(Sound.entries.size)
    private val ready = BooleanArray(Sound.entries.size)
    private val lastAt = LongArray(Sound.entries.size)

    /** The player's effects volume, 0..1. */
    @Volatile var volume = 0.8f

    fun init(context: Context) {
        if (pool != null) return
        val p = SoundPool.Builder()
            .setMaxStreams(14)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        p.setOnLoadCompleteListener { _, id, status ->
            if (status == 0) {
                val i = ids.indexOf(id)
                if (i >= 0) ready[i] = true
            }
        }
        for (s in Sound.entries) ids[s.ordinal] = p.load(context.applicationContext, s.res, 1)
        pool = p
    }

    fun apply(s: GameSettings) {
        volume = s.effectsVolume
    }

    /**
     * Plays [s] at [rate] (0.5..2: pitch and speed) and [level] (0..1, on
     * top of its own). The same sound is not started twice within [gapMs].
     */
    fun play(s: Sound, rate: Float = 1f, level: Float = 1f, gapMs: Long = 25L) {
        val p = pool ?: return
        if (!ready[s.ordinal]) return
        val v = (s.gain * level * volume).coerceIn(0f, 1f)
        if (v <= 0.001f) return
        val now = SystemClock.uptimeMillis()
        if (now - lastAt[s.ordinal] < gapMs) return
        lastAt[s.ordinal] = now
        p.play(ids[s.ordinal], v, v, if (s == Sound.FINALE || s == Sound.STAR) 2 else 1, 0, rate.coerceIn(0.5f, 2f))
    }
}
