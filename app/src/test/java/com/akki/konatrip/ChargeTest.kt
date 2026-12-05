package com.akki.konatrip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeTest {
    @Test fun missedChargeOnlyWhenNotWatching() {
        assertTrue(ChargeLog.missed(40.0, 80.0, false))
        assertFalse(ChargeLog.missed(40.0, 80.0, true))  // a live session already covers it
        assertFalse(ChargeLog.missed(40.0, 41.5, false)) // reading noise
        assertFalse(ChargeLog.missed(-1.0, 80.0, false)) // first reading ever
        assertFalse(ChargeLog.missed(80.0, 60.0, false)) // driven down
    }

    @Test fun bogusZeroIsNotACharge() {
        // 4 Dec 2026: the car answered 0 % on connect, then 80 % seconds later, and a 0 -> 80 % charge was logged
        assertFalse(ChargeLog.plausible(0.0, 80.0, 0, 5_000))
        assertFalse(ChargeLog.plausible(30.0, 80.0, 0, 60_000))       // 50 % in a minute
        assertTrue(ChargeLog.plausible(30.0, 80.0, 0, 8 * 3_600_000L)) // overnight at home
        assertTrue(ChargeLog.plausible(20.0, 80.0, 0, 50 * 60_000L))   // DC fast charge
    }

    @Test fun liveSessionIntegratesPower() {
        var s: ChargeSession? = null
        for (i in 0..360) s = ChargeLog.track(s, 50.0 + i / 36.0, 7.2, i * 10_000L) // an hour at 7.2 kW
        assertEquals(7.2, s!!.kwh, 0.05)
        assertEquals(7.2, s.peakKw!!, 1e-9)
        assertFalse(s.dc)
        // a gap in readings (phone away) isn't counted as energy
        s = ChargeLog.track(s, 70.0, 7.2, s.end + 3_600_000)
        assertEquals(7.22, s.kwh, 0.05)
    }

    @Test fun piecesOfOneChargeMerge() {
        val a = ChargeSession(0, 3_600_000, 25.0, 27.5, 1.0, null, false)
        val b = ChargeSession(3_600_000, 7_200_000, 27.5, 30.0, 1.0, null, false)
        val m = ChargeLog.merge(a, b)
        assertEquals(25.0, m.socFrom, 0.0); assertEquals(30.0, m.socTo, 0.0); assertEquals(2.0, m.kwh, 1e-9)
        assertEquals(0L, m.start); assertEquals(7_200_000L, m.end)
    }

    @Test fun reconnectsAreOneCharge() {
        val a = ChargeSession(0, 3_600_000, 25.0, 30.0, 2.0, 2.4, true)
        // phone away 2 h, battery kept rising: same plug-in
        assertTrue(ChargeLog.sameCharge(a, ChargeSession(3 * 3_600_000L, 4 * 3_600_000L, 34.0, 36.0, 0.8, 2.4, true)))
        // driven in between (battery lower): a new charge
        assertFalse(ChargeLog.sameCharge(a, ChargeSession(3 * 3_600_000L, 4 * 3_600_000L, 20.0, 26.0, 2.4, 2.4, true)))
    }

    @Test fun liveChargeJoinsTheSavedPieceAfterAReconnect() {
        // phone stopped 17:17, reconnected 17:20, car charging throughout
        val saved = listOf(ChargeSession(1000, 7 * 60_000L, 27.0, 28.0, 0.3, 2.6, true))
        val live = ChargeSession(10 * 60_000L, 14 * 60_000L, 28.0, 29.0, 0.2, 2.6, true)
        val shown = ChargeLog.withLive(saved, live)
        assertEquals(1, shown.size); assertEquals(27.0, shown[0].socFrom, 0.0); assertEquals(29.0, shown[0].socTo, 0.0)
    }

    @Test fun priceSurvivesAMerge() {
        val a = ChargeSession(0, 60_000, 30.0, 60.0, 11.8, 46.0, true, price = 420.0, place = "Tata Power, MG Road")
        val m = ChargeLog.merge(a, ChargeSession(120_000, 300_000, 60.0, 80.0, 7.8, 40.0, true))
        assertEquals(420.0, m.price!!, 0.0); assertEquals("Tata Power, MG Road", m.place)
    }

    @Test fun readsChargingCurrentFromAkkisCar() {
        // 220101 while AC charging at 2.7 kW, 27 Nov 2026 (cluster said 25 %)
        val raw = "03E | 0:620101FFFFE7 | 1:FF3A0F1E00FA03 | 2:FFB40C961A191A | 3:1A1A1919001BB3 | 4:25B21500009300 | 5:0A24E00009F288 | 6:0003821B000358 | 7:9702FAEE660901 | 8:43000000000BB8"
        val d = Kona.apply(CarData(), "220101", Elm.parse(raw.replace(" | ", "\n"))!!)
        assertEquals(-7.6, d.current!!, 1e-9) // negative = into the battery
        assertEquals(-2.45, d.powerKw!!, 0.01)
        assertEquals(29.0, d.socBms!!, 0.0)
    }

}
