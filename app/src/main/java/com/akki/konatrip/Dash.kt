package com.akki.konatrip

import android.content.Context
import kotlin.math.roundToInt

/** Everything a dashboard reads from: the car (live, or last known), trips and the run since the last full charge. */
class Snap(val car: CarData, val live: LiveState, val trips: List<TripSummary>, val tally: RangeArt.Tally?, val now: Long = System.currentTimeMillis()) {
    val soc get() = car.socDisplay ?: car.socBms
    val per100 = recentPer100(listOfNotNull(live.trip?.takeIf { live.recording }) + trips) // same as range everywhere
    val rangeKm get() = soc?.let { kwhLeft(it, car.soh) / per100 * 100 }
    /** This trip while recording, else the last one. */
    val trip get() = live.trip?.takeIf { live.recording } ?: trips.firstOrNull()
    val ready get() = live.running && live.car.socBms != null
}

/** One shown value: "24" "°C", with an optional line under it. [warn] = amber. */
class Reading(val value: String, val unit: String = "", val sub: String? = null, val warn: Boolean = false)

/** A reading that can go on a dashboard. [big] ones are whole sections on the phone (the car on the car screen too). */
class Widget(val id: String, val label: String, val group: String, val big: Boolean = false, val phoneOnly: Boolean = false, val read: (Snap) -> Reading)

/** "2 d 4 h", "5 h 10 min", "12 min". */
fun spanFmt(ms: Long): String {
    val m = ms / 60_000
    return when { m < 60 -> "$m min"; m < 48 * 60 -> "${m / 60} h ${m % 60} min"; else -> "${m / 1440} d ${(m % 1440) / 60} h" }
}

/** Four wheel values as "front front · rear rear". */
private fun pairs(v: List<String>) = "${v[0]} ${v[1]} · ${v[2]} ${v[3]}"

object Widgets {
    private val TYRES = listOf("Front left", "Front right", "Rear left", "Rear right")
    private fun tyre(i: Int) = Widget("tyre$i", "Tyre ${TYRES[i].lowercase()}", "Tyres") { s ->
        val t = s.car.tyres?.getOrNull(i)
        Reading(Units.pf(t?.first), Units.pU, t?.let { "${Units.deg(it.second.toDouble())} · ${TYRES[i].lowercase()}" }, t != null && t.first < 30)
    }
    private fun tripR(s: Snap, v: (TripSummary) -> Reading) = s.trip?.let { tr ->
        v(tr).let { Reading(it.value, it.unit, if (s.live.recording && s.live.trip != null) "This trip" else "Last trip", it.warn) }
    } ?: Reading("––", "", "No trips yet")
    private fun fullR(s: Snap, v: (RangeArt.Tally) -> Reading) = s.tally?.let { t ->
        v(t).let { Reading(it.value, it.unit, it.sub ?: if (t.full) "Since full charge" else "Since ${t.fromPct.roundToInt()}% charge") }
    } ?: Reading("––", "", "After your next charge")

    val all: List<Widget> = listOf(
        // ---- Car ----
        Widget("car", "Car with tyre pressures", "Car", big = true) { s -> Reading(if (s.ready) "READY" else "OFF") },
        Widget("model", "Car model", "Car") { Reading("Kona Electric", "", "${f(CAPACITY_KWH)} kWh battery") },
        Widget("status", "Status", "Car") { s ->
            Reading(when { s.live.charge != null -> "Charging"; s.live.recording -> "Driving"; s.ready -> "Ready"; else -> "Parked" })
        },
        Widget("odo", "Odometer", "Car") { s -> Reading(s.car.odoKm?.let { "%,d".format(Units.d(it.toDouble()).roundToInt()) } ?: "––", Units.dU) },
        Widget("speed", "Speed", "Car") { s -> Reading(f(s.live.kmh?.takeIf { s.live.recording }?.let { Units.spd(it) } ?: 0.0, 0), Units.sU) },
        Widget("power", "Power", "Car") { s -> Reading(f(s.live.car.powerKw, 0), "kW", "Live, minus = regen") },
        Widget("aux", "12 V battery", "Car") { s -> Reading(f(s.car.auxV), "V", null, (s.car.auxV ?: 13.0) < 12.2) },
        // ---- Battery ----
        Widget("soc", "Battery", "Battery") { s -> Reading(s.soc?.let { "${it.roundToInt()}" } ?: "––", "%", null, (s.soc ?: 100.0) <= 15) },
        Widget("range", "Range", "Battery") { s -> Reading(s.rangeKm?.let { "${Units.d(it).roundToInt()}" } ?: "––", Units.dU, "At ${Units.ef(s.per100)} ${Units.eU}") },
        Widget("soh", "Battery health", "Battery") { s -> Reading(f(s.car.soh), "%", sohVerdict(s.car.soh), (s.car.soh ?: 100.0) < 88) },
        Widget("cycles", "Battery cycles", "Battery") { s -> Reading(s.car.cedKwh?.let { "${(it / CAPACITY_KWH).roundToInt()}" } ?: "––") },
        Widget("cells", "Cell spread", "Battery") { s ->
            val mv = if (s.car.cellMaxV != null && s.car.cellMinV != null) (s.car.cellMaxV - s.car.cellMinV) * 1000 else null
            Reading(f(mv, 0), "mV", "Highest to lowest cell", (mv ?: 0.0) > 40)
        },
        Widget("eff", "Your efficiency", "Battery") { s -> Reading(Units.ef(s.per100), Units.eU, "Recent driving") },
        // ---- Temperatures ----
        Widget("outside", "Outside", "Temperatures") { s -> Reading(Units.deg(s.car.outdoorC), "") },
        Widget("cabin", "Cabin", "Temperatures") { s -> Reading(Units.deg(s.car.indoorC), "") },
        Widget("batt", "Battery temperature", "Temperatures") { s ->
            val hi = s.car.battMaxC
            Reading(battRange(s.car.battMinC, hi), "", if ((hi ?: 0) >= 40) "Warm" else null, (hi ?: 0) >= 40)
        },
        Widget("coolant", "Coolant", "Temperatures") { s -> Reading(Units.deg(s.car.inletC?.toDouble()), "") },
        // ---- Tyres ----
        Widget("tyres", "Tyre pressures", "Tyres") { s ->
            val t = s.car.tyres
            Reading(t?.let { pairs(it.map { x -> Units.pf(x.first) }) } ?: "––", Units.pU, "Front L R · rear L R", t?.any { it.first < 30 } == true)
        },
        Widget("tyretemps", "Tyre temperatures", "Tyres") { s ->
            Reading(s.car.tyres?.let { t -> pairs(t.map { Units.deg(it.second.toDouble()) }) } ?: "––", "", "Front L R · rear L R")
        },
        tyre(0), tyre(1), tyre(2), tyre(3),
        // ---- Trip ----
        Widget("trip.km", "Trip distance", "Trip") { s -> tripR(s) { Reading(f(Units.d(it.km)), Units.dU) } },
        Widget("trip.eff", "Trip efficiency", "Trip") { s -> tripR(s) { Reading(Units.ef(it.per100), Units.eU) } },
        Widget("trip.time", "Trip time", "Trip") { s -> tripR(s) { Reading(durFmt(it.minutes)) } },
        Widget("trip.energy", "Trip energy", "Trip") { s -> tripR(s) { Reading(f(it.kwh), "kWh") } },
        Widget("trip.speed", "Trip average speed", "Trip") { s -> tripR(s) { Reading(f(Units.spd(it.avgKmh), 0), Units.sU) } },
        Widget("trip.score", "Driving score", "Trip") { s -> tripR(s) { Reading("${it.score}", "/ 100") } },
        // ---- Charging ----
        Widget("full.time", "Time since full charge", "Charging") { s -> fullR(s) { Reading(spanFmt(s.now - it.at)) } },
        Widget("full.km", "Driven since full charge", "Charging") { s -> fullR(s) { Reading(f(Units.d(it.km), 0), Units.dU) } },
        Widget("full.used", "Used since full charge", "Charging") { s -> fullR(s) { Reading("${it.pctUsed.roundToInt()}", "%") } },
        Widget("full.eff", "Average since full charge", "Charging") { s -> fullR(s) { Reading(Units.ef(it.per100.takeIf { p -> !p.isNaN() }), Units.eU) } },
        Widget("lastcharge", "Last charge", "Charging") { s ->
            s.tally?.let { Reading("${it.fromPct.roundToInt()}%", "", agoFmt(it.at).replaceFirstChar { c -> c.uppercase() }) } ?: Reading("––", "", "None logged yet")
        },
        // ---- Phone-only sections (the original Car tab) ----
        Widget("s.charge", "Range and charge", "Sections", big = true, phoneOnly = true) { s -> Reading(s.rangeKm?.let { "${Units.d(it).roundToInt()}" } ?: "––", Units.dU) },
        Widget("s.health", "Battery health and cells", "Sections", big = true, phoneOnly = true) { s -> Reading(f(s.car.soh), "%") },
        Widget("s.odo", "Odometer, cycles and 12 V", "Sections", big = true, phoneOnly = true) { s -> Reading(s.car.odoKm?.let { "%,d".format(Units.d(it.toDouble()).roundToInt()) } ?: "––", Units.dU) },
    )
    private val byId = all.associateBy { it.id }
    fun get(id: String) = byId[id]
    val groups get() = all.map { it.group }.distinct()
}

/** One page of the car screen: one of the four built-in pages, or your own page of readings. */
data class CarPage(val builtin: String? = null, val title: String = "", val tiles: List<String> = emptyList()) {
    val name get() = builtin?.let { Dash.BUILTIN[it] } ?: title.ifBlank { "My page" }
}

/**
 * Which readings each dashboard shows, in order. The defaults are the layouts the app always had.
 * Stored as plain text: the phone as "id,id,…", the car as one page per line ("p.car", or "c|Title|id,id,…").
 */
object Dash {
    val PHONE_DEFAULT = listOf("car", "s.charge", "s.health", "s.odo")
    val BUILTIN = linkedMapOf("p.car" to "Car", "p.trip" to "Current trip", "p.range" to "Range since full charge", "p.tyres" to "Tyres and temperatures")
    val CAR_DEFAULT = BUILTIN.keys.map { CarPage(it) }
    /** Readings on one of your car pages; more gets too small to read on a 7 inch screen. */
    const val MAX_TILES = 6

    fun encodePhone(ids: List<String>) = ids.joinToString(",")
    fun decodePhone(s: String?) = s?.split(',')?.filter { Widgets.get(it) != null }?.takeIf { it.isNotEmpty() } ?: PHONE_DEFAULT

    fun encodeCar(pages: List<CarPage>) = pages.joinToString("\n") { p ->
        p.builtin ?: "c|${p.title.replace(Regex("[|\\n\\r,]"), " ").trim()}|${p.tiles.joinToString(",")}"
    }
    fun decodeCar(s: String?): List<CarPage> = s?.lines()?.mapNotNull { l ->
        when {
            l in BUILTIN -> CarPage(l)
            l.startsWith("c|") -> l.split('|').let { v -> CarPage(title = v.getOrElse(1) { "" }, tiles = v.getOrElse(2) { "" }.split(',').filter { id -> Widgets.get(id)?.phoneOnly == false }.take(MAX_TILES)) }
            else -> null
        }
    }?.takeIf { it.isNotEmpty() } ?: CAR_DEFAULT

    private fun p(c: Context) = c.getSharedPreferences("dash", Context.MODE_PRIVATE)
    fun phone(c: Context) = decodePhone(p(c).getString("phone", null))
    fun setPhone(c: Context, ids: List<String>) = p(c).edit().putString("phone", encodePhone(ids)).apply()

    private var lastRaw: String? = null; private var lastPages = CAR_DEFAULT
    /** Cached on the stored text, so the car screen can ask every frame. */
    fun car(c: Context): List<CarPage> {
        val raw = p(c).getString("car", null)
        if (raw != lastRaw) { lastPages = decodeCar(raw); lastRaw = raw }
        return lastPages
    }
    fun setCar(c: Context, pages: List<CarPage>) = p(c).edit().putString("car", encodeCar(pages)).apply()
}
