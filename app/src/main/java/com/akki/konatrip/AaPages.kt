package com.akki.konatrip

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.pow
import kotlin.math.roundToInt

/** Caption, unit and stat value sizes shared by every page, in % of screen height. */
const val CAP_U = 4.8f
const val UNIT_U = 5f
const val VALUE_U = 17f
/** Where every page splits into its two columns (the car page uses its own wider split for the car). */
const val SPLIT = 0.42f

/** Shared look for the Android Auto pages: black/white ink, captions, big numbers that count up and settle. */
abstract class AaPage {
    var dark = true
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    protected val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    protected fun ink(v: Int, a: Int = 255): Int { val g = if (dark) v else 255 - (v * 1.08f).toInt().coerceAtMost(255); return Color.argb(a, g, g, g) }
    protected fun settle(x: Float) = x.coerceIn(0f, 1f).let { if (it >= 1f) 1f else 1 - 2f.pow(-10 * it) }
    protected val amber = Color.rgb(255, 170, 60)

    protected fun cap(c: Canvas, s: String, x: Float, y: Float, u: Float, alpha: Int = 255, size: Float = CAP_U) {
        txt.textAlign = Paint.Align.LEFT; txt.typeface = medium; txt.textSize = size * u; txt.letterSpacing = 0.16f
        txt.color = ink(165, alpha); c.drawText(s, x, y, txt); txt.letterSpacing = 0f
    }

    /** Caption over a value with its unit; fades and rises in from [t0]. Returns nothing; draws at baseline [y]. */
    protected fun stat(c: Canvas, k: String, v: String, unit: String, x: Float, y: Float, u: Float, size: Float, t: Float, t0: Float, color: Int? = null, capSize: Float = CAP_U, unitSize: Float = UNIT_U) {
        val e = settle((t - t0) / 0.9f); val al = (255 * e).toInt(); val yy = y + (1 - e) * 3f * u
        cap(c, k, x, yy - size * 0.9f, u, al, capSize)
        txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = size
        txt.color = color?.let { Color.argb(al, Color.red(it), Color.green(it), Color.blue(it)) } ?: ink(255, al)
        c.drawText(v, x, yy, txt)
        val vw = txt.measureText(v)
        txt.typeface = medium; txt.textSize = unitSize * u; txt.color = ink(165, al); c.drawText(unit, x + vw + 1.2f * u, yy, txt)
    }
}

/**
 * Page 2: the trip in progress (or the last one, when parked). Distance big on the left; battery used as a bar
 * from → to; energy, efficiency against your usual, average speed and regen as km on the right.
 */
class TripArt : AaPage() {
    class Info(val live: Boolean, val km: Double, val minutes: Double, val socFrom: Double, val socNow: Double,
               val kwh: Double, val per100: Double, val usualPer100: Double, val avgKmh: Double, val regenKm: Double)

    fun draw(c: Canvas, a: Rect, t: Float, s: Info?) {
        c.drawColor(ink(0))
        val u = a.height() / 100f
        val l = a.left + 5f * u; val mid = a.left + a.width() * SPLIT; val rr = a.right - 5f * u
        if (s == null) {
            cap(c, "CURRENT TRIP", l, a.top + 9f * u, u)
            txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = 5.4f * u; txt.color = ink(190)
            c.drawText("Starts when you drive off", l, a.top + 24f * u, txt); return
        }
        val dur = s.minutes.roundToInt().let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" }
        cap(c, (if (s.live) "CURRENT TRIP" else "LAST TRIP") + "  ·  $dur", l, a.top + 9f * u, u)

        // distance
        val e0 = settle((t - 0.15f) / 1.3f)
        txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = 30f * u; txt.color = ink(255)
        val km = "%.1f".format(s.km * e0)
        c.drawText(km, l - 1f * u, a.top + 40f * u, txt)
        val kw = txt.measureText(km)
        txt.typeface = medium; txt.textSize = 6f * u; txt.color = ink(170); c.drawText("km", l + kw + 2f * u, a.top + 40f * u, txt)

        // battery used: grey = where it started, white = what's left, the gap = used on this trip
        cap(c, "BATTERY", l, a.top + 57f * u, u)
        val by = a.top + 62f * u; val bh = 2.4f * u; val bw = mid - 6f * u - l
        val e1 = settle((t - 0.35f) / 1.2f)
        p.style = Paint.Style.FILL; p.color = ink(36); c.drawRoundRect(l, by, l + bw, by + bh, bh / 2, bh / 2, p)
        p.color = ink(90); c.drawRoundRect(l, by, l + bw * (s.socFrom / 100).toFloat(), by + bh, bh / 2, bh / 2, p)
        val now = s.socFrom + (s.socNow - s.socFrom) * e1
        p.color = ink(255); c.drawRoundRect(l, by, l + bw * (now / 100).toFloat(), by + bh, bh / 2, bh / 2, p)
        txt.typeface = regular; txt.textSize = 11f * u; txt.color = ink(255); txt.textAlign = Paint.Align.LEFT
        val ft = "${s.socFrom.roundToInt()} → ${now.roundToInt()}%"
        c.drawText(ft, l, a.top + 82f * u, txt)
        val used = (s.socFrom - s.socNow).coerceAtLeast(0.0)
        txt.typeface = medium; txt.textSize = 5.4f * u; txt.color = ink(185)
        c.drawText("${used.roundToInt()}% used", l, a.top + 91f * u, txt)

        // divider
        val dv = settle((t - 0.2f) / 0.9f); val cy = (a.top + a.bottom) / 2f; val half = (a.height() / 2f - 8f * u) * dv
        p.color = ink(46); c.drawRect(mid - 0.12f * u, cy - half, mid + 0.12f * u, cy + half, p)

        // right: four stats
        val rl = mid + 5f * u; val cw = (rr - rl) / 2
        val vs = if (s.per100.isNaN() || s.usualPer100.isNaN() || s.usualPer100 <= 0) null else ((s.per100 / s.usualPer100 - 1) * 100).roundToInt()
        stat(c, "EFFICIENCY", if (s.per100.isNaN()) "–" else "%.1f".format(s.per100), "kWh/100", rl, a.top + 40f * u, u, VALUE_U * u, t, 0.45f)
        vs?.let {
            val e = settle((t - 0.6f) / 0.9f)
            txt.typeface = medium; txt.textSize = 5.4f * u; txt.textAlign = Paint.Align.LEFT
            txt.color = ink(215, (255 * e).toInt())
            c.drawText(if (it <= 0) "${-it}% better than usual" else "$it% more than usual", rl, a.top + 50f * u, txt)
        }
        stat(c, "ENERGY", "%.1f".format(s.kwh), "kWh", rl + cw * 1.16f, a.top + 40f * u, u, VALUE_U * u, t, 0.55f)
        stat(c, "AVG SPEED", "${s.avgKmh.roundToInt()}", "km/h", rl, a.top + 82f * u, u, VALUE_U * u, t, 0.65f)
        stat(c, "REGEN", "+${"%.1f".format(s.regenKm)}", "km", rl + cw * 1.16f, a.top + 82f * u, u, VALUE_U * u, t, 0.75f)
    }
}

/**
 * Page 4: tyres around a top view of the car (pressure big, temperature small, amber when low), and the three
 * temperatures that matter: battery, outside, cabin.
 */
class HealthArt : AaPage() {
    fun draw(c: Canvas, a: Rect, t: Float, tyres: List<Pair<Double, Int>>?, battMin: Int?, battMax: Int?, outside: Double?, cabin: Double?) {
        c.drawColor(ink(0))
        val u = a.height() / 100f
        val l = a.left + 5f * u; val mid = a.left + a.width() * 0.52f // the tyre layout needs a little more room
        cap(c, "TYRES  ·  PSI", l, a.top + 9f * u, u)

        // top view of the car, nose up, between the four readings
        val e0 = settle((t - 0.1f) / 1.0f)
        val cx = (l + mid) / 2f; val cy = a.top + 56f * u
        val w = 12f * u; val h = 32f * u * (0.9f + 0.1f * e0)
        val body = RectF(cx - w, cy - h, cx + w, cy + h)
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.5f * u; p.color = ink(150, (255 * e0).toInt())
        c.drawRoundRect(body, 7f * u, 9f * u, p)
        // glass: windscreen and rear window
        c.drawRoundRect(RectF(cx - w * 0.72f, cy - h * 0.48f, cx + w * 0.72f, cy - h * 0.18f), 2f * u, 2f * u, p)
        c.drawRoundRect(RectF(cx - w * 0.68f, cy + h * 0.42f, cx + w * 0.68f, cy + h * 0.62f), 2f * u, 2f * u, p)
        p.style = Paint.Style.FILL
        val labels = listOf("FRONT L", "FRONT R", "REAR L", "REAR R")
        for (i in 0..3) {
            val right = i % 2 == 1; val rear = i >= 2
            val wx = if (right) cx + w else cx - w; val wy = cy + (if (rear) 0.55f else -0.55f) * h
            val psi = tyres?.getOrNull(i)?.first; val temp = tyres?.getOrNull(i)?.second
            val low = psi != null && psi < 30
            val e = settle((t - 0.3f - i * 0.08f) / 0.9f)
            p.color = if (low) amber else ink(225, (255 * e).toInt())
            c.drawRoundRect(wx - 1.6f * u, wy - 5.5f * u, wx + 1.6f * u, wy + 5.5f * u, 1.2f * u, 1.2f * u, p)
            // reading beside the wheel, outward
            txt.typeface = regular; txt.textSize = VALUE_U * u
            txt.textAlign = if (right) Paint.Align.LEFT else Paint.Align.RIGHT
            val x = if (right) wx + 4f * u else wx - 4f * u
            txt.color = if (low) amber else ink(255, (255 * e).toInt())
            c.drawText(psi?.roundToInt()?.toString() ?: "––", x, wy + 6f * u, txt)
            txt.typeface = medium; txt.textSize = 4.2f * u; txt.color = ink(165, (255 * e).toInt()); txt.letterSpacing = 0.05f
            c.drawText(labels[i] + (temp?.let { " · $it°" } ?: ""), x, wy + 12.5f * u, txt); txt.letterSpacing = 0f
        }

        val dv = settle((t - 0.2f) / 0.9f); val my = (a.top + a.bottom) / 2f; val half = (a.height() / 2f - 8f * u) * dv
        p.color = ink(46); c.drawRect(mid - 0.12f * u, my - half, mid + 0.12f * u, my + half, p)

        val rl = mid + 5f * u
        cap(c, "TEMPERATURES", rl, a.top + 9f * u, u)
        val batt = if (battMin != null && battMax != null) (if (battMin == battMax) "$battMin°" else "$battMin–$battMax°") else "––"
        val warm = (battMax ?: 0) >= 40
        val row1 = cy - 0.55f * 32f * u + 6f * u; val row2 = cy + 0.55f * 32f * u + 6f * u
        stat(c, "BATTERY", batt, if (warm) "warm" else "", rl, row1, u, VALUE_U * u, t, 0.4f, if (warm) amber else null)
        stat(c, "OUTSIDE", outside?.let { "${it.roundToInt()}°" } ?: "––", "", rl, row2, u, VALUE_U * u, t, 0.5f)
        stat(c, "CABIN", cabin?.let { "${it.roundToInt()}°" } ?: "––", "", rl + (a.right - 5f * u - rl) / 2, row2, u, VALUE_U * u, t, 0.6f)
    }
}

/** Four dots at the bottom centre showing which page is up; the active one is a short bar. [pos] is fractional while sliding. */
fun pageDots(c: Canvas, a: Rect, pos: Float, n: Int, dark: Boolean) {
    val u = a.height() / 100f; val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val gap = 4.6f * u; val y = a.bottom - 3.2f * u; val x0 = (a.left + a.right) / 2f - gap * (n - 1) / 2f
    val g = if (dark) 255 else 0
    for (i in 0 until n) {
        val near = (1 - kotlin.math.abs(pos - i)).coerceIn(0f, 1f)
        p.color = Color.argb((70 + 185 * near).toInt(), g, g, g)
        val r = 0.7f * u; val wHalf = r + 1.3f * u * near
        val x = x0 + i * gap
        c.drawRoundRect(x - wHalf, y - r, x + wHalf, y + r, r, r, p)
    }
}


/**
 * Half screen (split screen) cards are too narrow for a whole page, so there each page is shown one column at a time,
 * at full size, and swiping steps through the columns. Column edges per page, as fractions of the 2:1 page width.
 */
val COLUMNS = listOf(floatArrayOf(0f, 0.635f, 1f), floatArrayOf(0f, SPLIT, 1f), floatArrayOf(0f, SPLIT, 1f), floatArrayOf(0f, 0.52f, 1f))
val CHARGE_PANEL = floatArrayOf(0.62f, 1f)

/** Narrower than this (width / height) and the pages go column by column. */
const val COMPACT_ASPECT = 1.6f

/** The 2:1 page rect that puts the column [x0]..[x1] (fractions of the page width) centred in [card], as tall as fits. */
fun columnRect(card: Rect, x0: Float, x1: Float): Rect {
    val h = minOf(card.height().toFloat(), card.width() / ((x1 - x0) * 2f)); val w = 2 * h
    val left = card.exactCenterX() - (x0 + x1) / 2 * w; val top = card.top + (card.height() - h) / 2
    return Rect(left.roundToInt(), top.roundToInt(), (left + w).roundToInt(), (top + h).roundToInt())
}

/** Narrowest shape the pages are laid out for (width / height). */
const val MIN_ASPECT = 2.0f

/** [full] if it's wide enough; otherwise the largest [MIN_ASPECT] rect centred in it (split screen, small windows). */
fun fitPage(full: Rect): Rect {
    if (full.height() == 0 || full.width() >= full.height() * MIN_ASPECT) return full
    val h = (full.width() / MIN_ASPECT).toInt(); val top = full.top + (full.height() - h) / 2
    return Rect(full.left, top, full.right, top + h)
}
