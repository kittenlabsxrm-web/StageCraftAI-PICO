package com.kittenlabs.stagecraft.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.kittenlabs.stagecraft.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight SoundPool wrapper for StageCraft AI's warm tactile UI sound effects.
 * All audio calls are guarded with runCatching so headless/emulator audio errors never crash.
 */
class SpatialSoundPlayer(context: Context) {

    @Volatile
    var muted: Boolean = false

    @Volatile
    private var released: Boolean = false

    private val loadedSampleIds = ConcurrentHashMap.newKeySet<Int>()

    private val soundPool: SoundPool? = runCatching {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        SoundPool.Builder()
            .setMaxStreams(MAX_STREAMS)
            .setAudioAttributes(attributes)
            .build()
            .apply {
                setOnLoadCompleteListener { _, sampleId, status ->
                    if (status == 0) {
                        loadedSampleIds.add(sampleId)
                    }
                }
            }
    }.getOrNull()

    private val tapId: Int = loadSound(context, R.raw.sfx_tap)
    private val moveId: Int = loadSound(context, R.raw.sfx_move)
    private val passId: Int = loadSound(context, R.raw.sfx_pass)
    private val blockedId: Int = loadSound(context, R.raw.sfx_blocked)

    fun playTap() = play(tapId, volume = 0.85f)

    fun playMove() = play(moveId, volume = 0.90f)

    fun playPass() = play(passId, volume = 0.95f)

    fun playBlocked() = play(blockedId, volume = 0.85f)

    fun playEvent(event: String) {
        when (event.trim().lowercase()) {
            "tap", "click", "select", "chip" -> playTap()
            "move", "relocate", "glide", "slide", "slot_change" -> playMove()
            "pass", "success", "verified", "complete" -> playPass()
            "blocked", "fail", "error", "conflict", "denied", "not_found" -> playBlocked()
        }
    }

    fun release() {
        if (released) return
        released = true
        loadedSampleIds.clear()
        runCatching { soundPool?.release() }
    }

    private fun loadSound(context: Context, resId: Int): Int =
        runCatching {
            soundPool?.load(context.applicationContext, resId, 1) ?: 0
        }.getOrDefault(0)

    private fun play(sampleId: Int, volume: Float) {
        if (muted || released || sampleId == 0) return
        if (!loadedSampleIds.contains(sampleId)) return
        val pool = soundPool ?: return
        runCatching {
            pool.play(sampleId, volume, volume, /* priority = */ 1, /* loop = */ 0, /* rate = */ 1.0f)
        }
    }

    companion object {
        private const val MAX_STREAMS = 4
    }
}
