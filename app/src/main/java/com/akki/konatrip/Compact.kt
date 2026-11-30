package com.akki.konatrip

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The four pages redesigned for a split-screen card (narrower than [COMPACT_ASPECT]): one column of big readings
 * instead of the wide page's two. Two shapes: "wide" (about 1.25:1, the 2/3 screen card) adds a small car, a second
 * stat column and the speed bars; "narrow" (the 1/3 screen card, about 0.8:1) keeps only what matters at a glance.
 * Units: u = 1% of the card height.
 */
class CompactArt(private val carOff: Bitmap, private val carOn: Bitmap) : AaPage() {
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private class Box(val l: Float, val r: Float, val u: Float, val top: Float, val wide: Boolean) {
        val w get() = r - l
        fun y(v: Float) = top + v * u
    }
    private fun box(a: Rect): Box { val u = a.height() / 100f; return Box(a.left + 6f * u, a.right - 6f * u, u, a.top.toFloat(), a.width() >= a.height() * 1.05f) }

    private fun big(c: Canvas, v: String, unit: String, x: Float, y: Float, size: Float, u: Float, al: Int = 255): Float {
        txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = size; txt.color = ink(255, al)
        c.drawText(v, x, y, txt); val w = txt.measureText(v)
        txt.typeface = medium; txt.textSize = UNIT_U * u; txt.color = ink(165, al); c.drawText(unit, x + w + 1.2f * u, y, txt)
        return w
    }
    private fun bar(c: Canvas, l: Float, r: Float, y: Float, h: Float, frac: Float, color: Int = ink(255), from: Float? = null) {
        p.style = Paint.Style.FILL; p.color = ink(36); c.drawRoundRect(l, y, r, y + h, h / 2, h / 2, p)
        from?.let { p.color = ink(90); c.drawRoundRect(l, y, l + (r - l) * it.coerceIn(0f, 1f), y + h, h / 2, h / 2, p) }
        p.color = color; c.drawRoundRect(l, y, l + (r - l) * frac.coerceIn(0f, 1f), y + h, h / 2, h / 2, p)
    }
    private fun note(c: Canvas, s: String, x: Float, y: Float, u: Float, size: Float = 5.4f) {
        txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = size * u; txt.color = ink(190); c.drawText(s, x, y, txt)
    }

    /** Car: status, battery % and bar, range, outside. The wide card keeps a small still of the car beside the %. */
    fun car(c: Canvas, a: Rect, t: Float, info: HeroArt.Info, lights: Boolean) {
        c.drawColor(ink(0)); val b = box(a); val u = b.u
        cap(c, info.status, b.l, b.y(10f), u)
        val e = settle((t - 0.1f) / 1.2f)
        if (b.wide) {
            val img = if (lights) carOn else carOff
            val bw = b.w * 0.56f; val bh = 44f * u
            val s = min(bw / img.width, bh / img.height); val w = img.width * s; val h = img.height * s
            bmp.alpha = (255 * settle(t / 0.8f)).toInt()
            c.drawBitmap(img, null, RectF(b.r - w + 2f * u, b.y(3f), b.r + 2f * u, b.y(3f) + h), bmp)
        }
        val soc = info.soc
        big(c, soc?.let { "${(it * e).roundToInt()}" } ?: "––", "%", b.l - 0.5f * u, b.y(42f), 30f * u, u)
        bar(c, b.l, b.r, b.y(48f), 1.8f * u, (soc ?: 0f) / 100f * e, if ((soc ?: 100f) <= 15f) amber else ink(255))
        val range = info.rangeKm?.let { "${(it * e).roundToInt()}" } ?: "––"
        val outside = info.outsideC?.let { "${it.roundToInt()}°" } ?: "––"
        if (b.wide) {
            stat(c, "RANGE", range, "km", b.l, b.y(86f), u, VALUE_U * u, t, 0.3f)
            stat(c, "OUTSIDE", outside, "", b.l + b.w * 0.6f, b.y(86f), u, VALUE_U * u, t, 0.4f)
        } else {
            stat(c, "RANGE", range, "km", b.l, b.y(75f), u, VALUE_U * u, t, 0.3f)
            cap(c, "OUTSIDE", b.l, b.y(90f), u); txt.letterSpacing = 0.16f; txt.textSize = CAP_U * u; val lw = txt.measureText("OUTSIDE"); txt.letterSpacing = 0f
            txt.typeface = regular; txt.textSize = 8f * u; txt.color = ink(235); c.drawText(outside, b.l + lw + 2.5f * u, b.y(91f), txt)
        }
    }

    /** This trip (or the last): distance, battery from → now, then efficiency, energy, speed, regen (narrow: two). */
    fun trip(c: Canvas, a: Rect, t: Float, s: TripArt.Info?) {
        c.drawColor(ink(0)); val b = box(a); val u = b.u
        if (s == null) { cap(c, "TRIP", b.l, b.y(10f), u); note(c, "Starts when you drive off", b.l, b.y(24f), u); return }
        val dur = s.minutes.roundToInt().let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" }
        cap(c, (if (s.live) "THIS TRIP" else "LAST TRIP") + "  ·  $dur", b.l, b.y(10f), u)
        val e = settle((t - 0.15f) / 1.2f)
        big(c, "%.1f".format(s.km * e), "km", b.l - 0.5f * u, b.y(36f), 24f * u, u)
        val now = s.socFrom + (s.socNow - s.socFrom) * e
        bar(c, b.l, b.r, b.y(42f), 2f * u, (now / 100).toFloat(), from = (s.socFrom / 100).toFloat())
        txt.textAlign = if (b.wide) Paint.Align.RIGHT else Paint.Align.LEFT; txt.typeface = regular; txt.textSize = 7f * u; txt.color = ink(215)
        c.drawText("${s.socFrom.roundToInt()} → ${now.roundToInt()}%", if (b.wide) b.r else b.l, if (b.wide) b.y(36f) else b.y(53f), txt)
        val eff = if (s.per100.isNaN()) "–" else "%.1f".format(s.per100)
        if (b.wide) {
            val x2 = b.l + b.w * 0.55f
            stat(c, "EFFICIENCY", eff, "kWh/100", b.l, b.y(70f), u, 14f * u, t, 0.4f)
            stat(c, "ENERGY", "%.1f".format(s.kwh), "kWh", x2, b.y(70f), u, 14f * u, t, 0.5f)
            stat(c, "AVG SPEED", "${s.avgKmh.roundToInt()}", "km/h", b.l, b.y(93f), u, 14f * u, t, 0.6f)
            stat(c, "REGEN", "+${"%.1f".format(s.regenKm)}", "km", x2, b.y(93f), u, 14f * u, t, 0.7f)
        } else {
            stat(c, "EFFICIENCY", eff, "kWh/100", b.l, b.y(73f), u, 13f * u, t, 0.4f)
            stat(c, "ENERGY", "%.1f".format(s.kwh), "kWh", b.l, b.y(91f), u, 13f * u, t, 0.5f)
        }
    }

    /**
     * Range: the wide card lists every steady speed as bars with a since-charge line; the narrow one shows your
     * range big and four speeds as plain rows.
     */
    fun range(c: Canvas, a: Rect, t: Float, bands: List<RangeArt.Band>, tally: RangeArt.Tally?) {
        c.drawColor(ink(0)); val b = box(a); val u = b.u
        if (bands.isEmpty()) { cap(c, "RANGE", b.l, b.y(10f), u); note(c, "Needs a battery reading", b.l, b.y(24f), u); return }
        val maxKm = bands.maxOf { it.km }
        fun row(i: Int, band: RangeArt.Band, y: Float, labW: Float, size: Float) {
            val mine = band.kmh == 0; val e = settle((t - 0.15f - i * 0.07f) / 1.1f)
            txt.textAlign = Paint.Align.LEFT
            if (mine) { txt.typeface = medium; txt.textSize = CAP_U * u; txt.color = ink(255); txt.letterSpacing = 0.06f; c.drawText("YOURS", b.l, y + 1.6f * u, txt); txt.letterSpacing = 0f }
            else { txt.typeface = regular; txt.textSize = 6.4f * u; txt.color = ink(215); c.drawText("${band.kmh}", b.l, y + 2.3f * u, txt) }
            val numR = b.r; val barR = numR - 25f * u; val barL = b.l + labW
            if (barR > barL + 8f * u) {
                val h = if (mine) 2.6f * u else 1.8f * u
                bar(c, barL, barR, y - h / 2, h, (band.km / maxKm).toFloat() * e, if (mine) ink(255) else ink((130 + 110 * (band.km / maxKm)).toInt()))
            }
            txt.textAlign = Paint.Align.RIGHT; txt.typeface = if (mine) medium else regular; txt.textSize = size; txt.color = ink(255)
            c.drawText("${(band.km * e).roundToInt()}", numR - 7f * u, y + 3f * u, txt)
            txt.typeface = medium; txt.textSize = UNIT_U * u; txt.color = ink(165); c.drawText("km", numR, y + 3f * u, txt)
        }
        if (b.wide) {
            cap(c, "RANGE AT STEADY SPEED", b.l, b.y(10f), u)
            val top = b.y(21f); val step = 11.5f * u
            bands.forEachIndexed { i, band -> row(i, band, top + i * step, 19f * u, 8f * u) }
            tally?.let {
                val line = "${it.sinceLabel.substringBefore("  ·").lowercase().replaceFirstChar { ch -> ch.uppercase() }}:  ${"%.0f".format(it.km)} km · ${it.pctUsed.roundToInt()}% used" +
                    (if (it.per100.isNaN()) "" else " · ${"%.1f".format(it.per100)} kWh/100")
                txt.textAlign = Paint.Align.LEFT; txt.typeface = medium; txt.textSize = 4.6f * u; txt.color = ink(185); c.drawText(line, b.l, b.y(90f), txt)
            }
        } else {
            val mine = bands.last()
            cap(c, "RANGE", b.l, b.y(10f), u)
            big(c, "${(mine.km * settle((t - 0.1f) / 1.2f)).roundToInt()}", "km", b.l - 0.5f * u, b.y(36f), 26f * u, u)
            note(c, "at your ${"%.1f".format(mine.per100)} kWh/100", b.l, b.y(45f), u, 4.6f)
            cap(c, "AT STEADY SPEED", b.l, b.y(57f), u)
            bands.filter { it.kmh in listOf(60, 80, 100, 120) }.forEachIndexed { i, band -> row(i, band, b.y(64f) + i * 8f * u, 12f * u, 6.6f * u) }
        }
    }

    /** Tyres and temperatures: the wide card draws the car from above with a psi at each wheel and the temperatures beside it. */
    fun health(c: Canvas, a: Rect, t: Float, tyres: List<Pair<Double, Int>>?, battMin: Int?, battMax: Int?, outside: Double?, cabin: Double?) {
        c.drawColor(ink(0)); val b = box(a); val u = b.u
        cap(c, "TYRES  ·  PSI", b.l, b.y(10f), u)
        val batt = if (battMin != null && battMax != null) (if (battMin == battMax) "$battMin°" else "$battMin–$battMax°") else "––"
        val warm = (battMax ?: 0) >= 40
        fun psi(i: Int, x: Float, y: Float, align: Paint.Align, size: Float) {
            val v = tyres?.getOrNull(i)?.first; val low = v != null && v < 30
            val e = settle((t - 0.2f - i * 0.08f) / 0.9f)
            txt.textAlign = align; txt.typeface = regular; txt.textSize = size; txt.color = if (low) amber else ink(255, (255 * e).toInt())
            c.drawText(v?.roundToInt()?.toString() ?: "––", x, y, txt)
            txt.typeface = medium; txt.textSize = 4f * u; txt.color = ink(165, (255 * e).toInt()); txt.letterSpacing = 0.05f
            c.drawText(listOf("FRONT L", "FRONT R", "REAR L", "REAR R")[i] + (tyres?.getOrNull(i)?.second?.let { " · $it°" } ?: ""), x, y + 6f * u, txt)
            txt.letterSpacing = 0f
        }
        if (b.wide) {
            val cx = b.l + b.w * 0.33f; val cy = b.y(55f); val w = 8f * u; val h = 24f * u
            p.style = Paint.Style.STROKE; p.strokeWidth = 0.5f * u; p.color = ink(150)
            c.drawRoundRect(RectF(cx - w, cy - h, cx + w, cy + h), 5f * u, 7f * u, p)
            c.drawRoundRect(RectF(cx - w * 0.7f, cy - h * 0.48f, cx + w * 0.7f, cy - h * 0.18f), 1.5f * u, 1.5f * u, p)
            p.style = Paint.Style.FILL
            for (i in 0..3) {
                val right = i % 2 == 1; val wy = cy + (if (i >= 2) 0.55f else -0.55f) * h; val wx = if (right) cx + w else cx - w
                p.color = ink(225); c.drawRoundRect(wx - 1.3f * u, wy - 4.5f * u, wx + 1.3f * u, wy + 4.5f * u, u, u, p)
                psi(i, if (right) wx + 3.5f * u else wx - 3.5f * u, wy + 4f * u, if (right) Paint.Align.LEFT else Paint.Align.RIGHT, 14f * u)
            }
            val x = b.l + b.w * 0.69f
            stat(c, "BATTERY", batt, "", x, b.y(36f), u, 11f * u, t, 0.4f, if (warm) amber else null)
            stat(c, "OUTSIDE", outside?.let { "${it.roundToInt()}°" } ?: "––", "", x, b.y(64f), u, 11f * u, t, 0.5f)
            stat(c, "CABIN", cabin?.let { "${it.roundToInt()}°" } ?: "––", "", x, b.y(92f), u, 11f * u, t, 0.6f)
        } else {
            val x2 = b.l + b.w * 0.55f
            psi(0, b.l, b.y(32f), Paint.Align.LEFT, 15f * u); psi(1, x2, b.y(32f), Paint.Align.LEFT, 15f * u)
            psi(2, b.l, b.y(60f), Paint.Align.LEFT, 15f * u); psi(3, x2, b.y(60f), Paint.Align.LEFT, 15f * u)
            stat(c, "BATTERY", batt, "", b.l, b.y(89f), u, 12f * u, t, 0.4f, if (warm) amber else null) // outside is on the car page
        }
    }
}
