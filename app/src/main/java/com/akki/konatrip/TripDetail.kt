package com.akki.konatrip

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private fun List<Sample>.vals(f: (Sample) -> Double) = map(f).filter { !it.isNaN() }
private fun List<Double>.firstOr() = firstOrNull() ?: Double.NaN
private fun List<Double>.lastOr() = lastOrNull() ?: Double.NaN

/** kWh/100km around sample [i], smoothed over ~10 s. */
private fun instPer100(s: List<Sample>, i: Int): Double {
    val w = s.subList(max(0, i - 5), min(s.size, i + 5))
    val kw = w.vals { it.kw }.average(); val kmh = w.vals { it.kmh }.average()
    return if (kmh > 5) kw / kmh * 100 else Double.NaN
}

/** Per-sample distance (km) and energy (kWh) from the start, used as the x axis and for running averages. */
private class TripSeries(val s: List<Sample>) {
    val km: DoubleArray
    val kwh: DoubleArray
    init {
        km = DoubleArray(s.size); kwh = DoubleArray(s.size)
        var d = 0.0; var e = 0.0; var prev: Sample? = null
        for (i in s.indices) {
            val x = s[i]
            if (i > 0) {
                val dt = (x.t - s[i - 1].t) / 1000.0
                if (dt in 0.0..10.0 && !x.kw.isNaN()) e += x.kw * dt / 3600
            }
            if (!x.lat.isNaN()) { prev?.let { d += distKm(it, x) }; prev = x }
            km[i] = d; kwh[i] = e
        }
    }
    val totalKm = km.lastOrNull() ?: 0.0
    /** Distance on the x axis when GPS worked, otherwise minutes. */
    val byKm = totalKm >= 0.5
    val x = DoubleArray(s.size) { if (byKm) Units.d(km[it]) else (s[it].t - s.first().t) / 60000.0 }

    private fun idx(v: Double): Int { var lo = 0; var hi = x.size - 1; while (lo < hi) { val m = (lo + hi) / 2; if (x[m] < v) lo = m + 1 else hi = m }; return lo }

    /** [f] averaged over [n] equal slices of the x axis: smooth, and comparable between charts. */
    fun binned(n: Int = 160, f: (Sample) -> Double): List<Double> {
        val end = x.lastOrNull() ?: return emptyList()
        return List(n) { b ->
            val a = idx(end * b / n); val z = max(a + 1, idx(end * (b + 1) / n))
            s.subList(a, min(z, s.size)).map(f).filter { !it.isNaN() }.average()
        }
    }

    /** kWh/100km for each ~1 km stretch. */
    fun efficiencyBars(): List<Double> {
        if (!byKm) return emptyList()
        val n = totalKm.roundToInt().coerceIn(6, 40)
        return List(n) { b ->
            val a = idx(totalKm * b / n); val z = idx(totalKm * (b + 1) / n)
            val dk = km[z] - km[a]
            if (dk > 0.05) (kwh[z] - kwh[a]) / dk * 100 else Double.NaN
        }
    }

    /** Replay position (0..1 of samples) for a point [frac] along the x axis. */
    fun posAt(frac: Float): Float = if (x.size < 2) 0f else idx((x.last()) * frac).toFloat() / (x.size - 1)
    val xMax get() = x.lastOrNull()?.takeIf { it > 0 } ?: 1.0
    val xUnit get() = if (byKm) Units.dU else "min"

    fun cursor(i: Int) = ((x.getOrNull(i) ?: 0.0) / max(1e-9, x.lastOrNull() ?: 1.0)).toFloat()
}

@Composable
fun TripDetail(t: TripSummary, back: () -> Unit) {
    val ctx = LocalContext.current
    val s = remember(t.id) { TripStore.samples(ctx, t.id) }
    val ts = remember(s) { TripSeries(s) }
    val usual = remember { allPer100(TripStore.list(ctx)) }
    val places by produceState<Pair<String, String>?>(null, t.id) { value = withContext(Dispatchers.IO) { TripStore.places(ctx, t.id) } }
    var pos by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    var speedX by remember { mutableIntStateOf(30) }
    var confirm by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }

    LaunchedEffect(playing, speedX) {
        if (!playing || s.size < 2) return@LaunchedEffect
        val durMs = max(1L, s.last().t - s.first().t).toFloat()
        if (pos >= 1f) pos = 0f
        var last = withFrameMillis { it }
        while (pos < 1f) {
            val now = withFrameMillis { it }
            pos = min(1f, pos + (now - last) * speedX / durMs)
            last = now
        }
        playing = false
    }

    val i = if (s.isEmpty()) 0 else ((s.size - 1) * pos).roundToInt()
    val cur = s.getOrNull(i)
    val gpsAt = remember(i, s) { (i downTo 0).firstOrNull { !s[it].lat.isNaN() }?.let { s[it] } }
    val c = if (playing || pos > 0f) ts.cursor(i) else null

    Screen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back) { Text("‹ Trips", color = Ink, fontSize = 16.sp) }
            Spacer(Modifier.weight(1f))
            // everything logged on this trip, as one JSON file with each column described (for AI or a spreadsheet)
            TextButton(onClick = { runCatching { TripExport.shareTrip(ctx, t) } }) { Text("Export", color = Ink) }
            TextButton(onClick = { confirm = true }) { Text("Delete", color = Red) }
        }
        Header(places?.let { (a, b) -> if (a == b) "Around $a" else "$a → $b" } ?: partOfDay(t.start),
            "${dayLabel(t.start)} · ${hm(t.start)} – ${hm(t.end)}")

        // ---- Hero: the one number that matters, with context ----
        Panel {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Units.ef(t.per100), color = Ink, fontSize = 52.sp, fontWeight = FontWeight.Light)
                Text(" ${Units.eU}", color = Dim, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
            }
            vsUsual(t.per100, usual)?.let { (txt, _) -> Note(txt) }
            Row {
                Stat("Distance", f(Units.d(t.km)), Units.dU, Modifier.weight(1f))
                Stat("Time", durFmt(t.minutes), "", Modifier.weight(1f))
                Stat("Energy", f(t.kwh, 1), "kWh", Modifier.weight(1f))
            }
            Row {
                Stat("Battery used", f(t.socStart - t.socEnd, 0), "%", Modifier.weight(1f))
                Stat("Avg speed", f(Units.spd(t.avgKmh), 0), Units.sU, Modifier.weight(1f))
                // what this trip cost at home, with ~10% charging losses
                Stat("Cost", "₹" + f(t.kwh * Prefs.tariff(ctx) * 1.1, 0), "", Modifier.weight(1f))
            }
        }

        // ---- Driving style ----
        Panel("Driving style") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StyleGauge(t.score, Modifier.size(140.dp, 84.dp))
                Column(Modifier.padding(start = 16.dp)) {
                    Text(styleLabel(t.score), color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Note("${t.score} of 100")
                }
            }
            Note("100 means very gentle. The score drops with hard acceleration (${t.hardAccel} this trip), hard braking (${t.hardBrake}), time spent pushing hard on the pedal or brakes, and time above 110 km/h (${(t.fastShare * 100).roundToInt()}%).")
            val notes = tips(t).map { Ink to it } + insights(t, s)
            if (notes.isNotEmpty()) Text("What affected this trip", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            notes.forEach { (dot, text) ->
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(dot))
                    Text(text, color = Ink, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }

        // ---- Map + replay ----
        TripMap(s, gpsAt, Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(20.dp)))
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Ink).clickable { playing = !playing }, contentAlignment = Alignment.Center) {
                    Text(if (playing) "❚❚" else "▶", color = Bg, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.padding(start = 14.dp).weight(1f)) {
                    Text(cur?.let { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it.t)) } ?: "–", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Note(if (cur == null) "" else "Replay the trip · ${durFmt((cur.t - s.first().t) / 60000.0)} in")
                }
            }
            Slider(value = pos, onValueChange = { playing = false; pos = it },
                colors = SliderDefaults.colors(thumbColor = Ink, activeTrackColor = Ink, inactiveTrackColor = Edge))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Note("Replay speed  ")
                listOf(10, 30, 60, 120).forEach { x -> Chip("${x}×", if (x == speedX) Ink else Dim, Modifier.clickable { speedX = x }) }
            }
            if (cur != null) {
                val km = ts.km[i]; val kwh = ts.kwh[i]
                val avg = if (km >= 1) kwh / km * 100 else Double.NaN
                val kmh = s.subList(max(0, i - 5), min(s.size, i + 6)).vals { it.kmh }.average()
                Row {
                    Stat("Speed", f(Units.spd(kmh), 0), Units.sU, Modifier.weight(1f))
                    Stat("Battery", f(cur.soc, 0), "%", Modifier.weight(1f))
                    Stat("Energy so far", f(kwh, 2), "kWh", Modifier.weight(1f))
                }
            }
        }

        // ---- Graphs that tell a story (tap or drag on any graph to move the replay) ----
        val scrub: (Float) -> Unit = { fx -> playing = false; pos = ts.posAt(fx) }
        val bars = remember(ts) { ts.efficiencyBars() }
        if (bars.isNotEmpty()) Panel("Energy use along the way") {
            Note("kWh/100km for each stretch of road (bars stay in kWh/100km so regen can go below zero).")
            EnergyBars(bars, t.per100, Units.d(ts.totalKm), c, scrub)
            val ok = bars.filter { !it.isNaN() }
            StatLine("Worst stretch" to "${f(ok.maxOrNull())} kWh/100", "Regen" to "${f(t.regenKwh, 2)} kWh",
                "Regen as range" to Units.df(t.regenKwh / t.per100 * 100))
        }
        remember(s, t.kwh) { energySplit(s, t.kwh) }?.let { (drive, aux) -> Panel("Where the energy went") {
            val tot = drive + aux
            Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
                if (drive > 0) Box(Modifier.weight(drive.toFloat()).height(10.dp).background(Ink))
                if (aux > 0) Box(Modifier.weight(aux.toFloat()).height(10.dp).background(Dim))
            }
            Row {
                Stat("Driving", "${(drive / tot * 100).roundToInt()}", "%  ·  ${f(drive, 1)} kWh", Modifier.weight(1f))
                Stat("Climate + electronics", "${(aux / tot * 100).roundToInt()}", "%  ·  ${f(aux, 1)} kWh", Modifier.weight(1f))
            }
            Note("Estimated. The car keeps its own Driving / Climate / Electronics split to itself, so climate + electronics here is what it drew while standing still (${f(aux / max(t.minutes / 60, 1e-6), 2)} kW), over the whole trip.")
        } }
        Panel("Battery level") {
            TripChart(listOf(Series(remember(ts) { ts.binned { it.soc } }, Ink, "Battery")), "%", ts.xMax, ts.xUnit, c, scrub)
        }
        Panel("Speed") {
            val sp = remember(ts) { ts.binned(240) { Units.spd(it.kmh) } }
            val v = s.vals { it.kmh }
            TripChart(listOf(Series(sp, Ink, "Speed")), Units.sU, ts.xMax, ts.xUnit, c, scrub, yFloor = 0.0, ref = Units.spd(t.avgKmh) to "avg ${f(Units.spd(t.avgKmh), 0)}")
            StatLine("Top" to "${f(Units.spd(t.maxKmh), 0)} ${Units.sU}", "In traffic" to if (v.isEmpty()) "–" else "${(v.count { it < 10 } * 100 / v.size)}% of time",
                "Stopped" to if (v.isEmpty()) "–" else "${(v.count { it < 3 } * 100 / v.size)}% of time")
        }
        TempPanel(s, ts, c, scrub)
        Panel("Elevation") {
            val al = remember(ts) { ts.binned { it.alt } }
            TripChart(listOf(Series(al, Soft, "Height above sea level")), "m", ts.xMax, ts.xUnit, c, scrub)
            val ok = al.filter { !it.isNaN() }
            StatLine("Lowest" to "${f(ok.minOrNull(), 0)} m", "Highest" to "${f(ok.maxOrNull(), 0)} m", "Climbed" to "${t.climbM.roundToInt()} m ↑ ${t.descentM.roundToInt()} m ↓")
            Note("From the phone's GPS, accurate to about ±10 m.")
        }

        // ---- Battery details, for when you want everything ----
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { details = !details }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Battery details", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (details) "Hide ▴" else "Show ▾", color = Dim)
        }
        AnimatedVisibility(details) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BatteryPanel(s)
                Panel("Battery temperature") {
                    val lo = remember(ts) { ts.binned { it.battMinC } }; val hi = remember(ts) { ts.binned { it.battC } }
                    val mid = remember(ts) { lo.zip(hi) { a, b -> (a + b) / 2 } }
                    val tc = { v: List<Double> -> v.map { Units.t(it) } }
                    TripChart(listOf(Series(tc(mid), Ink, "Battery"), Series(tc(remember(ts) { ts.binned { it.inletC } }), Dim, "Coolant", dashed = true)), Units.tU, ts.xMax, ts.xUnit, c, scrub, band = tc(lo) to tc(hi))
                    val all = s.vals { it.battC }; val mins = s.vals { it.battMinC }
                    StatLine("Start" to Units.deg(mid.firstOrNull { !it.isNaN() }), "End" to Units.deg(mid.lastOrNull { !it.isNaN() }),
                        "Range" to battRange(mins.minOrNull()?.roundToInt(), all.maxOrNull()?.roundToInt()))
                    Note("The band is the coolest to warmest battery module. 15 to 35 °C is ideal; outside that the car limits power and charging.")
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete this trip?") },
        confirmButton = { TextButton(onClick = { TripStore.delete(ctx, t.id); confirm = false; back() }) { Text("Delete", color = Red) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep") } },
    )
}

/** Plain-language observations about the trip. */
private fun insights(t: TripSummary, s: List<Sample>): List<Pair<Color, String>> = buildList {
    if (t.climbM + t.descentM > 20) add(Dim to "You climbed ${t.climbM.roundToInt()} m and came down ${t.descentM.roundToInt()} m. Climbs cost energy; descents give some back through regen.")
    val temp = s.vals { it.battC }
    if (temp.isNotEmpty()) {
        val lo = temp.min().roundToInt(); val hi = temp.max().roundToInt()
        if (hi > 40) add(Amber to "The battery reached ${Units.deg(hi.toDouble())}, which is warm; the car may limit power to protect it.")
    }
}


@Composable
fun StyleGauge(score: Int, modifier: Modifier) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(score) { a.animateTo(score / 100f, tween(1000)) }
    Canvas(modifier) {
        val sw = 14.dp.toPx(); val d = min(size.width, size.height * 2) - sw
        val tl = Offset((size.width - d) / 2, sw / 2)
        listOf(0f to Edge, 65f to Edge, 85f to Edge).forEachIndexed { k, (from, col) ->
            val to = listOf(65f, 85f, 100f)[k]
            drawArc(col.copy(alpha = .25f), 180f + from * 1.8f, (to - from) * 1.8f, false, tl, Size(d, d), style = Stroke(sw))
        }
        drawArc(Ink, 180f, 180f * a.value, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
    }
}

@Composable
private fun BatteryPanel(s: List<Sample>) = Panel("Battery during this trip") {
    val kw = s.vals { it.kw }; val v = s.vals { it.volt }; val a = s.vals { it.amp }
    val temp = s.vals { it.battC }; val spread = s.vals { (it.cellMax - it.cellMin) * 1000 }
    val cellMin = s.vals { it.cellMin }; val aux = s.vals { it.auxV }
    if (kw.isEmpty()) { Note("No battery data in this trip."); return@Panel }
    Row {
        Stat("Peak power", f(kw.max(), 0), "kW", Modifier.weight(1f))
        Stat("Peak regen", f(-min(0.0, kw.min()), 0), "kW", Modifier.weight(1f))
        Stat("Peak current", f(a.maxOrNull(), 0), "A", Modifier.weight(1f))
    }
    Row {
        Stat("Voltage", if (v.isEmpty()) "–" else "${v.min().roundToInt()}–${v.max().roundToInt()}", "V", Modifier.weight(1f))
        Stat("Temp", "${f(Units.t(temp.firstOr()), 0)}→${f(Units.t(temp.lastOr()), 0)}", Units.tU, Modifier.weight(1f))
        Stat("12 V min", f(aux.minOrNull()), "V", Modifier.weight(1f))
    }
    Row {
        Stat("Lowest cell", f(cellMin.minOrNull(), 2), "V", Modifier.weight(1f))
        Stat("Max spread", f(spread.maxOrNull(), 0), "mV", Modifier.weight(1f), spread.maxOrNull()?.let { if (it < 60) Ink else Amber } ?: Ink)
        Spacer(Modifier.weight(1f))
    }
    Note("Voltage sags under load and the cell spread widens when you accelerate hard; both recover when you ease off.")
}

@Composable
fun TripMap(s: List<Sample>, at: Sample?, modifier: Modifier) {
    val pts = remember(s) { s.filter { !it.lat.isNaN() } }
    if (pts.size < 2) { Box(modifier.background(CardC), contentAlignment = Alignment.Center) { Note("No GPS track for this trip") }; return }
    AndroidView(modifier = modifier, onRelease = { it.onDetach() }, factory = { c ->
        MapView(c).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            // dark grey map: greyscale, then invert and dim
            overlayManager.tilesOverlay.setColorFilter(android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(floatArrayOf(
                -.21f, -.72f, -.07f, 0f, 255f,
                -.21f, -.72f, -.07f, 0f, 255f,
                -.21f, -.72f, -.07f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            )).apply { postConcat(android.graphics.ColorMatrix().apply { setScale(.7f, .7f, .7f, 1f) }) }))
            // Colour each stretch by smoothed consumption, in 2 kWh/100km steps
            var line: Polyline? = null
            var lineColor = 0
            for (i in 1 until pts.size) {
                val per100 = instPer100(pts, i)
                val col = consColor(if (per100.isNaN()) per100 else (per100 / 2).roundToInt() * 2.0).toArgb()
                val l = line?.takeIf { lineColor == col } ?: Polyline(this).also { p ->
                    p.outlinePaint.color = col
                    p.outlinePaint.strokeWidth = 12f
                    p.outlinePaint.strokeCap = Paint.Cap.ROUND
                    p.addPoint(GeoPoint(pts[i - 1].lat, pts[i - 1].lon))
                    overlays.add(p); line = p; lineColor = col
                }
                l.addPoint(GeoPoint(pts[i].lat, pts[i].lon))
            }
            // Start / end pins and the replay car
            fun dot(fill: Int, ring: Int, px: Int) = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(fill); setStroke(px / 6, ring); setSize(px, px)
            }
            listOf(pts.first() to Dim, pts.last() to Ink).forEach { (p, col) ->
                overlays.add(Marker(this).apply {
                    position = GeoPoint(p.lat, p.lon); icon = dot(col.toArgb(), Bg.toArgb(), 36)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); setInfoWindow(null)
                })
            }
            val car = Marker(this).apply {
                icon = dot(Ink.toArgb(), Bg.toArgb(), 52)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); setInfoWindow(null)
                position = GeoPoint(pts.first().lat, pts.first().lon)
            }
            overlays.add(car)
            tag = car
            val box = BoundingBox.fromGeoPoints(pts.map { GeoPoint(it.lat, it.lon) }).increaseByScale(1.25f)
            addOnFirstLayoutListener { _, _, _, _, _ -> zoomToBoundingBox(box, false) }
        }
    }, update = { map ->
        if (at != null) { (map.tag as Marker).position = GeoPoint(at.lat, at.lon); map.invalidate() }
    })
}

/**
 * Outside, cabin and battery temperature over the trip (read from the car about every 8 seconds), on one chart.
 * Shown whenever the trip has any of them.
 */
@Composable
private fun TempPanel(s: List<Sample>, ts: TripSeries, c: Float?, scrub: (Float) -> Unit) {
    val out = remember(ts) { ts.binned { it.outC }.map { Units.t(it) } }
    val cab = remember(ts) { ts.binned { it.inC }.map { Units.t(it) } }
    val bat = remember(ts) { ts.binned { (it.battC + it.battMinC) / 2 }.map { Units.t(it) } }
    if ((out + cab + bat).none { !it.isNaN() }) return
    Panel("Temperatures") {
        TripChart(listOf(Series(out, Ink, "Outside"), Series(cab, Soft, "Cabin"), Series(bat, Dim, "Battery", dashed = true)), Units.tU, ts.xMax, ts.xUnit, c, scrub)
        fun span(f: (Sample) -> Double) = s.vals(f).let { v -> if (v.isEmpty()) "–" else if (v.first().roundToInt() == v.last().roundToInt()) Units.deg(v.first()) else "${Units.deg(v.first())} → ${Units.deg(v.last())}" }
        StatLine("Outside" to span { it.outC }, "Cabin" to span { it.inC }, "Battery" to span { (it.battC + it.battMinC) / 2 })
        val cabin = s.vals { it.inC }; val outside = s.vals { it.outC }
        if (cabin.isNotEmpty() && outside.isNotEmpty()) {
            val d = cabin.average() - outside.average()
            Note(if (kotlin.math.abs(d) < 2) "The cabin stayed about as warm as outside." else "The cabin was on average ${f(kotlin.math.abs(Units.dt(d)), 0)}° ${if (d < 0) "cooler" else "warmer"} than outside.")
        }
    }
}
