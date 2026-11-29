package com.akki.konatrip

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.sin

/** Renders each screen with made-up data so the design can be checked without a phone. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ScreensTest {
    private val car = CarData(
        socBms = 71.0, socDisplay = 74.5, soh = 96.4, voltage = 341.2, current = 38.5, maxRegenKw = 68.0, maxPowerKw = 99.0,
        battMinC = 24, battMaxC = 24, moduleTemps = listOf(24, 24, 24, 24), inletC = 24,
        cells = List(96) { if (it < 90) 3.78 + 0.006 * sin(it * 0.7) else null }, auxV = 14.1,
        cecKwh = 9150.4, cedKwh = 9840.1, opHours = 1630.0, odoKm = 61234, indoorC = 24.0, outdoorC = 31.0,
        tyres = listOf(36.0 to 34, 36.2 to 35, 34.8 to 33, 35.0 to 33),
    )
    private val samples = (0..1500).map { i ->
        val kmh = 45 + 25 * sin(i / 90.0)
        val kw = 4 + 10 * sin(i / 40.0)
        Sample(i * 1000L, 12.97 + i * 0.00008, 77.59 + 0.004 * sin(i / 200.0), 900 + 20 * sin(i / 300.0), kmh,
            80 - i * 0.006, kw, 28.0 + i * 0.002, Double.NaN, Double.NaN, 31.0,
            volt = 345 - kw * 0.8, amp = kw * 1000 / 345, battMinC = 26.0 + i * 0.002, cellMin = 3.80 - kw * 0.003,
            cellMax = 3.81 - kw * 0.002, inletC = 25.0, auxV = 14.1, socBms = 77 - i * 0.006, maxRegenKw = 68.0,
            maxPowerKw = 99.0, inC = 23.0, odo = 61234.0 + i * 0.012)
    }

    private fun shot(name: String, ui: @Composable () -> Unit) = captureRoboImage("build/outputs/roborazzi/$name.png") {
        MaterialTheme(colorScheme = darkColorScheme(primary = Accent, onPrimary = Bg, background = Bg, surface = CardC, onSurface = Ink)) { ui() }
    }

    @Test @Config(sdk = [34], qualifiers = "w412dp-h1500dp-xxhdpi")
    fun home() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        CarStore.save(ctx, car.copy(socDisplay = 40.0)); CarStore.save(ctx, car.copy(socDisplay = 90.0)) // a charge
        val id = System.currentTimeMillis() - 3_600_000
        TripWriter(ctx, id).apply { samples.take(900).forEach { add(it.copy(t = id + it.t)) }; finish() }
        CarStore.save(ctx, car)
        shot("home") { HomeScreen(LiveState(), car, System.currentTimeMillis() - 7_200_000) {} }
    }

    @Test @Config(sdk = [34], qualifiers = "w412dp-h2600dp-xxhdpi")
    fun health() = shot("health") { HealthScreen(LiveState(), car, System.currentTimeMillis() - 7_200_000) }

    @Test fun trips() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        listOf(0L, 86_400_000L, 2 * 86_400_000L).forEachIndexed { k, day ->
            val id = System.currentTimeMillis() - 3_600_000 - day
            val w = TripWriter(ctx, id)
            samples.take(600 + k * 400).forEach { w.add(it.copy(t = id + it.t, kw = it.kw * (1 + k * 0.25))) }
            w.finish()
        }
        shot("trips") { TripsScreen(LiveState()) {} }
    }

    @Test @Config(sdk = [34], qualifiers = "w412dp-h5200dp-xxhdpi")
    fun tripDetailFull() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val w = TripWriter(ctx, 1_764_000_000_000)
        samples.forEach { w.add(it.copy(t = 1_764_000_000_000 + it.t)) }
        w.finish()
        shot("trip_detail_full") { TripDetail(TripStore.list(ctx).first()) {} }
    }

    @Test fun setup() = shot("setup") { SetupScreen() }

    @Test @Config(sdk = [34], qualifiers = "w412dp-h1300dp-xxhdpi")
    fun charging() {
        val now = System.currentTimeMillis(); val h = 3_600_000L; val d = 24 * h
        val s = listOf(
            ChargeSession(now - 9 * h, now - 30 * 60_000, 34.0, 90.0, 21.9, null, false),
            ChargeSession(now - 2 * d - 3 * h, now - 2 * d - 2 * h, 41.0, 79.0, 15.1, 38.0, true, price = 380.0, place = "Tata Power, Indiranagar"),
            ChargeSession(now - 4 * d - 10 * h, now - 4 * d - 2 * h, 22.0, 100.0, 31.5, 7.2, true),
            ChargeSession(now - 7 * d - 9 * h, now - 7 * d - h, 48.0, 95.0, 18.6, null, false),
        )
        shot("charging") { ChargingScreen(s, 13.5) }
    }

    /** A DC fast charge watched live, with the phone away for 8 minutes in the middle (a break in the curves). */
    @Test @Config(sdk = [34], qualifiers = "w412dp-h2200dp-xxhdpi")
    fun chargeDetail() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val t0 = 1_764_400_000_000L; val m = 60_000L
        for (k in 0..300) {
            val t = t0 + k * 10_000L
            if (t in t0 + 22 * m..t0 + 30 * m) continue // phone disconnected
            val soc = 20 + 60.0 * k / 300
            val kw = when { soc < 54 -> 46.0 - (soc - 20) * 0.04; soc < 72 -> 34.5 + (soc % 3) * 0.2; else -> 24.0 + (soc % 2) * 0.2 } // Kona-like steps
            ChargeLog.record(ctx, if (t < t0 + 22 * m) t0 else t0 + 30 * m, t, soc, kw, (25 + k / 50.0).toInt(), (27 + k / 40.0).toInt())
        }
        val s = ChargeSession(t0, t0 + 50 * m, 20.0, 80.0, 33.1, 46.0, true, price = 595.0, place = "Tata Power, Indiranagar")
        assertEquals(252, ChargeLog.readings(ctx, s).size)
        shot("charge_detail") { ChargeDetail(s, 13.5, false, {}, {}) }
    }
}
