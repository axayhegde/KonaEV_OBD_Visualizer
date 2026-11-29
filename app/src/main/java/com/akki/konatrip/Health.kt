package com.akki.konatrip

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.roundToInt

private data class Check(val name: String, val value: String, val verdict: String, val color: Color)

@Composable
fun HealthScreen(s: LiveState, car: CarData, savedAt: Long) = Screen {
    val live = s.running && s.car.socBms != null // answering now (driving, parked or charging)
    Header("Health", if (live) "Live from your car" else if (savedAt == 0L) "Not read from the car yet" else "Last read ${agoFmt(savedAt)}")
    if (car.socBms == null && car.soh == null) {
        Panel("No readings yet") {
            Note("Switch the car on, then tap the Bluetooth button at the top of the Car tab. Within a minute you'll see battery health, every cell voltage, temperatures, the 12 V battery and tyre pressures here.")
            Note("Readings are kept, so this page still works when the car is parked and the dongle is asleep.")
        }
        return@Screen
    }

    // Hero: battery health ring
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ring(car.soh, if ((car.soh ?: 100.0) >= 88) Accent else Amber, Modifier.size(150.dp))
            Column(Modifier.padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(sohVerdict(car.soh), color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Note("Battery health")
                car.soh?.let { Text("≈ ${f(it / 100 * CAPACITY_KWH)} of ${f(CAPACITY_KWH)} kWh", color = Ink, fontSize = 15.sp) }
                Note("How much the battery holds compared with when it was new.")
            }
        }
    }

    // Checks
    Panel("Checks") {
        checks(car).forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(c.color))
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(c.name, color = Ink, fontSize = 15.sp)
                    Note(c.value)
                }
                Text(c.verdict, color = c.color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    // Battery pack: one square per cell
    Panel("Battery cells") {
        val cells = car.cells.filterNotNull()
        if (cells.size < 10) Note("Cell voltages appear after about 30 seconds connected.")
        else {
            CellMap(car.cells)
            val lo = car.cells.indexOfFirst { it == cells.min() } + 1; val hi = car.cells.indexOfFirst { it == cells.max() } + 1
            if (cells.min() == cells.max()) Stat("Every cell", "%.2f".format(cells.min()), "V", Modifier.fillMaxWidth())
            else Row {
                Stat("Lowest", "%.2f".format(cells.min()), "V · #$lo", Modifier.weight(1f))
                Stat("Highest", "%.2f".format(cells.max()), "V · #$hi", Modifier.weight(1f))
            }
            Note("Each square is one of the ${cells.size} cells. White is on the average and grey is further off. The car reports cells in 0.02 V steps, so a well-balanced pack often shows one value.")
        }
    }

    // Tyres
    Panel("Tyres") {
        val t = car.tyres
        if (t == null) Note("Tyre readings appear after about 30 seconds connected.")
        else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(48.dp), horizontalAlignment = Alignment.End) { Tyre(t[0]); Tyre(t[2]) }
                CarTop(Modifier.padding(horizontal = 16.dp).width(90.dp).height(170.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(48.dp)) { Tyre(t[1]); Tyre(t[3]) }
            }
            Note("Front at the top. Check the label on the driver's door frame for the recommended pressure.")
        }
    }

    // Temperatures
    Panel("Temperatures") { InsideOutside(car) }

    // Lifetime. CED/CEC count everything the battery ever gave out / took in (plug and regen alike), so
    // CED − CEC is just the charge level change. They count from when the pack was new, which may not match the odometer.
    Panel("Lifetime") {
        val out = car.cedKwh
        Stat("Odometer", car.odoKm?.let { "%,d".format(it) } ?: "–", "km", big = true)
        Row {
            Stat("Battery cycles", out?.let { "%,d".format((it / CAPACITY_KWH).roundToInt()) } ?: "–", "full", Modifier.weight(1f))
            Stat("Time switched on", car.opHours?.let { "%,d".format(it.roundToInt()) } ?: "–", "h", Modifier.weight(1f))
        }
        Row {
            Stat("Energy out", out?.let { f(it / 1000, 1) } ?: "–", "MWh", Modifier.weight(1f))
            Stat("Energy in", car.cecKwh?.let { f(it / 1000, 1) } ?: "–", "MWh", Modifier.weight(1f))
        }
        Note("Battery cycles = all energy the battery has given out ÷ ${f(CAPACITY_KWH)} kWh.")
    }

    Note("Readings use community-documented codes for the 2019–2023 Kona Electric. If one looks wrong, use Share debug data in Setup.")
}

private fun checks(c: CarData): List<Check> {
    val cells = c.cells.filterNotNull()
    val spread = if (cells.size > 10) (cells.max() - cells.min()) * 1000 else null
    val aux = c.auxV
    return listOf(
        Check("Cell balance", spread?.let { "${it.roundToInt()} mV between highest and lowest cell" } ?: "–",
            when { spread == null -> "–"; spread < 20 -> "Excellent"; spread < 40 -> "Good"; spread < 80 -> "Fair"; else -> "Check" },
            when { spread == null -> Dim; spread < 40 -> Accent; spread < 80 -> Amber; else -> Red }),
        Check("Battery temperature", c.battMinC?.let { "${it}–${c.battMaxC} °C" } ?: "–",
            when { c.battMaxC == null -> "–"; c.battMaxC > 40 -> "Warm"; (c.battMinC ?: 20) < 10 -> "Cold"; else -> "Optimal" },
            when { c.battMaxC == null -> Dim; c.battMaxC > 40 || (c.battMinC ?: 20) < 10 -> Amber; else -> Accent }),
        Check("12 V battery", aux?.let { "${f(it)} V" } ?: "–",
            when { aux == null -> "–"; aux >= 13.2 -> "Charging"; aux >= 12.4 -> "Healthy"; aux >= 12.0 -> "Low-ish"; else -> "Low" },
            when { aux == null -> Dim; aux >= 12.4 -> Accent; aux >= 12.0 -> Amber; else -> Red }),
    )
}

@Composable
fun Ring(pct: Double?, color: Color, modifier: Modifier, small: Boolean = false) = Box(modifier, contentAlignment = Alignment.Center) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(pct) { a.animateTo(((pct ?: 0.0) / 100).toFloat(), tween(1200)) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
        val sw = (if (small) 9 else 14).dp.toPx()
        val tl = Offset(sw / 2, sw / 2); val sz = Size(size.width - sw, size.height - sw)
        drawArc(Edge, 135f, 270f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        drawArc(color, 135f, 270f * a.value, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
    }
    Text(pct?.let { "${f(it)}%" } ?: "–", color = Ink, fontSize = if (small) 20.sp else 30.sp, fontWeight = if (small) FontWeight.Medium else FontWeight.Bold)
}

@Composable
fun CellMap(cells: List<Double?>, ripple: Boolean = false) {
    val v = cells.filterNotNull(); val mean = v.average()
    val lo = v.min(); val hi = v.max()
    val cols = 15; val rows = ceil(v.size / cols.toDouble()).toInt()
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(if (ripple) 1600 else 900)) }
    Canvas(Modifier.fillMaxWidth().aspectRatio(cols / rows.toFloat() * 0.9f)) {
        val w = size.width / cols; val h = size.height / rows
        v.forEachIndexed { i, x ->
            val dev = ((x - mean) * 1000 / 25).toFloat().coerceIn(-1f, 1f) // ±25 mV = full colour
            val col = lerp(Ink, Dim, kotlin.math.abs(dev))
            val tl = Offset((i % cols) * w + w * .1f, (i / cols) * h + h * .1f)
            val shown = ripple || (a.value * v.size) > i
            // ripple: a bright wave sweeps across the columns once, then settles to the real colours
            val wave = if (ripple) (1f - kotlin.math.abs(a.value * (cols + 4) - 2 - i % cols) / 2f).coerceIn(0f, 1f) else 0f
            drawRoundRect(if (!shown) Edge else lerp(col, Color.White, wave), tl, Size(w * .8f, h * .8f), CornerRadius(if (ripple) 3f else 6f))
            if (x == lo || x == hi) drawRoundRect(Ink, tl, Size(w * .8f, h * .8f), CornerRadius(6f), style = Stroke(3f))
        }
    }
}

@Composable
private fun Tyre(t: Pair<Double, Int>) = Column {
    Text("${t.first.roundToInt()} psi", color = if (t.first >= 32) Ink else Amber, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    Note("${t.second} °C")
}

/** Simple top-down car outline with four tyres. */
@Composable
private fun CarTop(modifier: Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height
    listOf(.2f, .78f).forEach { y ->
        drawRoundRect(Color(0xFF0A0C0F), Offset(0f, h * y - 16f), Size(18f, 34f), CornerRadius(6f))
        drawRoundRect(Color(0xFF0A0C0F), Offset(w - 18f, h * y - 16f), Size(18f, 34f), CornerRadius(6f))
    }
    drawRoundRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFFC4C7CB), Color(0xFF7D8186))),
        Offset(8f, 0f), Size(w - 16f, h), CornerRadius(w * .35f))
    drawRoundRect(Color(0xFF0D1117), Offset(18f, h * .26f), Size(w - 36f, h * .2f), CornerRadius(14f))
    drawRoundRect(Color(0xFF3A4654), Offset(20f, h * .48f), Size(w - 40f, h * .2f), CornerRadius(8f))
    drawRoundRect(Color(0xFF0D1117), Offset(20f, h * .7f), Size(w - 40f, h * .12f), CornerRadius(12f))
}


/** Four square tiles: inside, outside, battery, coolant. Just the numbers; amber only when the battery is too hot or cold. */
@Composable
private fun InsideOutside(car: CarData) {
    val lo = car.battMinC; val hi = car.battMaxC
    val batt = when { lo == null || hi == null -> "–"; lo == hi -> "$lo°"; else -> "$lo–$hi°" }
    val battBad = (hi ?: 20) > 40 || (lo ?: 20) < 10
    val d = car.indoorC?.let { i -> car.outdoorC?.let { i - it } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TempTile("Inside", car.indoorC?.let { "${it.roundToInt()}°" } ?: "–",
                d?.let { if (it <= -2) "${(-it).roundToInt()}° cooler than out" else if (it >= 2) "${it.roundToInt()}° warmer than out" else "Same as outside" }, Ink, Modifier.weight(1f))
            TempTile("Outside", car.outdoorC?.let { "${it.roundToInt()}°" } ?: "–", null, Ink, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TempTile("Battery", batt, when { lo == null || hi == null -> null; battBad && (hi ?: 0) > 40 -> "Warm"; battBad -> "Cold"; else -> "Ideal" },
                if (battBad) Amber else Ink, Modifier.weight(1f))
            TempTile("Coolant", car.inletC?.let { "$it°" } ?: "–", null, Ink, Modifier.weight(1f))
        }
    }
    if (car.moduleTemps.distinct().size > 1) Note("Modules  " + car.moduleTemps.joinToString("  ·  ") { "$it °C" })
}

@Composable
private fun TempTile(label: String, value: String, sub: String?, color: Color, modifier: Modifier) = Column(
    modifier.aspectRatio(1f).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).background(Bg).padding(16.dp),
) {
    Text(label.uppercase(), color = Dim, fontSize = 11.sp, letterSpacing = 1.5.sp)
    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
    // a range like "27–28°" is too wide for 44 sp in a tile and wrapped onto itself
    Text(value, color = color, fontSize = if (value.length > 4) 34.sp else 44.sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false)
    Text(sub ?: "", color = Dim, fontSize = 12.sp)
}
