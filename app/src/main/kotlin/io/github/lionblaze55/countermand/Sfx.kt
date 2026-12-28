/*
 * Plays the sound effects. The game works each one out as numbers (core/audio/Sounds); here they are written
 * once to small WAV files in the cache and handed to Android's SoundPool, which mixes and plays them.
 */
package io.github.lionblaze55.countermand

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import io.github.lionblaze55.countermand.core.audio.Sounds
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

class Sfx(ctx: Context) {
    private val pool =
        SoundPool.Builder()
            .setMaxStreams(
                20
            ) // enough that a volley does not cut older sounds off in the middle, which is heard as
            // a click
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
    private val ids = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val ready = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    /** 0 to 1; 0 is silent. */
    @Volatile var volume = 0.8f

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) ready.add(id) }
        // working the sounds out takes a moment, so it happens off to the side while the game
        // starts
        thread(name = "sounds", isDaemon = true) {
            val dir = File(ctx.cacheDir, "sfx-${BuildConfig.VERSION_CODE}").apply { mkdirs() }
            for (name in Sounds.names) runCatching {
                val f = File(dir, "$name.wav")
                if (!f.exists()) {
                    val tmp = File(dir, "$name.tmp")
                    tmp.writeBytes(wav(Sounds.render(name)))
                    tmp.renameTo(f)
                }
                ids[name] = pool.load(f.path, 1)
            }
        }
    }

    /** [pan] -1 (left) to 1 (right), [gain] 0 to 1. Sounds that aren't loaded yet are skipped. */
    fun play(name: String, pan: Float, gain: Float) {
        val id = ids[name] ?: return
        if (id !in ready || volume <= 0f) return
        val g =
            gain *
                volume *
                0.8f // room to spare, so several effects at once with the music do not add up past
        // full scale
        pool.play(
            id,
            g * (1 - pan.coerceAtLeast(0f)),
            g * (1 + pan.coerceAtMost(0f)),
            1,
            0,
            0.94f + kotlin.random.Random.nextFloat() * 0.12f,
        ) // a little higher or lower every time, as real things are
    }

    fun pause() = pool.autoPause()

    fun resume() = pool.autoResume()

    fun release() = pool.release()

    /** 16-bit samples, one channel, as a WAV file. */
    private fun wav(s: ShortArray): ByteArray {
        val b = ByteBuffer.allocate(44 + s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray())
            .putInt(36 + s.size * 2)
            .put("WAVEfmt ".toByteArray())
            .putInt(16)
            .putShort(1)
            .putShort(1)
            .putInt(Sounds.RATE)
            .putInt(Sounds.RATE * 2)
            .putShort(2)
            .putShort(16)
        b.put("data".toByteArray()).putInt(s.size * 2)
        for (v in s) b.putShort(v)
        return b.array()
    }
}
