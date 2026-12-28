/*
 * Plays the score: two loops kept in step (core/audio/Music), the calm one always, the heated one faded up
 * while a turn plays out. Working the loops out takes a few seconds the first time, so that happens on a
 * thread of its own and the result is kept in the cache for the next start.
 */
package io.github.lionblaze55.countermand

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import io.github.lionblaze55.countermand.core.audio.Music
import io.github.lionblaze55.countermand.core.audio.Sounds
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

class MusicOut(ctx: Context) {
    @Volatile private var calm: AudioTrack? = null
    @Volatile private var heat: AudioTrack? = null
    @Volatile private var playing = false
    private var volume = 0.5f
    private var level = 0f

    init {
        thread(name = "music", isDaemon = true) {
            runCatching {
                val dir = File(ctx.cacheDir, "music-${BuildConfig.VERSION_CODE}").apply { mkdirs() }
                fun loop(name: String, make: () -> ShortArray): AudioTrack {
                    val f = File(dir, "$name.pcm")
                    val pcm =
                        if (f.length() == Music.LENGTH * 2L)
                            ShortArray(Music.LENGTH).also {
                                ByteBuffer.wrap(f.readBytes())
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .asShortBuffer()
                                    .get(it)
                            }
                        else
                            make().also { s ->
                                val b =
                                    ByteBuffer.allocate(s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                                b.asShortBuffer().put(s)
                                f.writeBytes(b.array())
                            }
                    val t =
                        AudioTrack.Builder()
                            .setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_GAME)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build()
                            )
                            .setAudioFormat(
                                AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(Sounds.RATE)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                    .build()
                            )
                            .setTransferMode(AudioTrack.MODE_STATIC)
                            .setBufferSizeInBytes(pcm.size * 2)
                            .build()
                    t.write(pcm, 0, pcm.size)
                    t.setLoopPoints(0, pcm.size, -1)
                    return t
                }
                val a = loop("calm", Music::calm)
                val b = loop("heat", Music::heat)
                synchronized(this) {
                    calm = a
                    heat = b
                    apply()
                    if (playing) {
                        a.play()
                        b.play()
                    }
                }
            }
        }
    }

    /**
     * [music] is the music volume, 0 to 1 (already scaled by the master volume); [heat] is 0 while
     * planning and 1 in the thick of a turn.
     */
    fun set(music: Float, heat: Float) {
        if (music == volume && kotlin.math.abs(heat - level) < 0.01f) return
        volume = music
        level = heat
        synchronized(this) { apply() }
    }

    private fun apply() {
        calm?.setVolume(volume * (1 - 0.3f * level))
        heat?.setVolume(volume * level * 0.9f)
    }

    fun resume() =
        synchronized(this) {
            playing = true
            runCatching {
                calm?.play()
                heat?.play()
            }
        }

    fun pause() =
        synchronized(this) {
            playing = false
            runCatching {
                calm?.pause()
                heat?.pause()
            }
        }

    fun release() =
        synchronized(this) {
            runCatching {
                calm?.release()
                heat?.release()
            }
            calm = null
            heat = null
        }
}
