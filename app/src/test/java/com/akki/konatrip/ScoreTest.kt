package com.akki.konatrip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreTest {
    /** Cruise, one hard launch 0→60 km/h in 6 s at 80 kW, cruise; sampled every [ms]. */
    private fun drive(ms: Long) = (0 until (300_000 / ms).toInt()).map { i ->
        val t = i * ms; val sec = t / 1000.0
        val kmh = when { sec < 100 -> 40.0; sec < 110 -> 0.0; sec < 116 -> (sec - 110) * 10; else -> 60.0 }
        Sample(t, lat = 12.9 + sec * 0.00005, lon = 77.6, kmh = kmh, kw = if (sec in 110.0..116.0) 80.0 else 8.0)
    }

    @Test fun hardLaunchCountsAtAnySampleRate() {
        for (ms in listOf(1000L, 355L)) {
            val s = summarize(0, drive(ms))
            assertEquals("samples every $ms ms", 1, s.hardAccel)
            assertTrue("score ${s.score} at $ms ms", s.score < 90)
        }
    }
}
