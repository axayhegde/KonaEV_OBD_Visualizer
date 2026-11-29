package com.akki.konatrip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

// Black and white, like the Tesla app. Colour is reserved: Blue for the one primary action,
// Amber for "check this", Red for a real problem. Everything else is white or grey.
val Bg = Color(0xFF000000)
val CardC = Color(0xFF141414)
val Edge = Color(0xFF2B2B2B)
val Ink = Color(0xFFF5F5F5)
val Dim = Color(0xFF8A8A8A)
val Soft = Color(0xFFB5B5B5) // second data series
val Accent = Ink             // "good" is just white
val Blue = Color(0xFF3E6AE1)
val Amber = Color(0xFFE5A93B)
val Red = Color(0xFFE5484D)

/** Efficiency numbers stay white; the number itself carries the meaning. */
fun consColor(v: Double): Color = if (v.isNaN()) Dim else Ink

fun f(v: Double?, d: Int = 1): String = if (v == null || v.isNaN()) "–" else "%.${d}f".format(v)
fun f(v: Int?): String = v?.toString() ?: "–"
fun dateFmt(t: Long): String = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(t))
fun durFmt(min: Double): String = if (min < 60) "${min.roundToInt()} min" else "${(min / 60).toInt()} h ${(min % 60).roundToInt()} min"

@Composable
fun Header(title: String, sub: String? = null) = Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
    Text(title, fontSize = 30.sp, fontWeight = FontWeight.Medium, color = Ink, letterSpacing = (-0.5).sp)
    if (sub != null) Text(sub, color = Dim, fontSize = 14.sp)
}

@Composable
fun Panel(title: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(CardC).padding(18.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
) {
    if (title != null) Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    content()
}

@Composable
fun Stat(label: String, value: String, unit: String = "", modifier: Modifier = Modifier, color: Color = Ink, big: Boolean = false) =
    Column(modifier) {
        Text(label, color = Dim, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, color = color, fontSize = if (big) 38.sp else 22.sp, fontWeight = if (big) FontWeight.Light else FontWeight.Normal)
            if (unit.isNotEmpty()) Text(" $unit", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = if (big) 6.dp else 3.dp))
        }
    }

@Composable
fun Note(text: String) = Text(text, color = Dim, fontSize = 13.sp, lineHeight = 18.sp)

@Composable
fun SocRing(soc: Double?, rangeKm: Double?, per100: Double) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
    Box(Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(230.dp)) {
            val sw = 18.dp.toPx()
            val tl = Offset(sw / 2, sw / 2)
            val sz = Size(size.width - sw, size.height - sw)
            drawArc(Edge, 135f, 270f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            if (soc != null) {
                val c = if (soc > 30) Accent else if (soc > 15) Amber else Red
                drawArc(c, 135f, 270f * (soc / 100).toFloat().coerceIn(0.01f, 1f), false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(soc?.let { "${it.roundToInt()}%" } ?: "––", fontSize = 56.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text(rangeKm?.let { "${it.roundToInt()} km left" } ?: "range when connected", color = if (rangeKm != null) Accent else Dim, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        }
    }
    Text("Range based on your recent ${f(per100)} kWh/100km", color = Dim, fontSize = 13.sp)
    }
}

@Composable
fun PowerBar(kw: Double?) = Panel("Power") {
    val k = kw ?: 0.0
    Row(verticalAlignment = Alignment.Bottom) {
        Text(f(kw), color = if (k < -0.5) Blue else Ink, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
        Text(" kW", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
        Spacer(Modifier.weight(1f))
        Text(if (kw == null) "" else if (k < -0.5) "Regenerating" else if (k > 0.5) "Drawing" else "Idle", color = if (k < -0.5) Blue else Dim, modifier = Modifier.padding(bottom = 8.dp))
    }
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
        val mid = size.width / 3 // regen side: up to ~70 kW, drive side up to ~100 kW (39 kWh Kona)
        drawRoundRect(Edge, cornerRadius = CornerRadius(5.dp.toPx()))
        if (k >= 0) drawRect(Amber, Offset(mid, 0f), Size((size.width - mid) * min(k / 100.0, 1.0).toFloat(), size.height))
        else { val w = mid * min(-k / 70.0, 1.0).toFloat(); drawRect(Blue, Offset(mid - w, 0f), Size(w, size.height)) }
        drawRect(Ink, Offset(mid - 1.5f, -4f), Size(3f, size.height + 8f))
    }
    Row { Text("◀ regen", color = Dim, fontSize = 11.sp); Spacer(Modifier.weight(1f)); Text("drive ▶", color = Dim, fontSize = 11.sp) }
}

/**
 * Time chart of one or more series over the trip (NaN = gap). [cursor] (0..1) draws the replay position
 * and its value. Series are downsampled to ~400 points so long trips stay smooth.
 */
@Composable
fun LineChart(series: List<Pair<List<Double>, Color>>, unit: String, digits: Int = 0, cursor: Float? = null, names: List<String> = emptyList(), xEnd: String? = null) {
    val ds = remember(series) {
        series.map { (raw, c) -> (if (raw.size <= 400) raw else List(400) { i -> raw[i * raw.size / 400] }) to c }
    }
    val all = ds.flatMap { it.first }.filter { !it.isNaN() }
    if (all.size < 2) { Note("No data"); return }
    val lo = all.min(); val hi = all.max(); val span = (hi - lo).takeIf { it > 1e-6 } ?: 1.0
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (cursor != null) {
            ds.forEachIndexed { k, (v, c) ->
                val x = v.getOrNull(((v.size - 1) * cursor).roundToInt()) ?: Double.NaN
                Text(f(x, digits), color = c, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (k < ds.size - 1) Text("  /  ", color = Dim)
            }
            Text(" $unit", color = Dim, fontSize = 13.sp)
        } else names.forEachIndexed { k, n -> Text("● ", color = ds[k].second, fontSize = 12.sp); Note("$n   ") }
        Spacer(Modifier.weight(1f))
        Note("${f(lo, digits)} – ${f(hi, digits)} $unit")
    }
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        fun y(x: Double) = size.height * (1 - ((x - lo) / span)).toFloat()
        if (lo < 0 && hi > 0) drawLine(Edge, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 2f)
        ds.forEachIndexed { k, (v, color) ->
            val p = Path(); var pen = false
            v.forEachIndexed { i, x ->
                if (x.isNaN()) { pen = false; return@forEachIndexed }
                val px = size.width * i / (v.size - 1)
                if (pen) p.lineTo(px, y(x)) else p.moveTo(px, y(x)); pen = true
            }
            if (k == 0 && ds.size == 1) {
                val fill = Path().apply { addPath(p); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = .25f), Color.Transparent)))
            }
            drawPath(p, color, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
        }
        if (cursor != null) {
            val cx = size.width * cursor
            drawLine(Ink.copy(alpha = .6f), Offset(cx, 0f), Offset(cx, size.height), 2f)
            ds.forEach { (v, c) ->
                val x = v.getOrNull(((v.size - 1) * cursor).roundToInt())
                if (x != null && !x.isNaN()) drawCircle(c, 5.dp.toPx(), Offset(cx, y(x)))
            }
        }
    }
    if (xEnd != null) Row { Note("0"); Spacer(Modifier.weight(1f)); Note(xEnd) }
}

@Composable
fun CellBars(cells: List<Double?>) {
    val v = cells.filterNotNull()
    val lo = v.min(); val hi = v.max(); val base = lo - 0.02
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        val w = size.width / v.size
        v.forEachIndexed { i, x ->
            val h = size.height * ((x - base) / (hi - base + 1e-6)).toFloat()
            drawRect(if (x == lo) Red else if (x == hi) Blue else Accent.copy(alpha = .8f), Offset(i * w + w * .15f, size.height - h), Size(w * .7f, h))
        }
    }
    Row { Note("cell 1"); Spacer(Modifier.weight(1f)); Note("cell ${v.size}") }
}

@Composable
fun Chip(text: String, color: Color, modifier: Modifier = Modifier) = Text(
    text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
    modifier = modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = .14f)).padding(horizontal = 10.dp, vertical = 4.dp),
)

fun scoreColor(s: Int) = Ink
