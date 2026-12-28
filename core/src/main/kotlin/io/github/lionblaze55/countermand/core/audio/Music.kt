/*
 * The score: dark synth in D minor, worked out as numbers like the sound effects. It is two loops of the same
 * length that play together. "calm" is what you plan to: slow detuned pads, a low drone, a distant kick and a
 * few echoing notes. "heat" comes up over it while a turn plays out: a distorted sixteenth-note bass, drums,
 * and a harsh two-note stab. The platform plays both in step and turns heat up and down.
 */
package io.github.lionblaze55.countermand.core.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

object Music {
    const val BPM = 96
    private const val STEP = 60.0 / BPM / 4 // a sixteenth note, in seconds
    private const val BARS = 8
    /** Samples in one loop (20 seconds at 96 beats a minute). */
    val LENGTH = (Sounds.RATE * STEP * 16 * BARS).toInt()
    // D minor, eight bars: the root of each bar and the notes of its chord
    private val PADS =
        listOf(
            38 to intArrayOf(57, 62, 65, 69),
            38 to intArrayOf(57, 60, 65, 69),
            34 to intArrayOf(58, 62, 65, 70),
            34 to intArrayOf(57, 62, 65, 70),
            41 to intArrayOf(57, 60, 65, 72),
            36 to intArrayOf(55, 60, 64, 67),
            31 to intArrayOf(58, 62, 67, 70),
            33 to intArrayOf(57, 61, 64, 69),
        )

    private fun hz(n: Int) = (440.0 * 2.0.pow((n - 69) / 12.0)).toFloat()

    private const val R = Sounds.RATE

    /**
     * A loop being written. Anything that runs off the end carries on from the start, so the loop
     * has no seam.
     */
    private class Tape {
        val f = FloatArray(LENGTH)

        fun add(i: Int, v: Float) {
            f[((i % LENGTH) + LENGTH) % LENGTH] += v
        }
    }

    private fun at(bar: Int, step: Int) = ((bar * 16 + step) * STEP * R).toInt()

    private fun saw(ph: Double) = (2 * (ph - Math.floor(ph)) - 1).toFloat()

    /** A low-pass filter with a peak at its cutoff, safe to sweep. */
    private class Lp(var q: Float = 0.7f) {
        private var lo = 0f
        private var band = 0f

        fun run(x: Float, cutoff: Float): Float {
            val f = (2 * sin(PI * min(cutoff, R * 0.22f) / R)).toFloat()
            lo += f * band
            val hi = x - lo - band / q
            band += f * hi
            return lo
        }
    }

    /**
     * Three saws slightly out of tune with each other, opened and closed by a slow filter: one note
     * of a pad.
     */
    private fun pad(t: Tape, i0: Int, f: Float, secs: Float, pk: Float, open: Float) {
        val n = (secs * 1.15f * R).toInt()
        val lp = Lp(0.9f)
        var a = 0.0
        var b = 0.3
        var c = 0.7
        for (i in 0 until n) {
            val u = i.toFloat() / (secs * R)
            a += f * 0.9948 / R
            b += f.toDouble() / R
            c += f * 1.0046 / R
            val cut =
                if (u < 0.5f) 240 + (open - 240) * u * 2 else open + (220 - open) * (u - 0.5f) * 2
            val g = if (u < 0.35f) u / 0.35f else max(0f, 1 - (u - 0.35f) / 0.8f)
            t.add(i0 + i, lp.run((saw(a) + saw(b) + saw(c)) / 3, cut) * g * pk)
        }
    }

    private fun kick(t: Tape, i0: Int, pk: Float, hard: Boolean) {
        val n = (0.32f * R).toInt()
        var ph = 0.0
        for (i in 0 until n) {
            val s = i.toFloat() / R
            val f = 38 + 92 * exp(-s / 0.045f)
            ph += f.toDouble() / R
            var v = sin(2 * PI * ph).toFloat() * exp(-s / 0.09f)
            if (hard) v = tanh(v * 2.2f) * 0.8f
            t.add(i0 + i, (v + (if (s < 0.004f) 0.5f * (1 - s / 0.004f) else 0f)) * pk)
        }
    }

    private fun hit(t: Tape, i0: Int, pk: Float, snare: Boolean, r: Random) {
        val d = if (snare) 0.19f else 0.04f
        val n = (d * 4 * R).toInt()
        var lo = 0f
        var ph = 0.0
        for (i in 0 until n) {
            val s = i.toFloat() / R
            val x = r.nextFloat() * 2 - 1
            lo += (x - lo) * (if (snare) 0.25f else 0.85f)
            var v = (if (snare) lo else x - lo) * exp(-s / d)
            if (snare) {
                ph += (190 - 60 * min(1f, s / 0.05f)).toDouble() / R
                v += sin(2 * PI * ph).toFloat() * exp(-s / 0.07f) * 0.6f
            }
            t.add(i0 + i, v * pk)
        }
    }

    /**
     * One note of the driving bass: a saw and a square an octave down, snapped shut by a filter and
     * pushed into distortion.
     */
    private fun bass(t: Tape, i0: Int, f: Float, pk: Float, secs: Float) {
        val n = (secs * R).toInt()
        val lp = Lp(0.28f)
        var a = 0.0
        var b = 0.0
        for (i in 0 until n) {
            val s = i.toFloat() / R
            a += f.toDouble() / R
            b += f / 2.0 / R
            val raw = saw(a) * 0.7f + (if (b - Math.floor(b) < 0.5) 0.45f else -0.45f)
            val v = tanh(lp.run(raw, 110 + 1500 * exp(-s / 0.07f)) * 2.6f)
            t.add(i0 + i, v * pk * min(1f, s / 0.003f) * exp(-s / (secs * 0.6f)))
        }
    }

    /** A harsh stab: two detuned squares a tritone apart that drop in pitch as they die. */
    private fun stab(t: Tape, i0: Int, f: Float, pk: Float) {
        val n = (0.5f * R).toInt()
        var a = 0.0
        var b = 0.0
        val lp = Lp(0.5f)
        for (i in 0 until n) {
            val s = i.toFloat() / R
            val bend = 1 - 0.04f * min(1f, s / 0.3f)
            a += f * bend * 1.004 / R
            b += f * bend * 1.4142 / R
            val raw =
                (if (a - Math.floor(a) < 0.5) 1f else -1f) +
                    (if (b - Math.floor(b) < 0.35) 0.8f else -0.8f)
            t.add(
                i0 + i,
                tanh(lp.run(raw, 700 + 2600 * exp(-s / 0.12f)) * 1.8f) * pk * exp(-s / 0.16f),
            )
        }
    }

    private fun blip(t: Tape, i0: Int, f: Float, pk: Float) {
        val n = (0.5f * R).toInt()
        var ph = 0.0
        for (i in 0 until n) {
            val s = i.toFloat() / R
            ph += f.toDouble() / R
            val x = (ph - Math.floor(ph)).toFloat()
            t.add(i0 + i, (1 - 4 * abs(x - 0.5f)) * pk * exp(-s / 0.14f))
        }
    }

    /** Echoes that fall away, run twice round the loop so the end's echoes land on the start. */
    private fun echo(t: Tape, steps: Float, feedback: Float, mix: Float) {
        val d = (steps * STEP * R).toInt()
        val wet = FloatArray(LENGTH)
        repeat(2) {
            for (i in 0 until LENGTH) {
                val j = ((i - d) % LENGTH + LENGTH) % LENGTH
                wet[i] = (t.f[j] + wet[j]) * feedback
            }
        }
        for (i in 0 until LENGTH) t.f[i] += wet[i] * mix
    }

    /** Pulls a loop down on every kick and lets it swell back: the pumping that makes it push. */
    private fun duck(t: Tape, kicks: List<Int>, depth: Float) {
        val g = FloatArray(LENGTH) { 1f }
        for (k in kicks) for (i in 0 until (0.3f * R).toInt()) {
            val j = (k + i) % LENGTH
            g[j] = min(g[j], 1 - depth * exp(-i.toFloat() / R / 0.09f))
        }
        for (i in 0 until LENGTH) t.f[i] *= g[i]
    }

    private fun finish(t: Tape, gain: Float): ShortArray {
        var peak = 0.001f
        for (v in t.f) peak = max(peak, abs(v))
        val k = gain / max(peak, 0.5f)
        return ShortArray(LENGTH) { (tanh(t.f[it] * k * 1.2f) * 0.85f * 32767).toInt().toShort() }
    }

    /** The planning loop. */
    fun calm(): ShortArray {
        val pads = Tape()
        val rest = Tape()
        for ((bar, p) in PADS.withIndex()) {
            for (k in p.second) pad(pads, at(bar, 0), hz(k), (STEP * 16).toFloat(), 0.16f, 620f)
            pad(pads, at(bar, 0), hz(p.first), (STEP * 16).toFloat(), 0.42f, 420f)
            kick(rest, at(bar, 0), 0.5f, false)
            kick(rest, at(bar, 10), 0.36f, false)
            // a few high notes from the chord, every other bar, left to echo
            if (bar % 2 == 1)
                for ((n, s) in listOf(2, 6, 11).withIndex()) blip(
                    rest,
                    at(bar, s),
                    hz(p.second[(bar + n) % 4] + 12),
                    0.1f,
                )
        }
        echo(pads, 3f, 0.32f, 0.5f)
        echo(rest, 3f, 0.45f, 0.7f)
        for (i in 0 until LENGTH) pads.f[i] += rest.f[i]
        return finish(pads, 0.8f)
    }

    /** The loop that comes up while a turn plays out. */
    fun heat(): ShortArray {
        val low = Tape()
        val drums = Tape()
        val top = Tape()
        val r = Random(7)
        val kicks = ArrayList<Int>()
        for ((bar, p) in PADS.withIndex()) for (s in 0 until 16) {
            val i = at(bar, s)
            // bass on every sixteenth except where the kick wants the room; it jumps an octave or a
            // fifth to keep moving
            if (s % 4 != 0)
                bass(
                    low,
                    i,
                    hz(
                        p.first +
                            (if (s == 14) 7
                            else if (s % 8 == 6) 12 else if (s == 11 && bar % 4 == 3) 6 else 0)
                    ),
                    if (s % 2 == 0) 0.55f else 0.4f,
                    (STEP * 0.95).toFloat(),
                )
            if (s % 4 == 0) {
                kick(drums, i, 0.95f, true)
                kicks.add(i)
            }
            if (s == 4 || s == 12) hit(drums, i, 0.42f, true, r)
            if (s % 2 == 1) hit(drums, i, if (s % 4 == 3) 0.16f else 0.1f, false, r)
            if (bar % 2 == 1 && s == 15) hit(drums, i, 0.3f, true, r)
            if ((s == 0 || s == 3 || s == 10) && bar % 2 == 0) stab(top, i, hz(p.first + 24), 0.2f)
            if (bar == 7 && s >= 12) stab(top, i, hz(p.first + 24 + (s - 12)), 0.17f)
        }
        duck(low, kicks, 0.75f)
        echo(top, 3f, 0.4f, 0.6f)
        for (i in 0 until LENGTH) low.f[i] += drums.f[i] + top.f[i]
        return finish(low, 0.85f)
    }
}
