/*
 * Every sound effect, made from oscillators and filtered noise, with the same recipes as the browser version
 * (reference/web/src/audio.js). Nothing is recorded: render(name) works a sound out as numbers, and the
 * platform plays them. The score is not ported yet.
 */
package io.github.lionblaze55.countermand.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

object Sounds {
    const val RATE = 32000
    /** How soon the same effect may play again, in seconds, so volleys don't pile up into noise. */
    fun gap(name: String) = when (name) { "flame" -> 0.16f; "step" -> 0.06f; "tick" -> 0.05f; else -> 0.035f }

    private class Buf { var f = FloatArray(RATE); var end = 0
        fun room(n: Int) { if (n > f.size) f = f.copyOf(max(n, f.size * 2)); if (n > end) end = n } }

    /** Loudness over time: a quick linear rise to [pk], then a fall that halves at a steady rate. */
    private fun env(t: Float, a: Float, pk: Float, d: Float) = if (t < a) pk * t / a else pk * (0.0001f / pk).pow(((t - a) / d).coerceAtMost(1f))

    private fun tone(b: Buf, type: String, f0: Float, f1: Float, a: Float, d: Float, pk: Float, t0: Float = 0f) {
        val n = ((a + d) * RATE).toInt(); val o = (t0 * RATE).toInt(); b.room(o + n); val to = max(12f, f1); var ph = 0.0
        for (i in 0 until n) { val t = i.toFloat() / RATE; val f = f0 * (to / f0).pow(t / (a + d)); ph += f.toDouble() / RATE; val x = (ph - Math.floor(ph)).toFloat()
            val w = when (type) { "sine" -> sin(2 * PI * x).toFloat(); "square" -> if (x < 0.5f) 1f else -1f; "sawtooth" -> 2 * x - 1; else -> 1 - 4 * abs(x - 0.5f) }
            b.f[o + i] += w * env(t, a, pk, d) }
    }

    /** Noise through a filter whose pitch slides from [f0] to [f1]: the body of every bang, hiss and rumble. */
    private fun noise(b: Buf, type: String, f0: Float, f1: Float, q: Float, a: Float, d: Float, pk: Float, t0: Float = 0f) {
        val n = ((a + d) * RATE).toInt(); val o = (t0 * RATE).toInt(); b.room(o + n); val to = max(20f, f1); val r = Random(f0.toInt() * 31 + n)
        var x1 = 0f; var x2 = 0f; var y1 = 0f; var y2 = 0f; var b0 = 0f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        for (i in 0 until n) { val t = i.toFloat() / RATE
            if (i % 32 == 0) { // the filter's numbers, refreshed as its pitch slides
                val f = (f0 * (to / f0).pow(t / (a + d))).coerceAtMost(RATE * 0.45f); val w = 2 * PI.toFloat() * f / RATE; val cs = cos(w); val al = sin(w) / (2 * max(q, 0.05f)); val a0 = 1 + al
                when (type) { "lowpass" -> { b0 = (1 - cs) / 2 / a0; b1 = (1 - cs) / a0; b2 = b0 }; "highpass" -> { b0 = (1 + cs) / 2 / a0; b1 = -(1 + cs) / a0; b2 = b0 }; else -> { b0 = al / a0; b1 = 0f; b2 = -al / a0 } }
                a1 = -2 * cs / a0; a2 = (1 - al) / a0 }
            val x = r.nextFloat() * 2 - 1; val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x; y2 = y1; y1 = y
            b.f[o + i] += y * env(t, a, pk, d) }
    }

    private fun boom(b: Buf, k: Float) { noise(b, "lowpass", 2600 * k, 90f, 0.6f, 0.004f, 0.45f + k * 0.7f, 0.9f); noise(b, "bandpass", 900f, 200f, 0.7f, 0.002f, 0.16f, 0.5f); tone(b, "sine", 150 - 40 * k, 30f, 0.003f, 0.35f + k * 0.6f, 0.9f) }

    private val FX: Map<String, (Buf) -> Unit> = mapOf(
        "laser" to { d -> tone(d, "sawtooth", 1500f, 260f, 0.002f, 0.13f, 0.13f); tone(d, "square", 2300f, 420f, 0.002f, 0.08f, 0.05f); noise(d, "highpass", 4000f, 2000f, 0.5f, 0.001f, 0.05f, 0.08f) },
        "shell" to { d -> noise(d, "lowpass", 3200f, 300f, 0.8f, 0.002f, 0.16f, 0.5f); tone(d, "triangle", 220f, 50f, 0.002f, 0.16f, 0.5f) },
        "bolt" to { d -> tone(d, "square", 760f, 180f, 0.001f, 0.07f, 0.12f); noise(d, "bandpass", 2600f, 900f, 1f, 0.001f, 0.06f, 0.2f) },
        "arty" to { d -> boom(d, 0.7f); tone(d, "sawtooth", 90f, 36f, 0.004f, 0.4f, 0.25f) },
        "missile" to { d -> noise(d, "bandpass", 300f, 1700f, 0.6f, 0.18f, 1.5f, 0.6f); tone(d, "sawtooth", 60f, 110f, 0.1f, 1.2f, 0.14f) },
        "rocket" to { d -> for (i in 0 until 3) noise(d, "bandpass", 700f, 2400f, 0.9f, 0.02f, 0.32f, 0.35f, i * 0.25f) },
        "flame" to { d -> noise(d, "bandpass", 520f, 380f, 0.5f, 0.05f, 0.28f, 0.28f) },
        "fist" to { d -> noise(d, "bandpass", 300f, 900f, 1.2f, 0.05f, 0.12f, 0.2f) },
        "fire" to { d -> noise(d, "lowpass", 900f, 200f, 0.7f, 0.01f, 0.35f, 0.6f); tone(d, "sine", 120f, 50f, 0.004f, 0.25f, 0.5f) },
        "burst" to { d -> boom(d, 0.4f); noise(d, "bandpass", 700f, 260f, 0.5f, 0.05f, 1.1f, 0.4f) },
        "plasma" to { d -> tone(d, "sawtooth", 180f, 720f, 0.12f, 0.3f, 0.16f); tone(d, "sine", 90f, 40f, 0.01f, 0.6f, 0.6f); noise(d, "bandpass", 2200f, 500f, 1.5f, 0.02f, 0.5f, 0.25f) },
        "punch" to { d -> boom(d, 0.35f); tone(d, "square", 170f, 60f, 0.002f, 0.18f, 0.2f); tone(d, "triangle", 1240f, 1180f, 0.001f, 0.3f, 0.06f) },
        "boom1" to { d -> boom(d, 0.3f) }, "boom2" to { d -> boom(d, 0.65f) }, "boom3" to { d -> boom(d, 1.2f); noise(d, "lowpass", 500f, 60f, 0.4f, 0.06f, 1.8f, 0.5f, 0.08f) },
        "shock" to { d -> tone(d, "sine", 100f, 22f, 0.005f, 1.1f, 1f); noise(d, "lowpass", 900f, 70f, 0.5f, 0.01f, 0.9f, 0.7f) },
        "charge" to { d -> tone(d, "sawtooth", 70f, 900f, 0.5f, 0.25f, 0.14f); tone(d, "sine", 180f, 2200f, 0.55f, 0.2f, 0.14f) },
        "orbital" to { d -> tone(d, "sawtooth", 520f, 40f, 0.005f, 1.5f, 0.28f); boom(d, 1.5f); boom(d, 1f); noise(d, "highpass", 2500f, 700f, 0.5f, 0.01f, 1.3f, 0.25f) },
        "step" to { d -> tone(d, "sine", 74f, 34f, 0.004f, 0.17f, 0.5f); noise(d, "lowpass", 500f, 120f, 0.6f, 0.003f, 0.1f, 0.24f) },
        "tick" to { d -> tone(d, "triangle", 420f, 190f, 0.001f, 0.035f, 0.06f); noise(d, "bandpass", 1500f, 900f, 2f, 0.001f, 0.03f, 0.08f) },
        "ready" to { d -> tone(d, "sine", 330f, 660f, 0.02f, 0.24f, 0.16f); noise(d, "bandpass", 800f, 3200f, 2f, 0.05f, 0.22f, 0.13f) },
        "capture" to { d -> listOf(392f, 494f, 587f).forEachIndexed { i, f -> tone(d, "triangle", f, f, 0.01f, 0.4f, 0.17f, i * 0.09f) } },
        "lost" to { d -> listOf(330f, 262f, 196f).forEachIndexed { i, f -> tone(d, "triangle", f, f * 0.98f, 0.01f, 0.35f, 0.18f, i * 0.11f) } },
        "alarm" to { d -> for (i in 0 until 2) tone(d, "square", 620f, 460f, 0.01f, 0.22f, 0.09f, i * 0.3f) },
        "click" to { d -> tone(d, "triangle", 980f, 760f, 0.001f, 0.04f, 0.14f); noise(d, "highpass", 5000f, 4000f, 1f, 0.001f, 0.02f, 0.05f) },
        "select" to { d -> tone(d, "triangle", 620f, 820f, 0.002f, 0.06f, 0.13f) },
        "order" to { d -> tone(d, "triangle", 520f, 520f, 0.002f, 0.045f, 0.14f); tone(d, "triangle", 780f, 780f, 0.002f, 0.07f, 0.12f, 0.05f) },
        "attack" to { d -> tone(d, "sawtooth", 360f, 300f, 0.002f, 0.07f, 0.09f); tone(d, "sawtooth", 300f, 220f, 0.002f, 0.1f, 0.09f, 0.07f) },
        "buy" to { d -> tone(d, "triangle", 440f, 440f, 0.002f, 0.07f, 0.13f); tone(d, "triangle", 660f, 660f, 0.002f, 0.11f, 0.13f, 0.06f); noise(d, "bandpass", 1800f, 2600f, 2f, 0.01f, 0.12f, 0.06f) },
        "deny" to { d -> tone(d, "square", 170f, 150f, 0.004f, 0.12f, 0.1f) },
        "execute" to { d -> tone(d, "sawtooth", 110f, 220f, 0.02f, 0.5f, 0.17f); tone(d, "sine", 55f, 40f, 0.01f, 0.8f, 0.6f); noise(d, "bandpass", 400f, 3600f, 1f, 0.22f, 0.3f, 0.22f) },
        "win" to { d -> listOf(262f, 330f, 392f, 523f, 659f).forEachIndexed { i, f -> tone(d, "triangle", f, f, 0.02f, 1.2f, 0.15f, i * 0.13f); tone(d, "sawtooth", f / 2, f / 2, 0.02f, 1f, 0.05f, i * 0.13f) } },
        "lose" to { d -> listOf(262f, 233f, 196f, 131f).forEachIndexed { i, f -> tone(d, "triangle", f, f * 0.97f, 0.03f, 1.1f, 0.17f, i * 0.24f) } },
    )
    val names: Set<String> get() = FX.keys

    /** One effect as 16-bit samples at [RATE], one channel. Loud ones are squeezed rather than clipped. */
    fun render(name: String): ShortArray {
        val b = Buf(); FX.getValue(name)(b)
        return ShortArray(b.end) { i -> (tanh(b.f[i] * 1.1f) * 0.9f * 32767).toInt().toShort() }
    }
}
