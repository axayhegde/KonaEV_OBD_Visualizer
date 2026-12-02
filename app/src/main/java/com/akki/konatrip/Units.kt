package com.akki.konatrip

import android.content.Context
import kotlin.math.roundToInt

/**
 * Display units, chosen in Setup. Everything is stored and computed in km, °C, psi and kWh/100km;
 * these only convert what is shown.
 */
object Units {
    const val MI = 1.609344

    enum class Dist(val label: String) { KM("Kilometres"), MI("Miles") }
    enum class Temp(val label: String) { C("°C"), F("°F") }
    enum class Eff(val label: String) { KWH100("kWh/100 km"), KMKWH("km/kWh"), WHKM("Wh/km"), KWH100MI("kWh/100 mi"), MIKWH("mi/kWh"), WHMI("Wh/mi") }
    enum class Press(val label: String) { PSI("psi"), BAR("bar"), KPA("kPa") }

    @Volatile var dist = Dist.KM
    @Volatile var temp = Temp.C
    @Volatile var eff = Eff.KWH100
    @Volatile var press = Press.PSI

    private fun p(c: Context) = c.getSharedPreferences("units", Context.MODE_PRIVATE)
    fun load(c: Context) = p(c).let { p ->
        dist = runCatching { Dist.valueOf(p.getString("dist", "KM")!!) }.getOrDefault(Dist.KM)
        temp = runCatching { Temp.valueOf(p.getString("temp", "C")!!) }.getOrDefault(Temp.C)
        eff = runCatching { Eff.valueOf(p.getString("eff", "KWH100")!!) }.getOrDefault(Eff.KWH100)
        press = runCatching { Press.valueOf(p.getString("press", "PSI")!!) }.getOrDefault(Press.PSI)
    }
    fun save(c: Context) = p(c).edit().putString("dist", dist.name).putString("temp", temp.name)
        .putString("eff", eff.name).putString("press", press.name).apply()

    val mi get() = dist == Dist.MI
    /** km → shown distance. */
    fun d(km: Double) = if (mi) km / MI else km
    val dU get() = if (mi) "mi" else "km"
    fun spd(kmh: Double) = if (mi) kmh / MI else kmh
    val sU get() = if (mi) "mph" else "km/h"

    fun t(c: Double) = if (temp == Temp.F) c * 9 / 5 + 32 else c
    val tU get() = if (temp == Temp.F) "°F" else "°C"
    /** "24°" (rounded, in the chosen scale), or "––". */
    fun deg(c: Double?) = c?.takeIf { !it.isNaN() }?.let { "${t(it).roundToInt()}°" } ?: "––"
    /** A temperature difference (no +32). */
    fun dt(c: Double) = if (temp == Temp.F) c * 9 / 5 else c

    /** kWh/100km → the chosen efficiency figure. km/kWh style units are "higher is better". */
    fun e(per100: Double): Double = when (eff) {
        Eff.KWH100 -> per100
        Eff.KMKWH -> if (per100 > 0) 100 / per100 else Double.NaN
        Eff.WHKM -> per100 * 10
        Eff.KWH100MI -> per100 * MI
        Eff.MIKWH -> if (per100 > 0) 100 / per100 / MI else Double.NaN
        Eff.WHMI -> per100 * 10 * MI
    }
    val eU get() = when (eff) {
        Eff.KWH100 -> "kWh/100km"; Eff.KMKWH -> "km/kWh"; Eff.WHKM -> "Wh/km"
        Eff.KWH100MI -> "kWh/100mi"; Eff.MIKWH -> "mi/kWh"; Eff.WHMI -> "Wh/mi"
    }
    /** Short form for tight spots, like the car screen. */
    val eShort get() = if (eff == Eff.KWH100) "kWh/100" else if (eff == Eff.KWH100MI) "kWh/100mi" else eU
    val eDigits get() = if (eff == Eff.WHKM || eff == Eff.WHMI) 0 else 1
    fun ef(per100: Double?) = f(per100?.let { e(it) }, eDigits)

    fun p(psi: Double) = when (press) { Press.PSI -> psi; Press.BAR -> psi * 0.0689476; Press.KPA -> psi * 6.89476 }
    val pU get() = press.label
    fun pf(psi: Double?) = psi?.let { f(p(it), if (press == Press.BAR) 1 else 0) } ?: "––"

    /** Distance with its unit, e.g. "12.3 km". */
    fun df(km: Double?, digits: Int = 1) = "${f(km?.let { d(it) }, digits)} $dU"
}
