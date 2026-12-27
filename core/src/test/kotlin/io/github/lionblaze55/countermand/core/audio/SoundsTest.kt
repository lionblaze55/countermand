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
        println("${Sounds.names.size} effects, " + Sounds.names.joinToString { "$it ${"%.2f".format(Sounds.render(it).size.toFloat() / Sounds.RATE)}s" })
    }
}
