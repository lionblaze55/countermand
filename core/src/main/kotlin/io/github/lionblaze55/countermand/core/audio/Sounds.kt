/*
 * Every sound effect, worked out as numbers rather than recorded: render(name) gives the samples and the
 * platform plays them. Each one is built from what the action on screen is made of, in layers:
 *   - a front: the snap of the thing happening (crack), a thousandth of a second in
 *   - a body with weight: a tone that drops fast as it dies, like a drum being hit (kick)
 *   - something of what it is made of: metal ringing in tones that are not in tune (clang, ping), air or fire (noise)
 *   - grit: many tiny irregular bursts, which is what crunching, crackling, sizzling and rubble are (grit)
 * The loud layers are pushed into a soft ceiling (hot), which thickens them the way an overdriven amplifier
 * does; that, and tails that stop instead of fading for ever, is what makes them sound solid rather than thin.
 */
package io.github.lionblaze55.countermand.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

object Sounds {
    const val RATE = 32000

    /** How soon the same effect may play again, in seconds, so volleys don't pile up into noise. */
    fun gap(name: String) =
        when (name) {
            "flame" -> 0.16f
            "heal" -> 0.45f
            "shield",
            "whiff",
            "emp" -> 0.1f
            "step",
            "clang",
            "zap" -> 0.06f
            "tick" -> 0.05f
            else -> 0.035f
        }

    private class Buf {
        var f = FloatArray(RATE)
        var end = 0

        fun room(n: Int) {
            if (n > f.size) f = f.copyOf(max(n, f.size * 2))
            if (n > end) end = n
        }
    }

    /**
     * Loudness over time: a quick linear rise to [pk], then a fall that halves at a steady rate and
     * is gone after [d].
     */
    private fun env(t: Float, a: Float, pk: Float, d: Float) =
        if (t < a) pk * t / a else pk * (0.0001f / pk).pow(((t - a) / d).coerceAtMost(1f))

    private fun tone(
        b: Buf,
        type: String,
        f0: Float,
        f1: Float,
        a: Float,
        d: Float,
        pk: Float,
        t0: Float = 0f,
    ) {
        val n = ((a + d) * RATE).toInt()
        val o = (t0 * RATE).toInt()
        b.room(o + n)
        val to = max(12f, f1)
        var ph = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val f = f0 * (to / f0).pow(t / (a + d))
            ph += f.toDouble() / RATE
            val x = (ph - Math.floor(ph)).toFloat()
            val w =
                when (type) {
                    "sine" -> sin(2 * PI * x).toFloat()
                    "square" -> if (x < 0.5f) 1f else -1f
                    "sawtooth" -> 2 * x - 1
                    else -> 1 - 4 * abs(x - 0.5f)
                }
            b.f[o + i] += w * env(t, a, pk, d)
        }
    }

    /**
     * Noise through a filter whose pitch slides from [f0] to [f1]: air, fire, the body of a bang.
     * [gate], if given, is a second loudness curve laid over it.
     */
    private fun noise(
        b: Buf,
        type: String,
        f0: Float,
        f1: Float,
        q: Float,
        a: Float,
        d: Float,
        pk: Float,
        t0: Float = 0f,
        gate: FloatArray? = null,
    ) {
        val n = ((a + d) * RATE).toInt()
        val o = (t0 * RATE).toInt()
        b.room(o + n)
        val to = max(20f, f1)
        val r = Random(f0.toInt() * 31 + n)
        var x1 = 0f
        var x2 = 0f
        var y1 = 0f
        var y2 = 0f
        var b0 = 0f
        var b1 = 0f
        var b2 = 0f
        var a1 = 0f
        var a2 = 0f
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            if (i % 32 == 0) { // the filter's numbers, refreshed as its pitch slides
                val f = (f0 * (to / f0).pow(t / (a + d))).coerceAtMost(RATE * 0.45f)
                val w = 2 * PI.toFloat() * f / RATE
                val cs = cos(w)
                val al = sin(w) / (2 * max(q, 0.05f))
                val a0 = 1 + al
                when (type) {
                    "lowpass" -> {
                        b0 = (1 - cs) / 2 / a0
                        b1 = (1 - cs) / a0
                        b2 = b0
                    }
                    "highpass" -> {
                        b0 = (1 + cs) / 2 / a0
                        b1 = -(1 + cs) / a0
                        b2 = b0
                    }
                    else -> {
                        b0 = al / a0
                        b1 = 0f
                        b2 = -al / a0
                    }
                }
                a1 = -2 * cs / a0
                a2 = (1 - al) / a0
            }
            val x = r.nextFloat() * 2 - 1
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = x
            y2 = y1
            y1 = y
            b.f[o + i] += y * env(t, a, pk, d) * (gate?.get(i) ?: 1f)
        }
    }

    /**
     * Weight: a tone that starts at [f0] and falls to [f1] within about [drop] seconds while it
     * dies away over [d]. The fall is what the ear hears as a blow landing.
     */
    private fun kick(
        b: Buf,
        f0: Float,
        f1: Float,
        drop: Float,
        d: Float,
        pk: Float,
        t0: Float = 0f,
    ) {
        val a = 0.0015f
        val n = ((a + d) * RATE).toInt()
        val o = (t0 * RATE).toInt()
        b.room(o + n)
        var ph = 0.0
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            ph += (f1 + (f0 - f1) * exp(-t / drop)).toDouble() / RATE
            b.f[o + i] += sin(2 * PI * ph).toFloat() * env(t, a, pk, d)
        }
    }

    /**
     * One tone bending another: at a [ratio] that is not a whole number it is metal being struck,
     * at a low one with a lot of bend ([i0] falling to [i1]) it is a growl or a zap.
     */
    private fun clang(
        b: Buf,
        f0: Float,
        f1: Float,
        ratio: Float,
        i0: Float,
        i1: Float,
        a: Float,
        d: Float,
        pk: Float,
        t0: Float = 0f,
    ) {
        val n = ((a + d) * RATE).toInt()
        val o = (t0 * RATE).toInt()
        b.room(o + n)
        var pc = 0.0
        var pm = 0.0
        val to = max(12f, f1)
        for (i in 0 until n) {
            val t = i.toFloat() / RATE
            val u = t / (a + d)
            val f = f0 * (to / f0).pow(u)
            val bend = i0 * (max(0.01f, i1) / i0).pow(u)
            pc += f.toDouble() / RATE
            pm += (f * ratio).toDouble() / RATE
            b.f[o + i] += sin(2 * PI * pc + bend * sin(2 * PI * pm)).toFloat() * env(t, a, pk, d)
        }
    }

    /**
     * Grit: noise let through in many tiny bursts at irregular moments, [r0] a second at the start
     * and [r1] at the end. Slow, it is rubble settling; fast, a sizzle; in between, a crunch. Every
     * burst rises over half a thousandth of a second rather than at once, so it is a crackle that
     * was meant and not one that is a fault.
     */
    private fun grit(
        b: Buf,
        f0: Float,
        f1: Float,
        q: Float,
        r0: Float,
        r1: Float,
        a: Float,
        d: Float,
        pk: Float,
        t0: Float = 0f,
    ) {
        val n = ((a + d) * RATE).toInt()
        val g = FloatArray(n)
        val r = Random((f0 + r0 * 7).toInt() + n)
        var at = 0f
        val rise = RATE / 1800
        while (at < a + d) {
            val rate = r0 * (r1 / r0).pow(at / (a + d))
            val len = rise + ((0.0015f + r.nextFloat() * 0.006f) * RATE).toInt()
            val amp = 0.25f + 0.75f * r.nextFloat().pow(2)
            val s = (at * RATE).toInt()
            for (i in 0 until len) {
                if (s + i >= n) break
                g[s + i] =
                    max(
                        g[s + i],
                        amp *
                            (if (i < rise) i.toFloat() / rise
                            else exp(-4.5f * (i - rise) / (len - rise))),
                    )
            }
            at += (-ln(1f - r.nextFloat() * 0.999f) / rate).coerceIn(0.0012f, 0.3f)
        }
        noise(b, "bandpass", f0, f1, q, a, d, pk * 3f, t0, g)
    }

    /**
     * Pushes a group of layers into a soft ceiling, [drive] times too loud for it: their peaks
     * round off and what was quiet comes up, so the sound gets thicker and rougher. It leans a
     * little to one side, as valves and speakers do, which adds the lower, warmer kind of
     * roughness. Comes out at [out].
     */
    private fun hot(b: Buf, drive: Float, out: Float, t0: Float = 0f, f: (Buf) -> Unit) {
        val s = Buf()
        f(s)
        val o = (t0 * RATE).toInt()
        b.room(o + s.end)
        val lean = 0.1f
        val z = tanh(lean * drive)
        for (i in 0 until s.end) b.f[o + i] += (tanh((s.f[i] + lean) * drive) - z) * out
    }

    /**
     * Something hard being struck: a click, then a handful of tones that are not in tune with each
     * other, each dying at its own rate. [bright]: how much of the upper ones.
     */
    private fun ping(b: Buf, f: Float, d: Float, pk: Float, t0: Float = 0f, bright: Float = 1f) {
        val ratio = floatArrayOf(1f, 2.76f, 5.4f, 8.93f)
        val gain = floatArrayOf(1f, 0.55f, 0.3f, 0.15f)
        for (k in ratio.indices) if (f * ratio[k] < RATE * 0.42f)
            tone(
                b,
                "sine",
                f * ratio[k],
                f * ratio[k] * 0.996f,
                0.0012f,
                d / (1 + k * 0.8f),
                pk * gain[k] * (if (k == 0) 1f else bright),
                t0,
            )
        noise(b, "bandpass", min(f * 4, 6000f), f * 2, 0.8f, 0.0004f, 0.012f, pk * 1.2f, t0)
    }

    /**
     * The sharp front of a shot or a snap: a few hundredths of a second of noise from the middle of
     * the range. Nothing from the very top, and a rise of a thousandth of a second rather than
     * none: noise that leaps from one sample to the next is heard as crackle, not as a crack.
     */
    private fun crack(b: Buf, pk: Float, t0: Float = 0f, d: Float = 0.018f) {
        noise(b, "bandpass", 2800f, 1500f, 0.7f, 0.001f, d, pk * 0.9f, t0)
        noise(b, "bandpass", 1000f, 500f, 0.6f, 0.001f, d * 2.2f, pk * 0.8f, t0)
    }

    /**
     * Noise squeezed through a narrow, moving gap: the whistle of something fast, or of energy
     * building.
     */
    private fun whistle(
        b: Buf,
        f0: Float,
        f1: Float,
        a: Float,
        d: Float,
        pk: Float,
        t0: Float = 0f,
    ) {
        noise(b, "bandpass", f0, f1, 7f, a, d, pk * 3.2f, t0)
        noise(b, "bandpass", f0 * 1.9f, f1 * 1.9f, 4f, a, d * 0.7f, pk * 1.2f, t0)
    }

    /**
     * A blast, [k] from 0.3 (a rocket) to 1.5 (a building going up): the snap, a body of noise and
     * falling tone driven thick, and rubble coming down after it.
     */
    private fun blast(b: Buf, k: Float, t0: Float = 0f) {
        crack(b, 0.8f + 0.2f * k, t0, 0.02f + 0.014f * k)
        hot(b, 4f + k, 0.8f, t0) { s ->
            noise(s, "bandpass", 1000f + 500f * k, 220f, 0.5f, 0.003f, 0.25f + 0.4f * k, 0.9f)
            noise(s, "lowpass", 2600f, 300f, 0.6f, 0.003f, 0.12f + 0.2f * k, 0.4f)
        }
        hot(b, 3f, 0.6f, t0) { s ->
            kick(s, 220f - 50f * k, 48f, 0.035f + 0.03f * k, 0.3f + 0.45f * k, 0.9f)
        }
        grit(b, 2200f, 600f, 0.8f, 150f, 16f, 0.02f, 0.35f + 0.85f * k, 0.7f + 0.3f * k, t0 + 0.03f)
    }

    /**
     * A switch or a catch: a dry knock with a click on the front of it. Every button is some of
     * these.
     */
    private fun knock(b: Buf, f: Float, pk: Float, t0: Float = 0f, d: Float = 0.035f) {
        crack(b, pk * 0.6f, t0, 0.005f)
        hot(b, 3f, pk, t0) { s ->
            kick(s, f, f * 0.5f, 0.008f, d, 0.8f)
            kick(s, f * 0.45f, f * 0.25f, 0.01f, d * 1.2f, 0.45f)
        }
    }

    /**
     * The body of a gun or a blow: [mid], the bark of it, driven thick, over a thump that falls
     * from [f0] to [f1].
     */
    private fun bang(
        b: Buf,
        mid: Float,
        f0: Float,
        f1: Float,
        d: Float,
        drive: Float = 4.5f,
        t0: Float = 0f,
    ) {
        hot(b, drive, 0.8f, t0) { s ->
            noise(s, "bandpass", mid, mid * 0.25f, 0.55f, 0.002f, d * 0.75f, 0.9f)
        }
        hot(b, 3.2f, 0.65f, t0) { s -> kick(s, f0, f1, 0.02f + d * 0.06f, d, 0.9f) }
    }

    private val FX: Map<String, (Buf) -> Unit> =
        mapOf(
            // --- weapons firing. Shells and rockets are bangs with weight; beams and bolts are
            // tones bent until they rasp
            // Laser Cannon: a rasping beam that falls in pitch, the snap of it switching on, and
            // the sizzle where it lands
            "laser" to
                { d ->
                    hot(d, 5f, 0.6f) { s ->
                        tone(s, "sawtooth", 1900f, 420f, 0.002f, 0.15f, 0.5f)
                        tone(s, "square", 950f, 210f, 0.002f, 0.11f, 0.3f)
                    }
                    crack(d, 0.3f, 0f, 0.008f)
                    kick(d, 260f, 90f, 0.02f, 0.08f, 0.4f)
                    grit(d, 3200f, 1800f, 1.2f, 260f, 110f, 0.004f, 0.14f, 0.12f)
                },
            // Walker Tank: a cannon. The crack, the thump of the barrel, and the breech clacking
            // shut just after
            "shell" to
                { d ->
                    crack(d, 0.9f, 0f, 0.016f)
                    bang(d, 1500f, 330f, 70f, 0.22f)
                    clang(d, 820f, 800f, 2.76f, 2.5f, 0.2f, 0.001f, 0.045f, 0.3f, 0.075f)
                    grit(d, 1700f, 800f, 0.9f, 170f, 40f, 0.004f, 0.16f, 0.25f, 0.02f)
                },
            // Striker: a quick pulse gun. Short, hard and buzzing
            "bolt" to
                { d ->
                    hot(d, 6f, 0.6f) { s ->
                        tone(s, "square", 1500f, 380f, 0.001f, 0.075f, 0.5f)
                        clang(s, 700f, 300f, 1.5f, 3f, 0.5f, 0.001f, 0.065f, 0.35f)
                    }
                    crack(d, 0.35f, 0f, 0.006f)
                    kick(d, 320f, 120f, 0.012f, 0.055f, 0.35f)
                },
            // Mobile Artillery: the heaviest gun. A long low thump, dust shaken loose, and the
            // shell whistling away
            "arty" to
                { d ->
                    crack(d, 1f, 0f, 0.03f)
                    bang(d, 1100f, 240f, 45f, 0.52f, 5.5f)
                    grit(d, 1100f, 400f, 0.8f, 110f, 14f, 0.01f, 0.5f, 0.35f, 0.05f)
                    whistle(d, 1900f, 900f, 0.05f, 0.35f, 0.07f, 0.08f)
                },
            // Missile Silo: the motor lighting with a bang, then a roar that climbs as it leaves,
            // crackling all the way
            "missile" to
                { d ->
                    crack(d, 0.7f)
                    hot(d, 3f, 0.3f) { s -> kick(s, 180f, 55f, 0.06f, 0.5f, 0.9f) }
                    hot(d, 3.5f, 0.8f) { s ->
                        noise(s, "bandpass", 320f, 1800f, 0.6f, 0.12f, 1.3f, 0.8f)
                        noise(s, "lowpass", 260f, 420f, 0.8f, 0.08f, 1.2f, 0.3f)
                    }
                    grit(d, 1400f, 3000f, 1f, 280f, 130f, 0.1f, 1.2f, 0.28f)
                },
            // Rocket Battery: three rockets off one after another, each a spit and a short tearing
            // rush, each a little higher than the last
            "rocket" to
                { d ->
                    for (i in 0 until 3) {
                        val t = i * 0.3f
                        crack(d, 0.45f, t, 0.008f)
                        hot(d, 4f, 0.7f, t) { s ->
                            noise(s, "bandpass", 700f + 90f * i, 2800f, 0.9f, 0.012f, 0.27f, 0.9f)
                        }
                        hot(d, 3f, 0.3f, t) { s -> kick(s, 280f, 110f, 0.02f, 0.1f, 0.9f) }
                        grit(d, 2400f, 3400f, 1.2f, 320f, 160f, 0.01f, 0.2f, 0.18f, t)
                    }
                },
            // Hover Tank: a flamethrower. A roar that swells rather than bangs, with the crackle of
            // what is burning
            "flame" to
                { d ->
                    hot(d, 3f, 0.7f) { s ->
                        noise(s, "bandpass", 520f, 360f, 0.5f, 0.05f, 0.45f, 0.7f)
                        noise(s, "lowpass", 240f, 170f, 0.7f, 0.06f, 0.42f, 0.5f)
                    }
                    grit(d, 1700f, 1100f, 0.9f, 200f, 100f, 0.04f, 0.45f, 0.22f)
                    noise(d, "bandpass", 2600f, 1800f, 0.8f, 0.03f, 0.3f, 0.1f)
                },
            // Giant Mech winding up: the arm through the air and its motors straining
            "fist" to
                { d ->
                    noise(d, "bandpass", 300f, 1300f, 1.4f, 0.07f, 0.12f, 0.9f)
                    hot(d, 4f, 0.3f) { s -> tone(s, "sawtooth", 110f, 300f, 0.06f, 0.1f, 0.4f) }
                    clang(d, 220f, 420f, 3.01f, 1.5f, 0.5f, 0.05f, 0.1f, 0.2f)
                },
            // ...and landing: the most crunch in the game. A blow with real weight, plate ringing,
            // and metal crumpling under it
            "punch" to
                { d ->
                    crack(d, 0.9f, 0f, 0.02f)
                    bang(d, 1700f, 260f, 55f, 0.36f, 6f)
                    clang(d, 310f, 300f, 2.76f, 5f, 0.3f, 0.001f, 0.32f, 0.4f, 0.004f)
                    clang(d, 523f, 515f, 3.53f, 3f, 0.2f, 0.001f, 0.2f, 0.25f, 0.012f)
                    grit(d, 1800f, 600f, 0.8f, 170f, 25f, 0.004f, 0.45f, 0.5f, 0.02f)
                },
            // Incendiary Launcher: a canister thumped out of a tube, hollow, with its fuse fizzing
            "fire" to
                { d ->
                    crack(d, 0.5f, 0f, 0.008f)
                    hot(d, 3f, 0.55f) { s -> kick(s, 420f, 150f, 0.03f, 0.15f, 0.8f) }
                    hot(d, 4f, 0.8f) { s ->
                        noise(s, "bandpass", 1400f, 500f, 0.6f, 0.002f, 0.11f, 0.9f)
                    }
                    noise(d, "bandpass", 700f, 600f, 4f, 0.002f, 0.1f, 1.2f)
                    grit(d, 2600f, 2000f, 1f, 130f, 60f, 0.02f, 0.3f, 0.16f)
                },
            // ...and bursting: the canister breaking, the whoomph of it catching, and the ground
            // left burning
            "burst" to
                { d ->
                    crack(d, 0.6f, 0f, 0.012f)
                    hot(d, 3.5f, 0.8f) { s ->
                        noise(s, "bandpass", 900f, 300f, 0.5f, 0.05f, 0.6f, 0.9f)
                    }
                    hot(d, 3f, 0.4f, 0.01f) { s -> kick(s, 200f, 60f, 0.06f, 0.4f, 0.9f) }
                    grit(d, 1700f, 800f, 0.7f, 170f, 40f, 0.06f, 1.1f, 0.5f)
                },
            // Plasmoid: it growls while it gathers, whines up, and lets go with a thump and a fizz
            "plasma" to
                { d ->
                    hot(d, 5f, 0.6f) { s ->
                        clang(s, 92f, 70f, 1.5f, 6f, 1.5f, 0.09f, 0.55f, 0.8f)
                        tone(s, "sawtooth", 165f, 82f, 0.1f, 0.4f, 0.3f)
                    }
                    whistle(d, 400f, 1700f, 0.1f, 0.12f, 0.18f)
                    crack(d, 0.7f, 0.1f, 0.014f)
                    bang(d, 1400f, 260f, 50f, 0.4f, 4.5f, 0.1f)
                    grit(d, 2400f, 900f, 1.5f, 280f, 80f, 0.02f, 0.4f, 0.25f, 0.1f)
                },
            // --- things being hit
            "boom1" to { d -> blast(d, 0.35f) },
            "boom2" to { d -> blast(d, 0.7f) },
            "boom3" to
                { d ->
                    blast(d, 1.25f)
                    kick(d, 90f, 30f, 0.1f, 1.2f, 0.3f, 0.02f)
                },
            // a shell on armour: plate ringing under the blow, and bits flying off it
            "clang" to
                { d ->
                    crack(d, 0.5f, 0f, 0.008f)
                    clang(d, 640f, 620f, 2.76f, 4f, 0.3f, 0.001f, 0.13f, 0.4f)
                    clang(d, 1130f, 1100f, 1.41f, 2f, 0.2f, 0.001f, 0.07f, 0.2f)
                    kick(d, 190f, 70f, 0.02f, 0.1f, 0.5f)
                    grit(d, 2200f, 900f, 1f, 220f, 60f, 0.003f, 0.13f, 0.12f)
                },
            // a bolt landing: a spit and a sputter
            "zap" to
                { d ->
                    hot(d, 6f, 0.5f) { s -> tone(s, "square", 900f, 250f, 0.001f, 0.055f, 0.4f) }
                    grit(d, 3000f, 1500f, 1.5f, 420f, 150f, 0.001f, 0.1f, 0.2f)
                    kick(d, 220f, 90f, 0.015f, 0.06f, 0.3f)
                },
            // a shield taking the shot instead: glassy, and it fizzes
            "shield" to
                { d ->
                    clang(d, 880f, 700f, 1.997f, 3f, 0.5f, 0.002f, 0.17f, 0.4f)
                    clang(d, 440f, 400f, 1.997f, 2f, 0.3f, 0.002f, 0.14f, 0.35f)
                    kick(d, 320f, 150f, 0.01f, 0.05f, 0.35f)
                    tone(d, "sine", 1760f, 1500f, 0.002f, 0.1f, 0.08f)
                    grit(d, 3400f, 2200f, 2f, 520f, 200f, 0.002f, 0.13f, 0.12f)
                },
            // a shot dodged: only the air it went through
            "whiff" to
                { d ->
                    noise(d, "bandpass", 900f, 2600f, 2.5f, 0.03f, 0.075f, 1f)
                    noise(d, "bandpass", 400f, 1200f, 1.5f, 0.03f, 0.06f, 0.4f)
                },
            // a point-defence gun stitching a missile out of the air: three spits and the pop
            "pd" to
                { d ->
                    for (i in 0 until 3) {
                        val t = i * 0.04f
                        hot(d, 6f, 0.45f, t) { s ->
                            tone(s, "square", 1300f - 120f * i, 500f, 0.001f, 0.035f, 0.5f)
                        }
                        crack(d, 0.25f, t, 0.005f)
                    }
                    crack(d, 0.4f, 0.13f, 0.01f)
                    kick(d, 240f, 80f, 0.02f, 0.1f, 0.5f, 0.13f)
                    grit(d, 2200f, 900f, 1f, 240f, 60f, 0.003f, 0.14f, 0.12f, 0.13f)
                },
            // --- things being destroyed, on top of the blast itself
            // a drone: small and electrical, a pop and a fizzle
            "pop" to
                { d ->
                    crack(d, 0.6f, 0f, 0.01f)
                    hot(d, 4f, 0.6f) { s -> kick(s, 520f, 160f, 0.02f, 0.12f, 0.8f) }
                    grit(d, 2800f, 1200f, 1.3f, 300f, 50f, 0.003f, 0.3f, 0.4f)
                    clang(d, 900f, 300f, 7.1f, 4f, 0.5f, 0.002f, 0.18f, 0.22f)
                },
            // a vehicle: its plates and parts landing round it
            "wreck" to
                { d ->
                    for ((t, f) in
                        listOf(0.06f to 410f, 0.17f to 640f, 0.3f to 350f, 0.46f to 520f)) {
                        clang(d, f, f * 0.97f, 2.76f, 3f, 0.3f, 0.001f, 0.16f, 0.2f, t)
                        kick(d, f * 0.4f, f * 0.18f, 0.015f, 0.06f, 0.22f, t)
                    }
                    grit(d, 1800f, 600f, 0.9f, 130f, 18f, 0.01f, 0.7f, 0.2f, 0.03f)
                },
            // a building: it groans, gives way, and comes down in a long slide of rubble
            "collapse" to
                { d ->
                    hot(d, 4f, 0.5f) { s ->
                        clang(s, 72f, 44f, 2.76f, 4f, 1f, 0.05f, 0.8f, 0.7f)
                        noise(s, "lowpass", 500f, 90f, 0.6f, 0.08f, 1.1f, 0.6f)
                    }
                    grit(d, 1300f, 350f, 0.7f, 150f, 9f, 0.05f, 1.5f, 0.3f, 0.05f)
                    for ((t, f) in listOf(0.22f to 300f, 0.5f to 230f, 0.85f to 190f)) {
                        kick(d, f * 0.5f, 40f, 0.03f, 0.2f, 0.3f, t)
                        clang(d, f, f * 0.95f, 2.76f, 3f, 0.3f, 0.001f, 0.2f, 0.12f, t)
                    }
                },
            // --- specials
            // Shockwave: the Mech hitting the ground. The slam, the ground rolling outward, and its
            // own frame ringing
            "shock" to
                { d ->
                    crack(d, 1f, 0f, 0.03f)
                    hot(d, 6f, 0.8f) { s ->
                        noise(s, "bandpass", 900f, 150f, 0.5f, 0.004f, 0.8f, 0.9f)
                    }
                    hot(d, 4f, 0.75f) { s -> kick(s, 190f, 32f, 0.07f, 1.0f, 1f) }
                    grit(d, 800f, 250f, 0.7f, 130f, 10f, 0.02f, 1.0f, 0.5f, 0.04f)
                    clang(d, 180f, 170f, 2.76f, 3f, 0.2f, 0.002f, 0.5f, 0.25f)
                    whistle(d, 420f, 130f, 0.02f, 0.5f, 0.08f, 0.03f)
                },
            // the orbital strike on its way down: a whine and a growl that climb, with the air
            // starting to spit faster and faster
            "charge" to
                { d ->
                    hot(d, 4f, 0.5f) { s ->
                        tone(s, "sawtooth", 55f, 220f, 0.66f, 0.1f, 0.35f)
                        clang(s, 110f, 880f, 1.5f, 4f, 1f, 0.66f, 0.1f, 0.25f)
                    }
                    whistle(d, 240f, 3200f, 0.64f, 0.12f, 0.1f)
                    grit(d, 2200f, 4000f, 1.5f, 22f, 360f, 0.64f, 0.12f, 0.2f)
                },
            // ...and landing: the biggest thing in the game. Two blasts on top of each other, a
            // tone that falls through the floor, and rubble for two seconds
            "orbital" to
                { d ->
                    crack(d, 1f, 0f, 0.03f)
                    hot(d, 6.5f, 0.9f) { s ->
                        noise(s, "bandpass", 1800f, 160f, 0.5f, 0.004f, 2.2f, 1f)
                    }
                    hot(d, 5f, 0.45f) { s ->
                        noise(s, "bandpass", 2600f, 500f, 0.6f, 0.004f, 1.2f, 0.9f)
                    }
                    hot(d, 4f, 0.6f) { s -> kick(s, 220f, 30f, 0.09f, 2.0f, 1f) }
                    blast(d, 1f, 0.13f)
                    hot(d, 4f, 0.3f) { s -> clang(s, 82f, 60f, 1.5f, 5f, 1f, 0.01f, 1.2f, 0.6f) }
                    grit(d, 1800f, 300f, 0.7f, 220f, 8f, 0.03f, 2.4f, 0.9f, 0.08f)
                    noise(d, "bandpass", 3200f, 1200f, 0.8f, 0.02f, 1.4f, 0.25f)
                },
            // stunned by the strike's pulse: electrics shorting, falling away to nothing
            "emp" to
                { d ->
                    hot(d, 6f, 0.45f) { s ->
                        tone(s, "square", 1400f, 120f, 0.002f, 0.3f, 0.4f)
                        clang(s, 240f, 90f, 7.1f, 6f, 0.5f, 0.002f, 0.3f, 0.3f)
                    }
                    grit(d, 2800f, 1200f, 2f, 320f, 40f, 0.002f, 0.36f, 0.26f)
                },
            // a repair in progress: the spit of a welder, hardly there
            "heal" to
                { d ->
                    grit(d, 4200f, 3200f, 2.5f, 520f, 300f, 0.01f, 0.13f, 0.3f)
                    tone(d, "sine", 660f, 880f, 0.02f, 0.1f, 0.08f)
                },
            // through a teleporter: zipped away downward, then a thump and a bloom of tone where it
            // comes out
            "warp" to
                { d ->
                    hot(d, 4f, 0.5f) { s ->
                        clang(s, 1200f, 150f, 2.01f, 5f, 0.5f, 0.002f, 0.22f, 0.5f)
                    }
                    whistle(d, 3000f, 400f, 0.005f, 0.2f, 0.08f)
                    kick(d, 180f, 60f, 0.03f, 0.2f, 0.6f, 0.2f)
                    clang(d, 330f, 660f, 2f, 2f, 0.2f, 0.01f, 0.26f, 0.25f, 0.2f)
                    grit(d, 2600f, 1600f, 1.5f, 320f, 80f, 0.005f, 0.2f, 0.12f, 0.2f)
                },
            // an upgrade fitted: three turns of a ratchet, each tighter, and it powers up
            "upgrade" to
                { d ->
                    for (i in 0 until 3) {
                        knock(d, 500f + 140f * i, 0.4f, i * 0.07f, 0.03f)
                        clang(
                            d,
                            1400f + 300f * i,
                            1350f + 300f * i,
                            2.76f,
                            2f,
                            0.2f,
                            0.001f,
                            0.03f,
                            0.1f,
                            i * 0.07f,
                        )
                    }
                    hot(d, 4f, 0.25f, 0.2f) { s ->
                        tone(s, "sawtooth", 110f, 440f, 0.18f, 0.1f, 0.35f)
                    }
                    ping(d, 523f, 0.3f, 0.2f, 0.36f, 0.8f)
                    ping(d, 784f, 0.45f, 0.2f, 0.43f, 0.8f)
                },
            // Overshield going up: a hum that swells and closes over the tank with a glassy edge
            "shieldup" to
                { d ->
                    hot(d, 3.5f, 0.4f) { s -> tone(s, "sawtooth", 90f, 180f, 0.16f, 0.2f, 0.4f) }
                    clang(d, 440f, 880f, 1.997f, 2.5f, 0.4f, 0.15f, 0.3f, 0.3f)
                    whistle(d, 800f, 2600f, 0.16f, 0.12f, 0.06f)
                    grit(d, 3600f, 2600f, 2f, 380f, 160f, 0.1f, 0.3f, 0.1f)
                },
            // the Mech walking: weight coming down, a joint clanking, grit under the foot
            "step" to
                { d ->
                    crack(d, 0.35f, 0f, 0.008f)
                    bang(d, 1000f, 280f, 70f, 0.15f, 4f)
                    clang(d, 420f, 400f, 2.76f, 2f, 0.2f, 0.001f, 0.06f, 0.25f, 0.01f)
                    grit(d, 1300f, 600f, 1f, 150f, 50f, 0.004f, 0.1f, 0.3f, 0.015f)
                },
            // --- the battle saying something
            // something delivered and standing ready: it sets down, a catch closes, two notes going
            // up
            "ready" to
                { d ->
                    knock(d, 520f, 0.45f)
                    ping(d, 392f, 0.28f, 0.3f, 0.02f)
                    ping(d, 587f, 0.38f, 0.3f, 0.1f)
                    noise(d, "bandpass", 900f, 3200f, 2f, 0.04f, 0.2f, 0.1f, 0.02f)
                },
            // a station taken: a heavy latch going home, then three notes up
            "capture" to
                { d ->
                    crack(d, 0.5f, 0f, 0.01f)
                    hot(d, 4f, 0.55f) { s -> kick(s, 300f, 90f, 0.03f, 0.16f, 0.8f) }
                    clang(d, 300f, 290f, 2.76f, 3f, 0.2f, 0.001f, 0.12f, 0.3f)
                    listOf(392f, 494f, 587f).forEachIndexed { i, f ->
                        ping(d, f, 0.55f, 0.36f, 0.07f + i * 0.09f, 0.8f)
                    }
                },
            // a station lost: the latch letting go, and three notes down
            "lost" to
                { d ->
                    knock(d, 420f, 0.4f, 0f, 0.06f)
                    listOf(330f, 262f, 196f).forEachIndexed { i, f ->
                        ping(d, f, 0.5f, 0.34f, 0.04f + i * 0.12f, 0.85f)
                    }
                    hot(d, 5f, 0.1f, 0.28f) { s ->
                        tone(s, "sawtooth", 98f, 82f, 0.02f, 0.3f, 0.4f)
                    }
                },
            // a klaxon: two rasping hoots
            "alarm" to
                { d ->
                    for (i in 0 until 2) {
                        val t = i * 0.3f
                        hot(d, 5f, 0.5f, t) { s ->
                            tone(s, "sawtooth", 620f, 470f, 0.02f, 0.24f, 0.4f)
                            tone(s, "square", 310f, 235f, 0.02f, 0.22f, 0.25f)
                        }
                        noise(d, "bandpass", 620f, 470f, 5f, 0.02f, 0.22f, 0.4f, t)
                    }
                },
            "win" to
                { d ->
                    hot(d, 4f, 0.5f) { s -> kick(s, 150f, 55f, 0.04f, 0.3f, 0.8f) }
                    listOf(262f, 330f, 392f, 523f, 659f).forEachIndexed { i, f ->
                        ping(d, f, 1.4f, 0.3f, i * 0.13f, 0.7f)
                        tone(d, "sine", f / 2, f / 2, 0.03f, 1.1f, 0.1f, i * 0.13f)
                    }
                    clang(d, 1046f, 1046f, 2f, 1.5f, 0.1f, 0.002f, 1.2f, 0.1f, 0.52f)
                },
            "lose" to
                { d ->
                    listOf(262f, 233f, 196f, 131f).forEachIndexed { i, f ->
                        ping(d, f, 1.2f, 0.34f, i * 0.24f, 0.75f)
                    }
                    hot(d, 5f, 0.16f, 0.72f) { s -> kick(s, 150f, 45f, 0.08f, 0.9f, 0.9f) }
                    grit(d, 800f, 300f, 0.7f, 60f, 8f, 0.02f, 0.9f, 0.25f, 0.75f)
                },
            // --- fingers and buttons: switches on a console. Dry, close, and each with a knock you
            // could feel
            "tick" to { d -> knock(d, 1800f, 0.5f, 0f, 0.022f) },
            "click" to
                { d ->
                    knock(d, 950f, 0.8f)
                    clang(d, 1900f, 1800f, 2.76f, 1.5f, 0.1f, 0.0008f, 0.02f, 0.14f)
                },
            "select" to
                { d ->
                    knock(d, 1200f, 0.6f, 0f, 0.03f)
                    ping(d, 880f, 0.09f, 0.3f, 0.004f, 0.6f)
                },
            // an order to move: two knocks, the second higher, like a counter being set down and
            // slid
            "order" to
                { d ->
                    knock(d, 800f, 0.6f, 0f, 0.03f)
                    knock(d, 1100f, 0.6f, 0.06f, 0.04f)
                    ping(d, 660f, 0.06f, 0.2f, 0.004f, 0.6f)
                    ping(d, 990f, 0.1f, 0.22f, 0.064f, 0.6f)
                },
            // an order to attack: a weapon being racked. A ratchet, then the bolt going home, low
            // and hard
            "attack" to
                { d ->
                    crack(d, 0.6f, 0f, 0.008f)
                    grit(d, 2000f, 1200f, 1f, 420f, 220f, 0.002f, 0.045f, 0.5f)
                    hot(d, 5f, 0.7f, 0.05f) { s ->
                        kick(s, 520f, 200f, 0.012f, 0.07f, 0.7f)
                        tone(s, "square", 247f, 200f, 0.002f, 0.09f, 0.2f)
                    }
                    crack(d, 0.5f, 0.05f, 0.008f)
                    clang(d, 330f, 320f, 2.76f, 3f, 0.2f, 0.001f, 0.1f, 0.35f, 0.05f)
                },
            // something bought or placed: a catch, and coin-bright metal after it
            "buy" to
                { d ->
                    knock(d, 760f, 0.7f, 0f, 0.05f)
                    grit(d, 2400f, 1600f, 1.2f, 380f, 200f, 0.002f, 0.04f, 0.25f, 0.01f)
                    ping(d, 1046f, 0.12f, 0.3f, 0.05f, 0.9f)
                    ping(d, 1568f, 0.24f, 0.3f, 0.1f, 0.9f)
                },
            // not allowed: two flat buzzes, the second lower
            "deny" to
                { d ->
                    for ((t, f) in listOf(0f to 233f, 0.1f to 185f)) {
                        hot(d, 6f, 0.5f, t) { s ->
                            tone(s, "square", f, f * 0.86f, 0.003f, 0.08f, 0.5f)
                            tone(s, "sawtooth", f * 2.02f, f * 1.74f, 0.003f, 0.07f, 0.25f)
                        }
                        crack(d, 0.25f, t, 0.006f)
                    }
                },
            // the turn committed: a big lever thrown, power running up, and it locking in
            "execute" to
                { d ->
                    crack(d, 0.7f, 0f, 0.012f)
                    bang(d, 1300f, 300f, 60f, 0.4f, 5f)
                    clang(d, 392f, 392f, 2.76f, 3f, 0.2f, 0.001f, 0.25f, 0.3f, 0.005f)
                    whistle(d, 300f, 2400f, 0.25f, 0.1f, 0.12f, 0.06f)
                    hot(d, 4f, 0.25f, 0.06f) { s ->
                        tone(s, "sawtooth", 165f, 660f, 0.26f, 0.08f, 0.35f)
                    }
                    crack(d, 0.6f, 0.33f, 0.01f)
                    hot(d, 4f, 0.5f, 0.33f) { s -> kick(s, 420f, 150f, 0.015f, 0.1f, 0.8f) }
                    clang(d, 620f, 600f, 2.76f, 2.5f, 0.2f, 0.001f, 0.08f, 0.25f, 0.33f)
                },
        )

    /**
     * How much room an effect is heard in: echo strength, and seconds of tail. Buttons are close
     * and dry; weapons get a short slap off the ground and no more, because a tail that hangs on is
     * what turns a hard sound soft; only the big blasts are allowed to roll.
     */
    private fun room(name: String) =
        when (name) {
            "tick",
            "click",
            "select",
            "order",
            "attack",
            "buy",
            "deny" -> 0.06f to 0.15f
            "boom3",
            "orbital",
            "shock",
            "collapse",
            "arty",
            "missile" -> 0.24f to 0.9f
            "boom1",
            "boom2",
            "burst",
            "punch",
            "wreck",
            "charge",
            "plasma" -> 0.2f to 0.6f
            "ready",
            "capture",
            "lost",
            "alarm",
            "win",
            "lose",
            "upgrade",
            "shieldup",
            "warp" -> 0.2f to 0.7f
            "execute" -> 0.14f to 0.4f
            else -> 0.14f to 0.35f
        }

    /**
     * How loud each effect's loudest moment is, of full scale: set here on purpose, so that a
     * button is never louder than a gun and a gun never louder than the sky falling.
     */
    private fun level(name: String) =
        when (name) {
            "orbital",
            "shock",
            "punch",
            "arty" -> 0.85f
            "boom3",
            "plasma" -> 0.8f
            "boom2",
            "shell",
            "missile" -> 0.74f
            "rocket" -> 0.68f
            "boom1" -> 0.64f
            "burst" -> 0.64f
            "clang" -> 0.62f
            "laser",
            "fire",
            "wreck",
            "execute",
            "win" -> 0.58f
            "bolt",
            "pop",
            "capture",
            "charge",
            "warp",
            "pd",
            "lose" -> 0.52f
            "collapse" -> 0.55f
            "flame",
            "step",
            "fist",
            "zap",
            "alarm",
            "lost",
            "upgrade",
            "shieldup" -> 0.44f
            "shield",
            "ready",
            "emp" -> 0.38f
            "attack",
            "deny" -> 0.34f
            "whiff",
            "buy",
            "order" -> 0.28f
            "select",
            "click" -> 0.24f
            "heal" -> 0.16f
            "tick" -> 0.13f
            else -> 0.5f
        }

    /**
     * Puts a sound in a room: a few first echoes off near walls, then a tail that loses its top end
     * as it dies.
     */
    private fun space(x: FloatArray, n: Int, wet: Float, tail: Float): FloatArray {
        val out = FloatArray(n + (tail * RATE).toInt() + RATE / 20)
        val rev = FloatArray(out.size)
        for ((ms, g) in
            listOf(11f to 0.5f, 17f to 0.38f, 23f to 0.3f, 31f to 0.22f, 43f to 0.15f)) {
            val dl = (ms * RATE / 1000).toInt()
            for (i in 0 until n) rev[i + dl] += x[i] * g
        }
        for (len in
            intArrayOf(
                809,
                919,
                1031,
                1153,
            )) { // four echoes that feed back into themselves, each a different length so they
            // never line up
            val buf = FloatArray(len)
            val g = 10f.pow(-3f * len / (tail * RATE))
            var lp = 0f
            var k = 0
            for (i in out.indices) {
                val y = buf[k]
                lp += (y - lp) * 0.62f
                buf[k] = (if (i < n) x[i] else 0f) + lp * g
                rev[i] += y * 0.25f
                if (++k == len) k = 0
            }
        }
        for (len in intArrayOf(163, 401)) {
            val buf = FloatArray(len)
            var k = 0
            for (i in out.indices) {
                val v = buf[k]
                val y = v - 0.5f * rev[i]
                buf[k] = rev[i] + 0.5f * y
                rev[i] = y
                if (++k == len) k = 0
            }
        } // smear the echoes into a wash
        for (i in out.indices) out[i] = (if (i < n) x[i] else 0f) + rev[i] * wet
        return out
    }

    val names: Set<String>
        get() = FX.keys

    /**
     * An effect in its room, with anything too low to hear taken out (it only eats headroom), and
     * set to its level. The roughness is all made further up, on purpose and on single layers;
     * nothing here is ever pushed past full scale, because that flattens the whole sound at once
     * and is heard as a fault.
     */
    private fun shaped(name: String): Pair<FloatArray, Int> {
        val b = Buf()
        FX.getValue(name)(b)
        val (wet, tail) = room(name)
        val x = space(b.f, b.end, wet, tail)
        var px = 0f
        var py = 0f
        for (i in x.indices) {
            val y = x[i] - px + 0.988f * py
            px = x[i]
            py = y
            x[i] = y
        }
        val peak = x.maxOf { abs(it) }
        if (peak > 0f) {
            val g = level(name) / peak
            for (i in x.indices) x[i] *= g
        }
        return x to b.end
    }

    /**
     * For checking: how loud an effect's loudest moment is before the last gentle squeeze. Anything
     * near or over 1 comes out distorted.
     */
    internal fun drive(name: String): Float = shaped(name).first.maxOf { abs(it) }

    /**
     * One effect as 16-bit samples at [RATE], one channel: in its room, with the fizz taken off the
     * top, and faded out at the very end.
     */
    fun render(name: String): ShortArray {
        val (x, body) = shaped(name)
        var n = x.size
        while (n > body && abs(x[n - 1]) < 0.003f) n-- // drop the part of the tail nobody can hear
        var a = 0f
        var c = 0f
        val fade = RATE / 25
        // twice through a gentle low-pass: what is left above 7 kHz at this sample rate is mostly
        // edge, not sound
        return ShortArray(n) { i ->
            a += (x[i] - a) * 0.74f
            c += (a - c) * 0.74f
            (tanh(c) * 0.92f * 32767 * (if (n - i < fade) (n - i).toFloat() / fade else 1f))
                .toInt()
                .toShort()
        }
    }
}
