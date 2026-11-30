package com.akki.konatrip

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
fun Chip(text: String, color: Color, modifier: Modifier = Modifier) = Text(
    text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
    modifier = modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = .14f)).padding(horizontal = 10.dp, vertical = 4.dp),
)

