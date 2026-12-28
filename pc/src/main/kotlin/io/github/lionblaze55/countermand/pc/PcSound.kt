/*
 * Sound on Linux: one output line, and a small mixer feeding it. It adds up the two loops of the score and
 * whatever effects are playing, a few milliseconds at a time, on a thread of its own.
 */
package io.github.lionblaze55.countermand.pc

import io.github.lionblaze55.countermand.core.audio.Music
import io.github.lionblaze55.countermand.core.audio.Sounds
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.concurrent.thread

class PcSound {
    /**
     * [step]: how fast it is read, a little over or under 1, so the same effect twice running is
     * never quite the same sound.
     */
    private class Voice(val pcm: ShortArray, val l: Float, val r: Float, val step: Float) {
        var pos = 0f
    }

    private val effects = ConcurrentHashMap<String, ShortArray>()
    private val voices = ConcurrentLinkedQueue<Voice>()
    @Volatile private var calm: ShortArray? = null
    @Volatile private var heatLoop: ShortArray? = null
    @Volatile private var running = true
    /**
     * Volumes 0 to 1 (already scaled by the master volume), and how far the score leans into its
     * action layer.
     */
    @Volatile var effectsVolume = 0.8f
    @Volatile var musicVolume = 0.6f
    @Volatile var heat = 0f

    init {
        // working the sounds out takes a moment, so it happens off to the side while the game
        // starts
        thread(name = "sounds", isDaemon = true) {
            for (n in Sounds.names) effects[n] = Sounds.render(n)
            calm = Music.calm()
            heatLoop = Music.heat()
        }
        thread(name = "mixer", isDaemon = true) {
            val line: SourceDataLine =
                runCatching {
                        AudioSystem.getSourceDataLine(
                                AudioFormat(Sounds.RATE.toFloat(), 16, 2, true, false)
                            )
                            .also {
                                it.open(it.format, 4096 * 4)
                                it.start()
                            }
                    }
                    .getOrNull() ?: return@thread
            val n = 512
            val mix = FloatArray(n * 2)
            val out = ByteArray(n * 4)
            var at = 0
            while (running) {
                mix.fill(0f)
                val a = calm
                val b = heatLoop
                val mv = musicVolume
                val h = heat
                if (a != null && b != null && mv > 0f)
                    for (i in 0 until n) {
                        val v =
                            (a[(at + i) % a.size] * (1 - 0.3f * h) +
                                b[(at + i) % b.size] * h * 0.9f) * mv
                        mix[i * 2] += v
                        mix[i * 2 + 1] += v
                    }
                at = (at + n) % Music.LENGTH
                val it = voices.iterator()
                while (it.hasNext()) {
                    val v = it.next()
                    var i = 0
                    val last = v.pcm.size - 1
                    while (i < n && v.pos < last) {
                        val k = v.pos.toInt()
                        val f = v.pos - k
                        val s = v.pcm[k] * (1 - f) + v.pcm[k + 1] * f
                        mix[i * 2] += s * v.l * 0.8f
                        mix[i * 2 + 1] += s * v.r * 0.8f
                        v.pos += v.step
                        i++
                    }
                    if (v.pos >= last) it.remove()
                }
                for (i in 0 until n * 2) {
                    val s = (kotlin.math.tanh(mix[i] / 32768f) * 32767f).toInt()
                    out[i * 2] = s.toByte()
                    out[i * 2 + 1] = (s shr 8).toByte()
                }
                line.write(out, 0, out.size)
            }
            line.close()
        }
    }

    /**
     * [pan] -1 (left) to 1 (right), [gain] 0 to 1. Effects that aren't worked out yet are skipped.
     */
    fun play(name: String, pan: Float, gain: Float) {
        val p = effects[name] ?: return
        val g = gain * effectsVolume
        if (g > 0f && voices.size < 24)
            voices.add(
                Voice(
                    p,
                    g * (1 - pan.coerceAtLeast(0f)),
                    g * (1 + pan.coerceAtMost(0f)),
                    0.94f + kotlin.random.Random.nextFloat() * 0.12f,
                )
            )
    }

    fun close() {
        running = false
    }
}
