package com.akki.konatrip

import org.junit.Assert.assertEquals
import org.junit.Test

class TrimTest {
    @Test fun dropsParkedTail() {
        // 20 min driving at 30 km/h, then 30 min parked with the BMS still answering
        val drive = (0 until 1200).map { Sample(it * 1000L, kmh = 30.0, odo = 100 + it / 120.0) }
        val parked = (1200 until 3000).map { Sample(it * 1000L, kmh = 0.0, odo = drive.last().odo) }
        val t = trimIdleTail(drive + parked)
        assertEquals(1199_000L + 30_000, t.last().t)
        assertEquals(drive, trimIdleTail(drive))
    }
}
