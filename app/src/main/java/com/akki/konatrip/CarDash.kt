package com.akki.konatrip

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One of your own car screen pages: a title and up to [Dash.MAX_TILES] readings in a grid that fits the screen
 * shape (3 across on the wide screen, 1 or 2 across in split screen). Same type and sizes as the built-in pages.
 */
class TilesArt(private val carOff: Bitmap, private val carOn: Bitmap) : AaPage() {
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 4f }

    fun draw(c: Canvas, a: Rect, t: Float, title: String, tiles: List<Pair<Widget, Reading>>, lights: Boolean) {
        c.drawColor(ink(0))
        val u = a.height() / 100f
        val l = a.left + 5f * u; val r = a.right - 5f * u
        cap(c, title.uppercase(), l, a.top + 9f * u, u)
        if (tiles.isEmpty()) {
            txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = 5.4f * u; txt.color = ink(190)
            c.drawText("Add readings in the phone app", l, a.top + 24f * u, txt); return
        }
        val n = tiles.size; val aspect = a.width() / a.height().toFloat()
        val cols = when { aspect >= COMPACT_ASPECT -> if (n <= 3) n else (n + 1) / 2; aspect >= 1.05f -> if (n <= 2) 1 else 2; else -> if (n <= 3) 1 else 2 }
        val rows = ceil(n / cols.toFloat()).toInt()
        val top = a.top + 15f * u; val bottom = a.bottom - 7f * u
        val cw = (r - l) / cols; val ch = (bottom - top) / rows
        // value size: as big as the built-in pages, smaller only when the cell can't hold it
        val size = min(VALUE_U * u, ch * 0.42f)
        tiles.forEachIndexed { i, (w, rd) ->
            val x = l + (i % cols) * cw; val y0 = top + (i / cols) * ch
            val e = settle((t - 0.15f - i * 0.08f) / 0.9f); val al = (255 * e).toInt()
            if (w.id == "car" || w.id == "carpic") {
                val img = if (lights) carOn else carOff
                val s = min((cw - 3f * u) / img.width, (ch - 2f * u) / img.height)
                bmp.alpha = al
                c.drawBitmap(img, null, RectF(x, y0 + (ch - img.height * s) / 2, x + img.width * s, y0 + (ch + img.height * s) / 2), bmp)
                cap(c, rd.value, x, y0 + 5f * u, u, al)
                return@forEachIndexed
            }
            val base = y0 + ch * 0.5f + size * 0.45f
            cap(c, w.label.uppercase(), x, base - size * 1.05f, u, al, fitCap(w.label.uppercase(), cw - 3f * u, u))
            // shrink the value (and unit) until both fit the cell
            txt.typeface = regular; var vs = size; txt.textSize = vs
            val unitW = { txt.typeface = medium; txt.textSize = UNIT_U * u * vs / size; val uw = txt.measureText(rd.unit); txt.typeface = regular; txt.textSize = vs; uw }
            while (vs > 5f * u && txt.measureText(rd.value) + unitW() + 2f * u > cw - 3f * u) { vs *= 0.92f; txt.textSize = vs }
            txt.textAlign = Paint.Align.LEFT; txt.color = if (rd.warn) amber else ink(255, al)
            c.drawText(rd.value, x, base, txt)
            val vw = txt.measureText(rd.value)
            if (rd.unit.isNotEmpty()) { txt.typeface = medium; txt.textSize = UNIT_U * u * vs / size; txt.color = ink(165, al); c.drawText(rd.unit, x + vw + 1.2f * u, base, txt) }
            val barY = base + 3f * u
            rd.bar?.let { b ->
                line.color = ink(60, al); c.drawLine(x, barY, x + cw - 4f * u, barY, line)
                line.color = if (rd.warn) amber else ink(255, al); c.drawLine(x, barY, x + (cw - 4f * u) * b.toFloat().coerceIn(0f, 1f), barY, line)
            }
            rd.sub?.let { sub ->
                txt.typeface = medium; txt.textSize = min(4.2f * u, ch * 0.11f); txt.color = ink(150, al)
                c.drawText(ellipsize(sub, cw - 3f * u), x, base + txt.textSize * 1.6f + if (rd.bar != null) 3f * u else 0f, txt)
            }
        }
    }

    private fun fitCap(s: String, w: Float, u: Float): Float {
        var size = CAP_U
        txt.typeface = medium; txt.letterSpacing = 0.16f
        while (size > 3f) { txt.textSize = size * u; if (txt.measureText(s) <= w) break; size -= 0.2f }
        txt.letterSpacing = 0f
        return size
    }
    private fun ellipsize(s: String, w: Float): String {
        if (txt.measureText(s) <= w) return s
        var k = s.length
        while (k > 1 && txt.measureText(s.take(k) + "…") > w) k--
        return s.take(k) + "…"
    }
}

/** What one frame of the car screen shows, gathered once: shared by the car and the phone's preview. */
class CarFrame(val snap: Snap, val info: HeroArt.Info, val trip: TripArt.Info?, val bands: List<RangeArt.Band>, val kmh: Float, val kw: Float) {
    companion object {
        fun of(snap: Snap, auxKw: Double): CarFrame {
            val live = snap.live; val car = snap.car
            val usual = allPer100(snap.trips)
            val soc = snap.soc
            val kwhLeft = soc?.let { kwhLeft(it, car.soh) }
            val info = HeroArt.Info(if (snap.ready) "READY" else "OFF", snap.ready, soc?.toFloat(), snap.rangeKm, car.outdoorC)
            val trip = snap.trip?.let { tr ->
                TripArt.Info(live.recording && live.trip != null, tr.km, (tr.end - tr.start) / 60_000.0, tr.socStart, tr.socEnd, tr.kwh,
                    tr.per100, usual, tr.avgKmh, if (usual > 0) tr.regenKwh / usual * 100 else 0.0)
            }
            return CarFrame(snap, info, trip, kwhLeft?.let { RangeArt.bands(it, auxKw, snap.per100) } ?: emptyList(),
                if (live.recording) (live.kmh ?: 0.0).toFloat() else 0f,
                (live.car.powerKw ?: 0.0).toFloat().takeIf { live.recording } ?: 0f)
        }
    }
}

/** Draws any car screen page, built in or your own, in the wide or split screen layout. */
class CarPainter(private val assets: AssetManager) {
    private fun bmp(n: String) = assets.open(n).use { BitmapFactory.decodeStream(it) }
    val hero = HeroArt((0..5).map { bmp("aa/off$it.webp") }, (0..5).map { bmp("aa/on$it.webp") })
    private val off0 = bmp("aa/off0.webp"); private val on0 = bmp("aa/on0.webp")
    private val compactArt = CompactArt(off0, on0)
    private val range = RangeArt()
    private val tripArt = TripArt()
    private val health = HealthArt()
    private val tiles = TilesArt(off0, on0)

    var dark = true
        set(v) { field = v; hero.dark = v; compactArt.dark = v; range.dark = v; tripArt.dark = v; health.dark = v; tiles.dark = v }

    /** [since] = seconds this page has been up; [intro] = since the screen opened (the car's drive-in); [lights] 0..1. */
    fun paint(c: Canvas, area: Rect, compact: Boolean, page: CarPage, since: Float, intro: Float, lights: Float, lightsOn: Boolean, f: CarFrame) {
        val car = f.snap.car
        when (page.builtin) {
            "p.car" -> if (compact) compactArt.car(c, area, since, f.info, lightsOn) else hero.draw(c, area, since, lights, f.kmh, f.info, intro = intro, kw = f.kw)
            "p.trip" -> if (compact) compactArt.trip(c, area, since, f.trip) else tripArt.draw(c, area, since, f.trip)
            "p.range" -> if (compact) compactArt.range(c, area, since, f.bands, f.snap.tally) else range.draw(c, area, since, f.bands, f.snap.tally)
            "p.tyres" -> if (compact) compactArt.health(c, area, since, car.tyres, car.battMinC, car.battMaxC, car.outdoorC, car.indoorC)
                else health.draw(c, area, since, car.tyres, car.battMinC, car.battMaxC, car.outdoorC, car.indoorC)
            else -> tiles.draw(c, area, since, page.name, page.tiles.mapNotNull { id -> Widgets.get(id)?.let { it to it.read(f.snap) } }, lightsOn)
        }
    }
}

/**
 * Since the last charge that reached (near) full, or before one is logged, the last charge of any size: trips after
 * it, plus the AC and electronics draw while standing (kW) from those trips. Reads trip logs, so call it off the main thread.
 */
fun sinceCharge(c: Context, car: CarData): Pair<RangeArt.Tally, Double?>? = runCatching {
    val full = ChargeLog.list(c).firstOrNull { it.socTo >= 95 }
    val (chgT, chgSoc) = full?.let { it.end to it.socTo } ?: CarStore.lastCharge(c) ?: return@runCatching null
    val trips = TripStore.list(c).filter { it.start >= chgT }
    val soc = car.socDisplay ?: car.socBms ?: return@runCatching null
    val km = trips.sumOf { it.km }; val kwh = trips.sumOf { it.kwh }
    var standKwh = 0.0; var standH = 0.0
    trips.forEach { tr -> standingDraw(TripStore.samples(c, tr.id)).let { (e, h) -> standKwh += e; standH += h } }
    val n = "${trips.size} ${if (trips.size == 1) "TRIP" else "TRIPS"}"
    RangeArt.Tally(if (full != null) "SINCE FULL CHARGE  ·  $n" else "SINCE ${chgSoc.roundToInt()}% CHARGE  ·  $n", km,
        (chgSoc - soc).coerceAtLeast(0.0), kwh, if (km >= 1) kwh / km * 100 else Double.NaN, trips.sumOf { it.regenKwh },
        kwh * Prefs.tariff(c) * 1.1, chgT, full != null, chgSoc) to (if (standH > 0.05) (standKwh / standH).coerceIn(0.2, 3.0) else null)
}.getOrNull()
