package io.github.lionblaze55.countermand.core.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** Every effect comes out as real sound: not silent, not stuck at full blast, a sensible length, and ending quietly. */
class SoundsTest {
    @Test fun everyEffectIsAudibleAndEnds() {
        for (name in Sounds.names) {
            val s = Sounds.render(name); val secs = s.size.toFloat() / Sounds.RATE
            val rms = sqrt(s.sumOf { (it / 32768.0) * (it / 32768.0) } / s.size); val peak = s.maxOf { abs(it.toInt()) } / 32768.0
            val tail = s.takeLast(Sounds.RATE / 100).maxOf { abs(it.toInt()) } / 32768.0
            assertTrue("$name is ${secs}s long", secs in 0.02f..3.5f)
            assertTrue("$name is too quiet (peak $peak)", peak > 0.03); assertTrue("$name is flat out (rms $rms)", rms < 0.6)
            assertTrue("$name ends with a click (tail $tail)", tail < 0.02)
        }
        // what makes sound crackle: being driven past full scale so its peaks are flattened, and leaps from one sample to the next
        for (name in Sounds.names) { val x = Sounds.render(name); val hot = x.count { abs(it.toInt()) > 0.8 * 32767 } * 100.0 / x.size; val jump = (1 until x.size).maxOf { abs(x[it] - x[it - 1]) } / 32768.0; val drive = Sounds.drive(name)
            println("DIAG %-8s loudest %.2f, over 80%% of full scale %.1f%% of the time, biggest leap %.2f".format(name, drive, hot, jump))
            assertTrue("$name is driven too hard ($drive): its peaks would be flattened", drive <= 0.86f)
            assertTrue("$name leaps ${"%.2f".format(jump)} of full scale between two samples: that is a click", jump < 0.2)
            assertTrue("$name starts with a click", abs(x[0].toInt()) < 400) }
        println("${Sounds.names.size} effects, " + Sounds.names.joinToString { "$it ${"%.2f".format(Sounds.render(it).size.toFloat() / Sounds.RATE)}s" })
    }

    /** Both loops of the score are the same length, loud enough, not clipped flat, and join up without a click. */
    @Test fun theScoreLoops() {
        for ((name, loop) in listOf("calm" to Music.calm(), "heat" to Music.heat())) {
            assertTrue("$name is ${loop.size} samples", loop.size == Music.LENGTH)
            val rms = sqrt(loop.sumOf { (it / 32768.0) * (it / 32768.0) } / loop.size); val peak = loop.maxOf { abs(it.toInt()) } / 32768.0
            val seam = abs(loop.first() - loop.last()) / 32768.0; val jumps = (1 until loop.size).maxOf { abs(loop[it] - loop[it - 1]) } / 32768.0
            println("$name: ${loop.size / Sounds.RATE}s, rms ${"%.3f".format(rms)}, peak ${"%.2f".format(peak)}, seam ${"%.3f".format(seam)}, biggest step ${"%.2f".format(jumps)}")
            assertTrue("$name is too quiet", rms > 0.04); assertTrue("$name is crushed", rms < 0.5); assertTrue("$name clips", peak <= 0.86)
            assertTrue("$name clicks where it loops", seam <= jumps)
        }
    }
}
