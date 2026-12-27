/*
 * Every sound effect, worked out as numbers rather than recorded: render(name) gives the samples and the
 * platform plays them. They are built the way the sounds they stand for come about, so that they sound like
 * things and not like a synthesiser: something struck rings in several tones that are not in tune with each
 * other (ping), a shot is a sharp crack and then a thump (crack, thud), a blast is noise losing its top end
 * (boom), and everything is heard in a room, with its first echoes and a short tail (space).
 */
package io.github.lionblaze55.countermand.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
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

    private fun boom(b: Buf, k: Float, t0: Float = 0f) { noise(b, "lowpass", 2600 * k, 90f, 0.6f, 0.004f, 0.45f + k * 0.7f, 0.9f, t0); noise(b, "bandpass", 900f, 200f, 0.7f, 0.002f, 0.16f, 0.5f, t0); tone(b, "sine", 150 - 40 * k, 30f, 0.003f, 0.35f + k * 0.6f, 0.9f, t0) }

    /** Something hard being struck: a click, then a handful of tones that are not in tune with each other, each dying at its own rate. [bright]: how much of the upper ones. */
    private fun ping(b: Buf, f: Float, d: Float, pk: Float, t0: Float = 0f, bright: Float = 1f) {
        val ratio = floatArrayOf(1f, 2.76f, 5.4f, 8.93f); val gain = floatArrayOf(1f, 0.55f, 0.3f, 0.15f)
        for (k in ratio.indices) if (f * ratio[k] < RATE * 0.42f) tone(b, "sine", f * ratio[k], f * ratio[k] * 0.996f, 0.0012f, d / (1 + k * 0.8f), pk * gain[k] * (if (k == 0) 1f else bright), t0)
        noise(b, "bandpass", min(f * 4, 6000f), f * 2, 0.8f, 0.0004f, 0.012f, pk * 1.2f, t0)
    }
    /** A dull knock: a low tone that drops as it dies, and the thump of the blow. */
    private fun thud(b: Buf, f: Float, d: Float, pk: Float, t0: Float = 0f) { tone(b, "sine", f, f * 0.4f, 0.002f, d, pk, t0); noise(b, "lowpass", f * 6, f * 1.5f, 0.7f, 0.001f, d * 0.5f, pk * 0.7f, t0) }
    /** The sharp front of a shot or a snap: a few hundredths of a second of noise from the middle of the range. Nothing from the very top,
     *  and a rise of a thousandth of a second rather than none: noise that leaps from one sample to the next is heard as crackle, not as a crack. */
    private fun crack(b: Buf, pk: Float, t0: Float = 0f, d: Float = 0.018f) { noise(b, "bandpass", 2600f, 1500f, 0.7f, 0.001f, d, pk * 0.9f, t0); noise(b, "bandpass", 1000f, 500f, 0.6f, 0.001f, d * 2.2f, pk * 0.8f, t0) }
    /** Noise squeezed through a narrow, moving gap: the whistle of something fast, or of energy building. */
    private fun whistle(b: Buf, f0: Float, f1: Float, a: Float, d: Float, pk: Float, t0: Float = 0f) { noise(b, "bandpass", f0, f1, 7f, a, d, pk * 3.2f, t0); noise(b, "bandpass", f0 * 1.9f, f1 * 1.9f, 4f, a, d * 0.7f, pk * 1.2f, t0) }

    private val FX: Map<String, (Buf) -> Unit> = mapOf(
        // --- weapons
        "laser" to { d -> whistle(d, 3400f, 900f, 0.002f, 0.13f, 0.16f); crack(d, 0.12f, 0f, 0.01f); tone(d, "sine", 1700f, 500f, 0.002f, 0.09f, 0.035f) },
        "shell" to { d -> crack(d, 0.55f); thud(d, 150f, 0.2f, 0.6f); noise(d, "lowpass", 2400f, 240f, 0.7f, 0.004f, 0.3f, 0.3f) },
        "bolt" to { d -> crack(d, 0.3f, 0f, 0.012f); whistle(d, 2600f, 800f, 0.001f, 0.07f, 0.1f); thud(d, 240f, 0.07f, 0.16f) },
        "arty" to { d -> crack(d, 0.6f, 0f, 0.03f); boom(d, 0.7f); thud(d, 70f, 0.45f, 0.5f) },
        "missile" to { d -> noise(d, "bandpass", 300f, 1700f, 0.6f, 0.18f, 1.5f, 0.6f); noise(d, "lowpass", 160f, 320f, 0.8f, 0.1f, 1.3f, 0.5f); crack(d, 0.25f) },
        "rocket" to { d -> for (i in 0 until 3) { noise(d, "bandpass", 700f, 2400f, 0.9f, 0.02f, 0.32f, 0.35f, i * 0.25f); crack(d, 0.18f, i * 0.25f, 0.01f) } },
        "flame" to { d -> noise(d, "bandpass", 520f, 380f, 0.5f, 0.05f, 0.28f, 0.28f); noise(d, "highpass", 3000f, 2400f, 0.5f, 0.06f, 0.22f, 0.06f) },
        "fist" to { d -> noise(d, "bandpass", 300f, 900f, 1.2f, 0.05f, 0.12f, 0.2f) },
        "fire" to { d -> noise(d, "lowpass", 900f, 200f, 0.7f, 0.01f, 0.35f, 0.6f); thud(d, 110f, 0.25f, 0.4f) },
        "burst" to { d -> boom(d, 0.4f); noise(d, "bandpass", 700f, 260f, 0.5f, 0.05f, 1.1f, 0.4f) },
        "plasma" to { d -> whistle(d, 300f, 1500f, 0.12f, 0.3f, 0.14f); tone(d, "sine", 90f, 40f, 0.01f, 0.6f, 0.55f); noise(d, "bandpass", 2200f, 500f, 1.5f, 0.02f, 0.5f, 0.25f) },
        "punch" to { d -> boom(d, 0.35f); ping(d, 310f, 0.4f, 0.16f, 0.005f, 1.3f); crack(d, 0.3f) },
        "boom1" to { d -> boom(d, 0.3f) }, "boom2" to { d -> boom(d, 0.65f) }, "boom3" to { d -> boom(d, 1.2f); noise(d, "lowpass", 500f, 60f, 0.4f, 0.06f, 1.8f, 0.5f, 0.08f) },
        "shock" to { d -> tone(d, "sine", 100f, 22f, 0.005f, 1.1f, 1f); noise(d, "lowpass", 900f, 70f, 0.5f, 0.01f, 0.9f, 0.7f) },
        "charge" to { d -> whistle(d, 240f, 3000f, 0.5f, 0.25f, 0.13f); noise(d, "lowpass", 120f, 400f, 0.8f, 0.45f, 0.3f, 0.3f); tone(d, "sine", 180f, 1400f, 0.55f, 0.2f, 0.03f) },
        "orbital" to { d -> noise(d, "lowpass", 3200f, 80f, 0.7f, 0.01f, 1.5f, 0.6f); boom(d, 1.5f); boom(d, 1f, 0.12f); noise(d, "bandpass", 3000f, 900f, 0.6f, 0.02f, 1.3f, 0.3f) },
        "step" to { d -> thud(d, 74f, 0.17f, 0.5f); noise(d, "bandpass", 1400f, 700f, 1f, 0.002f, 0.04f, 0.08f) },
        // --- the battle saying something
        "ready" to { d -> ping(d, 392f, 0.3f, 0.13f); ping(d, 587f, 0.4f, 0.13f, 0.09f); noise(d, "bandpass", 800f, 3200f, 2f, 0.05f, 0.22f, 0.06f) },
        "capture" to { d -> listOf(392f, 494f, 587f).forEachIndexed { i, f -> ping(d, f, 0.55f, 0.16f, i * 0.09f, 0.7f) } },
        "lost" to { d -> listOf(330f, 262f, 196f).forEachIndexed { i, f -> ping(d, f, 0.5f, 0.17f, i * 0.12f, 0.5f) } },
        "alarm" to { d -> for (i in 0 until 2) { tone(d, "triangle", 620f, 470f, 0.02f, 0.24f, 0.11f, i * 0.3f); tone(d, "sine", 1240f, 940f, 0.02f, 0.2f, 0.03f, i * 0.3f); noise(d, "bandpass", 620f, 470f, 5f, 0.02f, 0.22f, 0.25f, i * 0.3f) } },
        "win" to { d -> listOf(262f, 330f, 392f, 523f, 659f).forEachIndexed { i, f -> ping(d, f, 1.4f, 0.15f, i * 0.13f, 0.6f); tone(d, "sine", f / 2, f / 2, 0.03f, 1.1f, 0.05f, i * 0.13f) } },
        "lose" to { d -> listOf(262f, 233f, 196f, 131f).forEachIndexed { i, f -> ping(d, f, 1.2f, 0.17f, i * 0.24f, 0.4f) }; thud(d, 60f, 0.9f, 0.3f, 0.72f) },
        // --- fingers and buttons: small, dry and physical, like switches on a console
        "tick" to { d -> crack(d, 0.1f, 0f, 0.006f); ping(d, 1900f, 0.025f, 0.03f) },
        "click" to { d -> crack(d, 0.16f, 0f, 0.005f); thud(d, 420f, 0.03f, 0.09f); ping(d, 2300f, 0.03f, 0.025f) },
        "select" to { d -> crack(d, 0.1f, 0f, 0.005f); ping(d, 880f, 0.09f, 0.09f, 0f, 0.6f) },
        "order" to { d -> crack(d, 0.1f, 0f, 0.005f); ping(d, 660f, 0.07f, 0.09f, 0f, 0.6f); ping(d, 990f, 0.1f, 0.08f, 0.055f, 0.6f) },
        "attack" to { d -> crack(d, 0.2f, 0f, 0.008f); ping(d, 330f, 0.12f, 0.11f, 0f, 1.4f); ping(d, 247f, 0.16f, 0.11f, 0.07f, 1.4f) },
        "buy" to { d -> crack(d, 0.14f, 0f, 0.006f); ping(d, 523f, 0.1f, 0.1f, 0f, 0.7f); ping(d, 784f, 0.2f, 0.1f, 0.06f, 0.7f); noise(d, "bandpass", 1800f, 2600f, 2f, 0.01f, 0.12f, 0.04f) },
        "deny" to { d -> thud(d, 150f, 0.07f, 0.22f); thud(d, 120f, 0.1f, 0.2f, 0.09f) },
        "execute" to { d -> thud(d, 90f, 0.3f, 0.4f); tone(d, "sine", 55f, 40f, 0.01f, 0.8f, 0.5f); noise(d, "bandpass", 400f, 3600f, 1f, 0.22f, 0.3f, 0.22f); crack(d, 0.25f, 0.2f, 0.02f) },
    )
    /** How much room an effect is heard in: buttons close and dry, weapons in the open, blasts with the longest tail. Echo strength, and seconds of tail. */
    private fun room(name: String) = when (name) { "tick", "click", "select", "order", "attack", "buy", "deny" -> 0.1f to 0.25f; "boom1", "boom2", "boom3", "arty", "orbital", "shock", "burst", "missile" -> 0.3f to 1.1f
        "ready", "capture", "lost", "alarm", "win", "lose" -> 0.22f to 0.8f; else -> 0.24f to 0.6f }

    /** Puts a sound in a room: a few first echoes off near walls, then a tail that loses its top end as it dies. */
    private fun space(x: FloatArray, n: Int, wet: Float, tail: Float): FloatArray {
        val out = FloatArray(n + (tail * RATE).toInt() + RATE / 20); val rev = FloatArray(out.size)
        for ((ms, g) in listOf(11f to 0.5f, 17f to 0.38f, 23f to 0.3f, 31f to 0.22f, 43f to 0.15f)) { val dl = (ms * RATE / 1000).toInt(); for (i in 0 until n) rev[i + dl] += x[i] * g }
        for (len in intArrayOf(809, 919, 1031, 1153)) { // four echoes that feed back into themselves, each a different length so they never line up
            val buf = FloatArray(len); val g = 10f.pow(-3f * len / (tail * RATE)); var lp = 0f; var k = 0
            for (i in out.indices) { val y = buf[k]; lp += (y - lp) * 0.62f; buf[k] = (if (i < n) x[i] else 0f) + lp * g; rev[i] += y * 0.25f; if (++k == len) k = 0 } }
        for (len in intArrayOf(163, 401)) { val buf = FloatArray(len); var k = 0; for (i in out.indices) { val v = buf[k]; val y = v - 0.5f * rev[i]; buf[k] = rev[i] + 0.5f * y; rev[i] = y; if (++k == len) k = 0 } }   // smear the echoes into a wash
        for (i in out.indices) out[i] = (if (i < n) x[i] else 0f) + rev[i] * wet
        return out
    }
    val names: Set<String> get() = FX.keys

    /** An effect in its room, turned down if its loudest moment would not fit: squeezing a sound that is too loud flattens its peaks, which is heard as distortion. */
    private fun shaped(name: String): Pair<FloatArray, Int> {
        val b = Buf(); FX.getValue(name)(b); val (wet, tail) = room(name); val x = space(b.f, b.end, wet, tail)
        val peak = x.maxOf { abs(it) }; if (peak > 0.85f) { val g = 0.85f / peak; for (i in x.indices) x[i] *= g }
        return x to b.end
    }
    /** For checking: how loud an effect's loudest moment is before the last gentle squeeze. Anything near or over 1 comes out distorted. */
    internal fun drive(name: String): Float = shaped(name).first.maxOf { abs(it) }

    /** One effect as 16-bit samples at [RATE], one channel: in its room, with the fizz taken off the top, and faded out at the very end. */
    fun render(name: String): ShortArray {
        val (x, body) = shaped(name)
        var n = x.size; while (n > body && abs(x[n - 1]) < 0.003f) n--     // drop the part of the tail nobody can hear
        var a = 0f; var c = 0f; val fade = RATE / 25
        // twice through a gentle low-pass: what is left above 7 kHz at this sample rate is mostly edge, not sound
        return ShortArray(n) { i -> a += (x[i] - a) * 0.74f; c += (a - c) * 0.74f; (tanh(c) * 0.92f * 32767 * (if (n - i < fade) (n - i).toFloat() / fade else 1f)).toInt().toShort() }
    }
}
