package com.akki.konatrip

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Plain-language driving style instead of a bare score. */
fun styleLabel(score: Int) = when { score >= 85 -> "Smooth"; score >= 65 -> "Moderate"; else -> "Brisk" }

/** "12% better than usual" style comparison against the average of all trips. */
fun vsUsual(per100: Double, usual: Double): Pair<String, Color>? {
    if (per100.isNaN() || usual.isNaN() || usual <= 0) return null
    val d = (per100 / usual - 1) * 100
    return when {
        abs(d) < 4 -> "About your usual" to Dim
        d < 0 -> "${(-d).roundToInt()}% better than usual" to Ink
        else -> "${d.roundToInt()}% more than usual" to Dim
    }
}

fun dayLabel(t: Long): String {
    val c = Calendar.getInstance(); val today = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
    c.timeInMillis = t
    val d = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
    c.timeInMillis = System.currentTimeMillis() - 86_400_000L
    return when (d) {
        today -> "Today"
        c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR) -> "Yesterday"
        else -> SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(t))
    }
}

fun hm(t: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

@Composable
fun TripsScreen(live: LiveState, open: (TripSummary) -> Unit) {
    val ctx = LocalContext.current
    val trips = remember(live.recording) { TripStore.list(ctx) }
    val usual = remember(trips) { allPer100(trips) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Header("Trips", if (trips.isEmpty()) "Every drive is recorded here automatically" else "${trips.size} ${if (trips.size == 1) "drive" else "drives"} · ${Units.df(trips.sumOf { it.km }, 0)} in total") }
        if (trips.isEmpty()) item {
            Panel { Note("No trips yet. Tap Start on the Car tab, then go for a drive. Each trip appears here with its route, energy and battery data.") }
        } else { item { WeekCard(trips, usual) }; item { AllTime(trips) }; item { SpeedEfficiency(trips, remember { CarStore.load(ctx).soh }) } }
        trips.groupBy { dayLabel(it.start) }.forEach { (day, list) ->
            item(key = "h$day") { Text(day.uppercase(), color = Dim, fontSize = 12.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp, start = 4.dp)) }
            items(list, key = { it.id }) { t -> TripCard(t, usual) { open(t) } }
        }
    }
}

/** kWh/100km across all logged trips. */
fun allPer100(trips: List<TripSummary>): Double {
    val km = trips.sumOf { it.km }
    return if (km >= 1) trips.sumOf { it.kwh } / km * 100 else Double.NaN
}

@Composable
private fun WeekCard(trips: List<TripSummary>, usual: Double) = Panel("Last 7 days") {
    val dayMs = 86_400_000L
    val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    val start = cal.timeInMillis - 6 * dayMs
    val days = (0..6).map { d -> trips.filter { it.start in (start + d * dayMs) until (start + (d + 1) * dayMs) } }
    val week = days.flatten()
    val weekAvg = allPer100(week)
    Row {
        Stat("Distance", f(Units.d(week.sumOf { it.km }), 0), Units.dU, Modifier.weight(1f), big = true)
        Stat("Energy", f(week.sumOf { it.kwh }, 1), "kWh", Modifier.weight(1f), big = true)
        Stat(Units.eU, Units.ef(weekAvg), "", Modifier.weight(1f), big = true)
    }
    val km = days.map { d -> d.sumOf { it.km } }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900)) }
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val w = size.width / 7; val top = max(1.0, km.max())
        km.forEachIndexed { i, v ->
            val h = (size.height * (v / top)).toFloat() * grow.value
            drawRoundRect(CardC.copy(alpha = 0f), Offset(i * w + w * .2f, 0f), Size(w * .6f, size.height), CornerRadius(8f)); drawRoundRect(Edge, Offset(i * w + w * .2f, size.height - 3f), Size(w * .6f, 3f), CornerRadius(2f))
            if (v > 0) drawRoundRect(Ink, Offset(i * w + w * .2f, size.height - h), Size(w * .6f, h), CornerRadius(8f))
        }
    }
    Row { (0..6).forEach { d -> Text(SimpleDateFormat("EEE", Locale.getDefault()).format(Date(start + d * dayMs)).take(3), color = Dim, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
    vsUsual(weekAvg, usual)?.let { (txt, _) -> Note("This week: ${txt.lowercase()}. Bars show distance per day.") }
}

/** Everything Kona Trips has logged, with regen turned into km at your average. */
@Composable
private fun AllTime(trips: List<TripSummary>) = Panel("All time") {
    val km = trips.sumOf { it.km }; val avg = allPer100(trips); val regen = trips.sumOf { it.regenKwh }
    Row {
        Stat("Distance", f(Units.d(km), 0), Units.dU, Modifier.weight(1f))
        Stat("Energy", f(trips.sumOf { it.kwh }), "kWh", Modifier.weight(1f))
        Stat("Average", Units.ef(avg), Units.eShort, Modifier.weight(1f))
    }
    Row {
        Stat("Regen", f(regen), "kWh", Modifier.weight(1f))
        Stat("Regen as range", if (avg.isNaN()) "–" else f(Units.d(regen / avg * 100), 0), Units.dU, Modifier.weight(1f))
        Stat("Avg score", "${trips.map { it.score }.average().roundToInt()}", "", Modifier.weight(1f))
    }
    Note("Since ${dateFmt(trips.last().start)}. Regen as range is how far the recovered energy takes you at your average.")
}

/** "Morning drive" etc., for trips whose places aren't known yet. */
fun partOfDay(t: Long) = when (Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Morning drive"; in 12..16 -> "Afternoon drive"; in 17..20 -> "Evening drive"; else -> "Night drive"
}

@Composable
private fun TripCard(t: TripSummary, usual: Double, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val route by produceState<List<Pair<Double, Double>>>(emptyList(), t.id) { value = withContext(Dispatchers.IO) { runCatching { TripStore.route(ctx, t.id) }.getOrDefault(emptyList()) } }
    val places by produceState<Pair<String, String>?>(null, t.id) { value = withContext(Dispatchers.IO) { TripStore.places(ctx, t.id) } }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardC).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RouteThumb(route, Ink, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Bg))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(places?.let { (a, b) -> if (a == b) "Around $a" else "$a → $b" } ?: partOfDay(t.start),
                color = Ink, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1)
            Text("${hm(t.start)} · ${Units.df(t.km)} · ${durFmt(t.minutes)}", color = Dim, fontSize = 13.sp)
            vsUsual(t.per100, usual)?.let { (txt, _) -> Text(txt, color = Dim, fontSize = 13.sp) }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(f(t.per100), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Light)
            Text(Units.eU, color = Dim, fontSize = 11.sp)
            Text("score ${t.score}", color = Dim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
fun RouteThumb(r: List<Pair<Double, Double>>, color: Color, modifier: Modifier) = Canvas(modifier) {
    if (r.size < 2) return@Canvas
    val la0 = r.minOf { it.first }; val la1 = r.maxOf { it.first }
    val lo0 = r.minOf { it.second }; val lo1 = r.maxOf { it.second }
    val cosLat = kotlin.math.cos(Math.toRadians((la0 + la1) / 2))
    val span = max((la1 - la0), (lo1 - lo0) * cosLat).takeIf { it > 1e-6 } ?: 1e-3
    val pad = size.width * .18f; val s = (size.width - 2 * pad) / span
    fun x(p: Pair<Double, Double>) = (size.width / 2 + ((p.second - (lo0 + lo1) / 2) * cosLat * s)).toFloat()
    fun y(p: Pair<Double, Double>) = (size.height / 2 - ((p.first - (la0 + la1) / 2) * s)).toFloat()
    val path = Path().apply { r.forEachIndexed { i, p -> if (i == 0) moveTo(x(p), y(p)) else lineTo(x(p), y(p)) } }
    drawPath(path, color.copy(alpha = .25f), style = Stroke(9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(Dim, 5f, Offset(x(r.first()), y(r.first())))
    drawCircle(Ink, 5f, Offset(x(r.last()), y(r.last())))
}
