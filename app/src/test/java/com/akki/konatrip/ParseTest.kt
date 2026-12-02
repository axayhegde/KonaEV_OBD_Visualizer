package com.akki.konatrip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseTest {
    @Test
    fun multiFrameBmsReply() {
        // 220101 reply shaped like the car's: SoC byte 4 = 0x99 (76.5 %), current 0xFF9C (-10 A), voltage 0x0E10 (360 V)
        val data = ByteArray(59).also {
            it[4] = 0x99.toByte(); it[10] = 0xFF.toByte(); it[11] = 0x9C.toByte(); it[12] = 0x0E; it[13] = 0x10
        }
        val hex = "620101" + data.joinToString("") { "%02X".format(it) }
        val frames = listOf(hex.take(12)) + hex.drop(12).chunked(14)
        val raw = "03E\r" + frames.mapIndexed { i, c -> "${(i % 16).toString(16).uppercase()}:$c" }.joinToString("\r") + "\r\r>"
        val c = Kona.apply(CarData(), "220101", Elm.parse(raw)!!)
        assertEquals(76.5, c.socBms!!, 1e-9)
        assertEquals(-10.0, c.current!!, 1e-9)
        assertEquals(360.0, c.voltage!!, 1e-9)
        assertEquals(-3.6, c.powerKw!!, 1e-9)
        assertNull(Elm.parse("NO DATA\r\r>"))
    }

    @Test
    fun tripSummary() {
        // 1 km due north at 36 km/h drawing 10 kW for 100 s
        val s = (0..100).map { i -> Sample(i * 1000L, 12.0 + i * 0.0000899, 77.0, 900.0, 36.0, 80.0, 10.0, 25.0, Double.NaN, Double.NaN, 28.0) }
        val t = summarize(0, s)
        assertEquals(1.0, t.km, 0.01)
        assertEquals(10.0 * 100 / 3600, t.kwh, 1e-6)
        assertEquals(TripSummary.parse(t.line()), t)
    }

    @Test
    fun oldLogsLoadAndNewColumnsRoundTrip() {
        val old = "t,lat,lon,kmh,outC\n5,12.9,77.6,40,28"
        val l = old.lines(); val a = Sample.parse(l[1], l[0].split(','))
        assertEquals(28.0, a.outC, 1e-9)
        assertTrue(a.tp.all { it.isNaN() } && a.soh.isNaN())
        val s = Sample(7L, outC = 30.0, inC = 24.0, tp = listOf(36.0, 36.2, 34.8, 35.0), tt = listOf(30.0, 31.0, 29.0, 29.0), soh = 96.4)
        val b = Sample.parse(s.csv(), Sample.HEADER.split(','))
        assertEquals(s.tp, b.tp); assertEquals(s.tt, b.tt); assertEquals(96.4, b.soh, 1e-9); assertEquals(24.0, b.inC, 1e-9)
    }
}
