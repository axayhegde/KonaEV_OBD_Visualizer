package com.akki.konatrip

import org.junit.Assert.assertEquals
import org.junit.Test

class RangeTest {
    private fun trip(km: Double, per100: Double) = TripSummary(0, 0, 0, km, km * per100 / 100, 0.0, 0.0, 0.0, 0.0, 0.0,
        0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, 0.0, 0)

    @Test fun newest100kmCountTwice() {
        // 100 km at 12 (newest), then 400 km at 15: (2·12 + 4·15) / 6 = 14
        val trips = List(10) { trip(10.0, 12.0) } + List(40) { trip(10.0, 15.0) } + trip(50.0, 30.0) // past 500 km: ignored
        assertEquals(14.0, recentPer100(trips), 1e-9)
    }

    @Test fun guessUntil5km() = assertEquals(14.0, recentPer100(listOf(trip(3.0, 20.0))), 1e-9)

    @Test fun healthShrinksEnergyLeft() = assertEquals(0.5 * CAPACITY_KWH * 0.9, kwhLeft(50.0, 90.0), 1e-9)
}
