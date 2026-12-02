package com.akki.konatrip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Screen shapes the car preview can show: the full head unit screen and the two split screen cards. */
private val SHAPES = listOf("Full screen" to 1280f / 620f, "Split, wide" to 1.25f, "Split, narrow" to 0.8f)

/**
 * The dashboard designer: pick, order and remove what the phone's Car tab and each car screen page show, with
 * live readings next to every choice and a live preview. Changes save as you make them; Reset brings back the default.
 */
@Composable
fun DesignerScreen(live: LiveState, car: CarData, savedAt: Long, back: () -> Unit, startTab: Int = 0, startPreview: String? = null) {
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    var phone by remember { mutableStateOf(Dash.phone(ctx)) }
    var pages by remember { mutableStateOf(Dash.car(ctx)) }
    var sel by rememberSaveable { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf<String?>(null) } // "phone", "tiles" or "page"
    var preview by rememberSaveable { mutableStateOf(startPreview) }
    val trips = remember { TripStore.list(ctx) }
    val tally by produceState<RangeArt.Tally?>(null) { value = withContext(Dispatchers.IO) { sinceCharge(ctx, car)?.first } }
    val snap = Snap(car, live, trips, tally)
    fun savePhone(l: List<String>) { phone = l; Dash.setPhone(ctx, l) }
    fun savePages(l: List<CarPage>) { pages = l; Dash.setCar(ctx, l); sel = sel.coerceIn(0, l.size - 1) }
    BackHandler(preview != null) { preview = null }
    BackHandler(preview == null) { back() }

    when (preview) {
        "phone" -> { Column(Modifier.fillMaxSize()) {
            PreviewBar("Car tab") { preview = null }
            Box(Modifier.weight(1f)) { HomeScreen(live, car, savedAt, dash = phone) {} }
        }; return }
        "car" -> { CarPreviewPage(pages, sel, snap) { preview = null }; return }
    }

    Screen {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back) { Text("‹ Car", color = Ink, fontSize = 16.sp) }
        }
        Header("Dashboards", "Choose what each screen shows. Changes save as you go.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Phone", "Car screen").forEachIndexed { i, n -> Chip(n, if (tab == i) Ink else Dim, Modifier.clickable { tab = i }) }
        }
        if (tab == 0) {
            Panel("Car tab") {
                Note("Big items fill the width; readings sit two to a row, in this order.")
                phone.forEachIndexed { i, id ->
                    val w = Widgets.get(id) ?: return@forEachIndexed
                    ItemRow(w.label, if (w.big) "Section" else w.read(snap).let { "${it.value} ${it.unit}".trim() },
                        up = if (i > 0) { { savePhone(phone.move(i, -1)) } } else null,
                        down = if (i < phone.size - 1) { { savePhone(phone.move(i, 1)) } } else null,
                        remove = if (phone.size > 1) { { savePhone(phone - id) } } else null)
                }
                TextButton(onClick = { picker = "phone" }) { Text("+ Add", color = Ink) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { preview = "phone" }) { Text("Preview", color = Ink) }
                TextButton(onClick = { savePhone(Dash.PHONE_DEFAULT) }) { Text("Reset to default", color = Dim) }
            }
        } else {
            CarPreview(pages, sel, snap, SHAPES[0].second, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), night = true) { sel = (sel + it).mod(pages.size) }
            Note("Live preview of the car screen. Swipe it, or tap a page below.")
            Panel("Pages") {
                pages.forEachIndexed { i, pg ->
                    ItemRow(pg.name, if (pg.builtin != null) "Built in" else "${pg.tiles.size} of ${Dash.MAX_TILES} readings", selected = i == sel,
                        onClick = { sel = i },
                        up = if (i > 0) { { savePages(pages.move(i, -1)); sel = i - 1 } } else null,
                        down = if (i < pages.size - 1) { { savePages(pages.move(i, 1)); sel = i + 1 } } else null,
                        remove = if (pages.size > 1) { { savePages(pages.filterIndexed { k, _ -> k != i }) } } else null)
                }
                TextButton(onClick = { picker = "page" }) { Text("+ Add page", color = Ink) }
            }
            pages.getOrNull(sel)?.takeIf { it.builtin == null }?.let { pg ->
                Panel("On this page") {
                    OutlinedTextField(pg.title, { v -> savePages(pages.replace(sel, pg.copy(title = v.take(24)))) }, label = { Text("Title") }, singleLine = true)
                    pg.tiles.forEachIndexed { i, id ->
                        val w = Widgets.get(id) ?: return@forEachIndexed
                        ItemRow(w.label, w.read(snap).let { "${it.value} ${it.unit}".trim() },
                            up = if (i > 0) { { savePages(pages.replace(sel, pg.copy(tiles = pg.tiles.move(i, -1)))) } } else null,
                            down = if (i < pg.tiles.size - 1) { { savePages(pages.replace(sel, pg.copy(tiles = pg.tiles.move(i, 1)))) } } else null,
                            remove = { savePages(pages.replace(sel, pg.copy(tiles = pg.tiles - id))) })
                    }
                    if (pg.tiles.size < Dash.MAX_TILES) TextButton(onClick = { picker = "tiles" }) { Text("+ Add reading", color = Ink) }
                    else Note("A page holds up to ${Dash.MAX_TILES} readings, so they stay readable on the 7 inch screen.")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { preview = "car" }) { Text("Preview", color = Ink) }
                TextButton(onClick = { savePages(Dash.CAR_DEFAULT); sel = 0 }) { Text("Reset to default", color = Dim) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    when (picker) {
        "phone" -> WidgetPicker(snap, Widgets.all.filter { it.id !in phone }, { picker = null }) { savePhone(phone + it.id) }
        "tiles" -> pages.getOrNull(sel)?.let { pg ->
            WidgetPicker(snap, Widgets.all.filter { !it.phoneOnly && it.id !in pg.tiles }, { picker = null }) { w ->
                val now = Dash.car(ctx)[sel]; if (now.tiles.size < Dash.MAX_TILES) savePages(pages.replace(sel, now.copy(tiles = now.tiles + w.id)))
            }
        }
        "page" -> AlertDialog(
            onDismissRequest = { picker = null },
            title = { Text("Add a page") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PickRow("Your own page", "Up to ${Dash.MAX_TILES} readings you choose") {
                    savePages(pages + CarPage(title = "My page", tiles = listOf("outside", "cabin", "batt"))); sel = pages.size - 1; picker = null
                }
                Dash.BUILTIN.filterKeys { k -> pages.none { it.builtin == k } }.forEach { (k, n) ->
                    PickRow(n, "Built in") { savePages(pages + CarPage(k)); sel = pages.size - 1; picker = null }
                }
            } },
            confirmButton = { TextButton(onClick = { picker = null }) { Text("Close", color = Dim) } },
        )
    }
}

private fun <T> List<T>.move(i: Int, d: Int) = toMutableList().also { val x = it.removeAt(i); it.add(i + d, x) }
private fun <T> List<T>.replace(i: Int, v: T) = toMutableList().also { it[i] = v }

@Composable
private fun ItemRow(title: String, sub: String?, selected: Boolean = false, onClick: (() -> Unit)? = null, up: (() -> Unit)?, down: (() -> Unit)?, remove: (() -> Unit)?) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) Edge else CardC)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(title, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.let { Text(it, color = Dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        listOf("↑" to up, "↓" to down, "✕" to remove).forEach { (g, a) ->
            Box(Modifier.width(40.dp).height(40.dp).then(if (a != null) Modifier.clickable(onClick = a) else Modifier), contentAlignment = Alignment.Center) {
                Text(g, color = if (a != null) Ink else Edge, fontSize = 16.sp)
            }
        }
    }

@Composable
private fun PickRow(title: String, sub: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, color = Ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
    Text(sub, color = Dim, fontSize = 13.sp, maxLines = 1)
}

/** Every reading not on the dashboard yet, grouped, each with its value right now. */
@Composable
private fun WidgetPicker(snap: Snap, choices: List<Widget>, dismiss: () -> Unit, pick: (Widget) -> Unit) = AlertDialog(
    onDismissRequest = dismiss,
    title = { Text("Add a reading") },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            choices.groupBy { it.group }.forEach { (g, ws) ->
                Text(g.uppercase(), color = Dim, fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.sp, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
                ws.forEach { w -> PickRow(w.label, if (w.big) "Section" else w.read(snap).let { "${it.value} ${it.unit}".trim() }) { pick(w); dismiss() } }
            }
            if (choices.isEmpty()) Note("Everything is on already.")
        }
    },
    confirmButton = { TextButton(onClick = dismiss) { Text("Close", color = Dim) } },
)

@Composable
private fun PreviewBar(what: String, back: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    TextButton(onClick = back) { Text("‹ Designer", color = Ink, fontSize = 16.sp) }
    Spacer(Modifier.weight(1f))
    Chip("Preview · $what · live data", Dim, Modifier.padding(end = 8.dp))
}

/** The preview page for the car screen: big, swipeable, in each screen shape, day or night. */
@Composable
private fun CarPreviewPage(pages: List<CarPage>, start: Int, snap: Snap, back: () -> Unit) = Column(Modifier.fillMaxSize()) {
    var i by remember { mutableIntStateOf(start) }
    var shape by remember { mutableIntStateOf(0) }
    var night by remember { mutableStateOf(true) }
    PreviewBar("Car screen", back)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            CarPreview(pages, i, snap, SHAPES[shape].second, Modifier.fillMaxWidth(if (shape == 0) 1f else if (shape == 1) 0.75f else 0.55f).clip(RoundedCornerShape(12.dp)), night) { i = (i + it).mod(pages.size) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { i = (i - 1).mod(pages.size) }) { Text("‹", color = Ink, fontSize = 22.sp) }
            Text("${pages.getOrNull(i)?.name ?: ""}  ·  ${i + 1} of ${pages.size}", color = Ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { i = (i + 1).mod(pages.size) }) { Text("›", color = Ink, fontSize = 22.sp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SHAPES.forEachIndexed { k, (n, _) -> Chip(n, if (shape == k) Ink else Dim, Modifier.clickable { shape = k }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Night", if (night) Ink else Dim, Modifier.clickable { night = true })
            Chip("Day", if (!night) Ink else Dim, Modifier.clickable { night = false })
        }
        Note("Drawn by the same code as the car screen, with your car's latest readings. The car follows its own night mode.")
    }
}

/**
 * Car screen page [index] of [pages], drawn by [CarPainter] exactly as the car would, at [aspect] (width / height).
 * Animates in for a few seconds after each change, then stays still. Swipe sideways to move ([onSwipe] ±1).
 */
@Composable
fun CarPreview(pages: List<CarPage>, index: Int, snap: Snap, aspect: Float, modifier: Modifier, night: Boolean, onSwipe: (Int) -> Unit) {
    val ctx = LocalContext.current
    val painter = remember { CarPainter(ctx.assets) }
    val auxKw = 0.67
    var t by remember { mutableFloatStateOf(0f) }
    val page = pages.getOrNull(index.coerceIn(0, pages.size - 1)) ?: return
    LaunchedEffect(index, page, aspect, night) {
        val t0 = withFrameMillis { it }
        do { withFrameMillis { t = (it - t0) / 1000f } } while (t < 3.5f) // then still, like the car once a page has settled
    }
    var dx by remember { mutableFloatStateOf(0f) }
    Canvas(modifier.aspectRatio(aspect).background(if (night) Bg else androidx.compose.ui.graphics.Color.White).pointerInput(pages.size) {
        detectHorizontalDragGestures(onDragEnd = { if (abs(dx) > size.width * 0.12f) onSwipe(if (dx < 0) 1 else -1); dx = 0f }) { _, d -> dx += d }
    }) {
        painter.dark = night
        val r = android.graphics.Rect(0, 0, size.width.toInt(), size.height.toInt())
        val compact = r.width() < r.height() * COMPACT_ASPECT
        val area = if (compact) r else fitPage(r)
        val f = CarFrame.of(snap, auxKw)
        drawIntoCanvas { c ->
            painter.paint(c.nativeCanvas, area, compact, page, t, t, if (night) 1f else 0f, night, f)
            if (pages.size > 1) pageDots(c.nativeCanvas, area, index.toFloat(), pages.size, night)
        }
    }
}
