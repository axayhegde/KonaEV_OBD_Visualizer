package com.akki.konatrip

import android.content.Intent
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Android Auto entry. */
class KonaCarService : CarAppService() {
    override fun createHostValidator() = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    override fun onCreateSession() = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = BatteryScreen(carContext)
    }
}


/**
 * The car screen: the animated Kona with driving score and tyres ([HeroArt]), drawn full screen on the
 * navigation surface (templates can't animate). Four pages, changed by swiping or the ‹ › buttons; the last one is remembered.
 * Light/dark and the headlights follow the car's night mode.
 */
const val PAGES = 4 // car, current trip, since last full charge, car state
private const val INTRO = 1.6f // seconds the drive-in takes when the car screen opens

/**
 * Slide from page [from] to [to], [k] = 0..1 through the move. [dir] = +1 when going to the next page (content moves
 * left), -1 for the previous. Parallax push: the old page drifts a third as far and dims, the new one slides over it.
 * Each page is clipped to its own moved rect, so one page's background never paints over the other.
 */
fun pageSlide(c: Canvas, area: Rect, from: Int, to: Int, k: Float, dir: Int, since: Float, bg: Int = Color.BLACK, paint: (Canvas, Int, Float) -> Unit) {
    if (k >= 1f || from == to) { paint(c, to, since); return }
    val e = easeInOutQuint(k); val w = area.width().toFloat()
    c.save(); c.clipRect(area); c.translate(-dir * w * 0.33f * e, 0f); c.clipRect(area); paint(c, from, 60f + since)
    c.drawColor(Color.argb((190 * e).toInt(), Color.red(bg), Color.green(bg), Color.blue(bg))); c.restore()
    c.save(); c.clipRect(area); c.translate(dir * w * (1 - e), 0f); c.clipRect(area); paint(c, to, since); c.restore()
}
private const val SLIDE = 0.9f // seconds a slide takes
private fun easeInOutQuint(x: Float): Float { val k = x.coerceIn(0f, 1f); return if (k < .5f) 16 * k.pow(5) else 1 - (-2 * k + 2).pow(5) / 2 }

class BatteryScreen(c: CarContext) : Screen(c), SurfaceCallback {
    private var surface: SurfaceContainer? = null
    private var visible = Rect()
    private var card = Rect() // half screen: our card, widest seen (the ‹ › buttons may take a bite out of it while they show)
    private var compact = false // half screen: one column of a page at a time; then [page] counts columns
    private val art = HeroArt(
        (0..5).map { i -> c.assets.open("aa/off$i.webp").use { android.graphics.BitmapFactory.decodeStream(it) } },
        (0..5).map { i -> c.assets.open("aa/on$i.webp").use { android.graphics.BitmapFactory.decodeStream(it) } },
    )
    private var start = 0L
    private var lightsOn = false
    private var lightsAt = -10f
    private val range = RangeArt()
    private val tripArt = TripArt()
    private val health = HealthArt()
    private var page = Prefs.aaPage(c).coerceIn(0, PAGES - 1)
    private var fromPage = page
    private var slideDir = 1
    private var shownAt = 0f // when the current page came up (screen seconds)
    private var lastT = 0f
    private var scrollX = 0f
    private var scrollAt = 0L
    private val charge by lazy { ChargeArt(carContext.assets.open("aa/charging.webp").use { android.graphics.BitmapFactory.decodeStream(it) }) }
    private var chargeAt = -1f // when the charging screen came up; -1 while not charging
    @Volatile private var tally: RangeArt.Tally? = null
    @Volatile private var auxKw = 0.67 // AC + electronics while standing; GUESS from Akki's 26 Nov drives until measured
    private var tallyAt = 0L

    // ~60 draws a second off a plain timer. Not Choreographer: that follows the PHONE's display, which stops
    // when the phone screen is off or Kona Trips is in the background, freezing the car screen (or leaving it black).
    private val loop = Handler(Looper.getMainLooper())
    private val frame = object : Runnable {
        override fun run() { draw(); loop.postAtTime(this, SystemClock.uptimeMillis() + 16) }
    }

    init {
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(this)
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                // Start recording when the car screen opens, if a dongle is set and it's not running yet
                if (!TripService.live.value.running && Prefs.dongle(carContext) != null) runCatching { TripService.start(carContext) }
            }
            override fun onStart(owner: LifecycleOwner) { start = SystemClock.uptimeMillis(); shownAt = 0f; lastT = 0f; fromPage = page; loop.removeCallbacks(frame); loop.post(frame) }
            override fun onStop(owner: LifecycleOwner) { loop.removeCallbacks(frame) }
        })
    }

    // Only the ‹ › buttons (Akki doesn't want Connect here; recording starts by itself). They sit in the action
    // strip, which hides itself after a few seconds.
    override fun onGetTemplate(): Template = NavigationTemplate.Builder()
        .setBackgroundColor(CarColor.createCustom(Color.BLACK, Color.WHITE))
        .setActionStrip(ActionStrip.Builder()
            .addAction(arrow(R.drawable.ic_prev) { go(-1) })
            .addAction(arrow(R.drawable.ic_next) { go(1) }).build())
        .build()

    private fun arrow(icon: Int, onClick: () -> Unit) = Action.Builder()
        .setIcon(androidx.car.app.model.CarIcon.Builder(androidx.core.graphics.drawable.IconCompat.createWithResource(carContext, icon)).build())
        .setOnClickListener(onClick).build()

    /** Next (+1) or previous (-1) page, wrapping round. */
    private fun go(delta: Int) {
        if (lastT - shownAt < 0.35f) return // one swipe gives scroll and fling events; take the first
        fromPage = page; page = (page + delta).mod(if (compact) PAGES * 2 else PAGES); slideDir = delta
        shownAt = lastT; Prefs.setAaPage(carContext, if (compact) page / 2 else page)
    }

    // Swipes. Hosts send drags as scrolls (distance moved since the last one, positive = finger going left) and
    // a quick flick as a fling; either turns the page. Some hosts send neither, so the ‹ › buttons stay.
    override fun onScroll(distanceX: Float, distanceY: Float) {
        val now = SystemClock.uptimeMillis()
        if (now - scrollAt > 400) scrollX = 0f
        scrollAt = now; scrollX += distanceX
        val w = surface?.width ?: 800
        if (abs(scrollX) > w * 0.12f && abs(scrollX) > abs(distanceY) * 2) { go(if (scrollX > 0) 1 else -1); scrollX = 0f }
    }
    override fun onFling(velocityX: Float, velocityY: Float) {
        if (abs(velocityX) > 600 && abs(velocityX) > abs(velocityY)) go(if (velocityX < 0) 1 else -1)
    }

    override fun onSurfaceAvailable(c: SurfaceContainer) { surface = c; start = SystemClock.uptimeMillis(); shownAt = 0f; lastT = 0f; fromPage = page }
    override fun onSurfaceDestroyed(c: SurfaceContainer) { surface = null }
    override fun onVisibleAreaChanged(r: Rect) {
        val split = isSplit(r)
        card = if (split && isSplit(visible)) Rect(card).apply { union(r) } else Rect(r)
        visible = Rect(r)
    }
    // Half screen: the surface stays full width and only our card (the visible area) shows. Wider than 70% is
    // just the ‹ › buttons narrowing the visible area.
    private fun isSplit(r: Rect) = !r.isEmpty && surface?.let { r.width() < it.width * 0.7f } == true

    private fun draw() {
        val sc = surface ?: return
        val sf = sc.surface ?: return
        if (sc.width == 0 || sc.height == 0) return
        // The visible area keeps clear of the buttons, which hide themselves after a few seconds; using it left empty
        // bands on the screen. Use the whole width, and stop above the host's bottom bar.
        val full = if (isSplit(visible)) Rect(card) else Rect(0, 0, sc.width, if (visible.isEmpty) sc.height else visible.bottom)
        // Pages are laid out for a wide screen (about 2:1). A slightly narrower window keeps that shape, centred;
        // a half screen card shows one column at a time at full size.
        val nowCompact = full.width() < full.height() * COMPACT_ASPECT
        if (nowCompact != compact) { compact = nowCompact; page = if (compact) page * 2 else page / 2; fromPage = page }
        val area = if (compact) full else fitPage(full)
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        lastT = t
        val dark = carContext.isDarkMode
        if (dark != lightsOn) { lightsOn = dark; lightsAt = t }
        val live = TripService.live.value
        // Only while the car itself is charging (see TripService); otherwise the four pages
        live.charge?.let { chg ->
            if (chargeAt < 0) chargeAt = t
            val soc = live.car.socDisplay ?: chg.socTo
            val st = ChargeArt.State(soc, -(live.car.powerKw ?: 0.0), chg.dc, chg.socTo - chg.socFrom, chg.kwh,
                chg.rangeKm(allPer100(TripStore.listCached(carContext))))
            charge.dark = dark
            val canvas = runCatching { sf.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                if (!compact) charge.draw(canvas, area, t - chargeAt, st)
                else { canvas.save(); canvas.clipRect(area); charge.draw(canvas, columnRect(area, CHARGE_PANEL[0], CHARGE_PANEL[1]), t - chargeAt, st); canvas.restore() }
            } finally { sf.unlockCanvasAndPost(canvas) }
            return
        }
        chargeAt = -1f
        val car = live.car.or(CarStore.load(carContext))
        val kmh = if (live.recording) (live.kmh ?: 0.0).toFloat() else 0f
        if (SystemClock.uptimeMillis() - tallyAt > 60_000) { tallyAt = SystemClock.uptimeMillis(); thread { refreshTally(car) } }
        art.dark = dark; range.dark = dark; tripArt.dark = dark; health.dark = dark
        val trips = TripStore.listCached(carContext)
        val usual = allPer100(trips)
        val soc = car.socDisplay ?: car.socBms
        val kwhLeft = soc?.let { kwhLeft(it, car.soh) }
        val per100 = recentPer100(listOfNotNull(live.trip?.takeIf { live.recording }) + trips) // same as the phone's Car tab
        val bands = kwhLeft?.let { RangeArt.bands(it, auxKw, per100) }
        // READY while the car is on and answering. Gear isn't read from the car yet, so no P/D.
        val ready = live.running && live.car.socBms != null
        val info = HeroArt.Info(if (ready) "READY" else "OFF", ready, soc?.toFloat(), kwhLeft?.let { it / per100 * 100 }, car.outdoorC)
        // this trip while recording, else the last one
        val trip = (live.trip?.takeIf { live.recording } ?: trips.firstOrNull())?.let { tr ->
            TripArt.Info(live.recording && live.trip != null, tr.km, (tr.end - tr.start) / 60_000.0, tr.socStart, tr.socEnd, tr.kwh,
                tr.per100, usual, tr.avgKmh, if (usual > 0) tr.regenKwh / usual * 100 else 0.0)
        }
        fun drawPage(c: Canvas, area: Rect, which: Int, since: Float) = when (which) {
            0 -> art.draw(c, area, since, art.lightLevel(lightsOn, t - lightsAt), kmh, info, intro = t,
                kw = (live.car.powerKw ?: 0.0).toFloat().takeIf { live.recording } ?: 0f)
            1 -> tripArt.draw(c, area, since, trip)
            2 -> range.draw(c, area, since, bands ?: emptyList(), tally)
            else -> health.draw(c, area, since, car.tyres, car.battMinC, car.battMaxC, car.outdoorC, car.indoorC)
        }
        fun paint(c: Canvas, slot: Int, since: Float) {
            if (!compact) { drawPage(c, area, slot, since); return }
            val cols = COLUMNS[slot / 2]; val h = slot % 2
            val r = columnRect(area, cols[h], cols[h + 1])
            c.save(); c.clipRect(area); c.drawColor(if (dark) Color.BLACK else Color.WHITE)
            // only this column: the neighbour's edge would otherwise peek in at the side
            c.clipRect(r.left + r.width() * cols[h], area.top.toFloat(), r.left + r.width() * cols[h + 1], area.bottom.toFloat())
            drawPage(c, r, slot / 2, since); c.restore()
        }
        val since = t - shownAt
        val k = (since / SLIDE).coerceIn(0f, 1f)
        val canvas = runCatching { sf.lockHardwareCanvas() }.getOrNull() ?: return
        try {
            pageSlide(canvas, area, fromPage, page, k, slideDir, since, if (dark) Color.BLACK else Color.WHITE, ::paint)
            pageDots(canvas, area, if (k >= 1f) page.toFloat() else fromPage + (page - fromPage) * easeInOutQuint(k), if (compact) PAGES * 2 else PAGES, dark)
        } finally { sf.unlockCanvasAndPost(canvas) }
    }

    /** Since last charge, from the trips logged after it. Runs off the main thread once a minute. */
    private fun refreshTally(car: CarData) = runCatching {
        // the last charge that reached (near) full; before one is logged, the last charge of any size
        val full = ChargeLog.list(carContext).firstOrNull { it.socTo >= 95 }
        val (chgT, chgSoc) = full?.let { it.end to it.socTo } ?: CarStore.lastCharge(carContext) ?: return@runCatching
        val trips = TripStore.list(carContext).filter { it.start >= chgT }
        val soc = car.socDisplay ?: car.socBms ?: return@runCatching
        val km = trips.sumOf { it.km }; val kwh = trips.sumOf { it.kwh }
        // AC and standing: energy drawn while stopped, from the trip logs
        var standKwh = 0.0; var standH = 0.0
        trips.forEach { tr -> standingDraw(TripStore.samples(carContext, tr.id)).let { (e, h) -> standKwh += e; standH += h } }
        if (standH > 0.05) auxKw = (standKwh / standH).coerceIn(0.2, 3.0)
        val n = "${trips.size} ${if (trips.size == 1) "TRIP" else "TRIPS"}"
        tally = RangeArt.Tally(if (full != null) "SINCE FULL CHARGE  ·  $n" else "SINCE ${chgSoc.roundToInt()}% CHARGE  ·  $n", km,
            (chgSoc - soc).coerceAtLeast(0.0), kwh, if (km >= 1) kwh / km * 100 else Double.NaN, trips.sumOf { it.regenKwh },
            if (kwh > 0) standKwh / kwh else 0.0, kwh * Prefs.tariff(carContext) * 1.1)
    }
}

/**
 * Hero page: the silver Kona three-quarter front, driving score and tyre pressures.
 * The car is 6 pre-rendered wheel positions (12° apart; the rims repeat every 72°), each with headlights off and on.
 * It drives in when the screen opens; while moving the wheels turn and air streams past.
 * Headlights follow the car's night mode, which this head unit switches with the headlight switch.
 */
class HeroArt(private val off: List<android.graphics.Bitmap>, private val on: List<android.graphics.Bitmap>) {
    var dark = true
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    private fun settle(x: Float) = x.coerceIn(0f, 1f).let { if (it >= 1f) 1f else 1 - 2f.pow(-10 * it) }
    private var brake = 0f
    private var wheel = 0f // wheel position in frames (fractional)
    private var road = 0f // how far the road has moved, in wheelbases
    private var lastT = -1f
    private var lastX = 0f
    private fun ink(v: Int, a: Int = 255): Int { val g = if (dark) v else 255 - (v * 1.08f).toInt().coerceAtMost(255); return Color.argb(a, g, g, g) }
    private fun ease(x: Float) = 1 - (1 - x.coerceIn(0f, 1f)).pow(3)

    /** Headlight level 0..1 for [sinceSwitch] seconds after the lights went on/off: LED wake-up flicker, then full. */
    fun lightLevel(lightsOn: Boolean, sinceSwitch: Float): Float = if (!lightsOn) (1 - sinceSwitch / 0.5f).coerceIn(0f, 1f) else when {
        sinceSwitch < 0.12f -> sinceSwitch / 0.12f * 0.8f
        sinceSwitch < 0.28f -> 0.8f - (sinceSwitch - 0.12f) / 0.16f * 0.6f
        else -> 0.2f + 0.8f * ease((sinceSwitch - 0.28f) / 0.7f)
    }

    /** [kmh] = current speed (null or 0 when parked). */
    /**
     * [t] = seconds this page has been showing; [intro] = seconds since the car screen opened. The drive-in plays
     * only on the first showing (intro < [INTRO]); when the page slides back later the car is already parked.
     */
    /** What the car page shows beside the car. [status] e.g. "READY · P" or "PARKED". */
    class Info(val status: String, val ready: Boolean, val soc: Float?, val rangeKm: Double?, val outsideC: Double?)

    fun draw(c: Canvas, a: Rect, t: Float, lights: Float, kmh: Float, info: Info, intro: Float = t, kw: Float = 0f) {
        val soc = info.soc
        val dt = if (lastT < 0 || t < lastT) 0f else (t - lastT).coerceIn(0f, 0.2f); lastT = t
        val it0 = if (intro < INTRO + 1f) intro else 99f   // drive-in clock
        val ui = if (intro < INTRO + 1f) t - 1.0f else t    // panel waits for the car to arrive
        // brake lights follow hard braking / strong regen (battery power below -12 kW), smoothed so they don't flicker
        brake += ((((-kw - 12f) / 18f).coerceIn(0f, 1f)) - brake) * min(1f, dt * 8f)
        c.drawColor(ink(0))
        val u = a.height() / 100f
        val img = off[0]
        val boxW = a.width() * 0.62f; val boxH = a.height() * 0.92f
        val s0 = min(boxW / img.width, boxH / img.height)
        val cw0 = img.width * s0; val ch0 = img.height * s0
        val restX = a.left + (boxW - cw0) / 2 + 2f * u; val restY = a.top + (a.height() - ch0) / 2 + 4f * u

        // drive-in: a short run in from just up the road along its heading, braking at the end (quartic ease-out)
        // with a nose dip and rebound as it stops
        val k = 1 - (1 - (it0 / INTRO).coerceIn(0f, 1f)).pow(4)
        val travel = 1 - k
        val sc = 1 - 0.2f * travel
        val cw = cw0 * sc; val ch = ch0 * sc
        val x0 = restX + travel * cw0 * 0.4f + (cw0 - cw) * 0.5f
        val st = it0 - INTRO * 0.6f
        val dip = if (st in 0f..1.1f) sin(st / 1.1f * 2 * PI_F) * exp(-st * 2.5f) * 1.2f * u else 0f
        val y0 = restY - travel * ch0 * 0.24f + (ch0 - ch) * 0.6f + dip
        val dst = RectF(x0, y0, x0 + cw, y0 + ch)
        val driveIn = if (lastX != 0f && dt > 0) abs(x0 - lastX) / dt / u else 0f // u per second
        lastX = x0

        // wheels: real speed, plus the drive-in; capped so the spokes read as spinning rather than strobing
        val spin = min(3.2f, kmh / 9f + driveIn / 25f) // frames per 1/30 s
        wheel = (wheel + spin * dt * 30f) % 6f
        val fi = wheel.toInt() % 6

        val alpha = ease(it0 / 0.5f)
        // welcome lights: as it stops the headlights flash on and fade back, day or night
        val wl = it0 - INTRO * 0.7f
        val welcome = if (wl in 0f..1.6f) (if (wl < 0.15f) wl / 0.15f else exp(-(wl - 0.15f) * 2.2f)) else 0f
        val lit = max(lights, welcome)
        c.save(); c.clipRect(a.left.toFloat(), a.top.toFloat(), a.left + a.width() * 0.63f, a.bottom.toFloat()) // never over the numbers
        // road moves back under the car: real speed, plus the drive-in (wheelbase ≈ 2.6 m = one road unit)
        road += (kmh / 3.6f / 2.6f + driveIn / 40f) * dt
        road(c, dst, u, alpha, lit * alpha)
        shadow(c, dst, alpha)
        soc?.let { chargeStrip(c, dst, u, it, alpha, t) }
        val layer = c.saveLayer(dst, null)
        p.alpha = (255 * alpha).toInt()
        c.drawBitmap(off[fi], null, dst, p)
        if (spin > 1.5f) { p.alpha = (110 * alpha).toInt(); c.drawBitmap(off[(fi + 1) % 6], null, dst, p) } // motion blur
        if (lit > 0f) { p.alpha = (255 * lit * alpha).toInt(); c.drawBitmap(on[fi], null, dst, p) }
        p.alpha = 255
        glint(c, dst, if (it0 < 90f) it0 + 0.3f else t)
        streaks(c, dst, kmh, t)
        c.restoreToCount(layer)
        brakeLights(c, dst, u, brake * alpha)
        c.restore()

        // right panel
        val rl = a.left + a.width() * 0.65f; val rr = a.right - 6f * u
        // the panel fades and rises in once the car has arrived
        val pa = ease(ui / 0.7f)
        if (pa <= 0f) return
        val panel = c.saveLayerAlpha(rl - 2f * u, a.top.toFloat(), a.right.toFloat(), a.bottom.toFloat(), (255 * pa).toInt())
        c.translate(0f, (1 - pa) * 3f * u)
        // status (READY · P), battery % and range, outside temperature
        cap(c, info.status, rl, a.top + 9f * u, u, if (info.ready) ink(255) else null)
        val socS = info.soc?.roundToInt()?.toString() ?: "––"
        val numW = rolling(c, socS, rl - 1f * u, a.top + 38f * u, 30f * u, ui - 0.2f)
        txt.typeface = medium; txt.textSize = 7f * u; txt.color = ink(190); txt.textAlign = Paint.Align.LEFT
        c.drawText("%", rl + numW + 1.5f * u, a.top + 37.5f * u, txt)
        val by = a.top + 44f * u; val bh = 1.6f * u
        p.style = Paint.Style.FILL; p.color = ink(36); c.drawRoundRect(rl, by, rr, by + bh, bh / 2, bh / 2, p)
        val fill = rl + (rr - rl) * ((info.soc ?: 0f) / 100f) * settle((ui - 0.3f) / 1.4f)
        p.color = if ((info.soc ?: 100f) <= 15f) Color.rgb(255, 170, 60) else ink(255); c.drawRoundRect(rl, by, fill, by + bh, bh / 2, bh / 2, p)

        cap(c, "RANGE", rl, a.top + 60f * u, u)
        val e2 = settle((ui - 0.45f) / 1.2f)
        txt.typeface = regular; txt.textSize = VALUE_U * u; txt.color = ink(255)
        val rs = info.rangeKm?.let { "${(it * e2).roundToInt()}" } ?: "––"
        c.drawText(rs, rl - 0.5f * u, a.top + 75f * u, txt)
        val rw = txt.measureText(rs)
        txt.typeface = medium; txt.textSize = UNIT_U * u; txt.color = ink(170); c.drawText("km", rl + rw + 1.5f * u, a.top + 75f * u, txt)
        info.outsideC?.let { o ->
            cap(c, "OUTSIDE", rl, a.top + 89f * u, u)
            txt.letterSpacing = 0.16f; txt.textSize = CAP_U * u; val lw = txt.measureText("OUTSIDE"); txt.letterSpacing = 0f
            txt.typeface = regular; txt.textSize = 8f * u; txt.color = ink(235); txt.textAlign = Paint.Align.LEFT
            c.drawText("${o.roundToInt()}°", rl + lw + 2.5f * u, a.top + 90f * u, txt)
        }
        c.restoreToCount(panel)
    }

    /** Odometer-style number: each digit rolls up from 0 into place, staggered left to right. Returns its width. */
    private fun rolling(c: Canvas, s: String, x: Float, y: Float, size: Float, t: Float, color: Int = ink(255)): Float {
        txt.typeface = regular; txt.textSize = size; txt.textAlign = Paint.Align.LEFT
        val h = size * 0.85f
        var cx = x
        c.save(); c.clipRect(x - size, y - size * 0.76f, x + size * 4, y + size * 0.04f)
        s.forEachIndexed { i, ch ->
            val w = txt.measureText(ch.toString())
            val d = ch.digitToIntOrNull()
            val e = ease((t - i * 0.12f) / 0.9f)
            txt.color = Color.argb((255 * min(1f, e * 3f)).toInt(), Color.red(color), Color.green(color), Color.blue(color))
            if (d == null) c.drawText(ch.toString(), cx, y, txt)
            else {
                // a strip of digits rolling 1 full turn plus the target, ending on the target
                val pos = (10 + d) * e
                val base = pos.toInt(); val frac = pos - base
                for (k in -1..1) {
                    val dig = ((base + k) % 10 + 10) % 10
                    c.drawText("$dig", cx, y + (frac - k) * h, txt)
                }
            }
            cx += w
        }
        c.restore()
        return cx - x
    }

    /**
     * Minimal road in the car's own ground plane: lane and edge lines parallel to the car, fading out at both ends,
     * dashes sliding back as you drive. With the headlights on, a soft pool of light on the road ahead.
     * Ground axes are measured off the render: near front tyre at (0.48, 0.834), near rear (0.83, 0.585), far front ≈ (0.21, 0.76).
     */
    private fun road(c: Canvas, car: RectF, u: Float, alpha: Float, lights: Float) {
        val ox = car.left + 0.48f * car.width(); val oy = car.top + 0.834f * car.height()
        val dx = -0.35f * car.width(); val dy = 0.249f * car.height()   // rear → front, one wheelbase
        val lx = -0.27f * car.width(); val ly = -0.074f * car.height()  // near side → far side, one track width
        fun pt(s: Float, k: Float) = floatArrayOf(ox + dx * s + lx * k, oy + dy * s + ly * k)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.BUTT
        for ((k, g, dashed) in listOf(Triple(-1.15f, 80, false), Triple(-0.35f, 190, true), Triple(1.35f, 120, true), Triple(2.15f, 55, false))) {
            val a0 = pt(-2.6f, k); val a1 = pt(2.0f, k)
            p.strokeWidth = (if (k < 0) 0.5f else 0.35f) * u
            val col = ink(g, (255 * alpha).toInt())
            p.shader = android.graphics.LinearGradient(a0[0], a0[1], a1[0], a1[1],
                intArrayOf(Color.TRANSPARENT, col, col, Color.TRANSPARENT), floatArrayOf(0f, 0.35f, 0.7f, 1f), android.graphics.Shader.TileMode.CLAMP)
            if (!dashed) c.drawLine(a0[0], a0[1], a1[0], a1[1], p)
            else {
                // dashes 0.45 long every wheelbase, sliding back by [road]
                var s0 = 2.0f - (road % 1f)
                while (s0 > -2.6f) {
                    val e0 = s0.coerceAtLeast(-2.6f); val e1 = (s0 + 0.45f).coerceAtMost(2.0f)
                    if (e1 > e0) { val b0 = pt(e0, k); val b1 = pt(e1, k); c.drawLine(b0[0], b0[1], b1[0], b1[1], p) }
                    s0 -= 1f
                }
            }
            p.shader = null
        }
        if (lights > 0.01f) {
            val cpt = pt(1.15f, 0.45f)
            val ang = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
            c.save(); c.translate(cpt[0], cpt[1]); c.rotate(ang); c.scale(1f, 0.38f)
            val r = car.width() * 0.42f
            p.style = Paint.Style.FILL
            p.shader = android.graphics.RadialGradient(0f, 0f, r, intArrayOf(Color.argb((70 * lights).toInt(), 235, 242, 255), Color.argb((25 * lights).toInt(), 235, 242, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f), android.graphics.Shader.TileMode.CLAMP)
            c.drawCircle(0f, 0f, r, p); p.shader = null
            c.restore()
        }
        p.style = Paint.Style.FILL
    }

    /** A soft reflection sweeping across the paint every 7 s. Drawn inside the car's layer, so SRC_ATOP keeps it on the car. */
    /** Tail lights glow red under hard braking or strong regen. Near-side lamp measured off the render at (0.915, 0.237). */
    private fun brakeLights(c: Canvas, car: RectF, u: Float, k: Float) {
        if (k < 0.02f) return
        val x = car.left + 0.915f * car.width(); val y = car.top + 0.237f * car.height()
        p.shader = android.graphics.RadialGradient(x, y, 4.5f * u, intArrayOf(Color.argb((150 * k).toInt(), 255, 40, 30), Color.TRANSPARENT), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawCircle(x, y, 4.5f * u, p); p.shader = null
        p.color = Color.argb((255 * k).toInt(), 255, 70, 55)
        c.drawRoundRect(x - 0.45f * u, y - 1.1f * u, x + 0.45f * u, y + 1.1f * u, 0.45f * u, 0.45f * u, p)
    }

    /** Above 60 km/h, faint streaks of air run over the body from nose to tail (clipped to the car by SRC_ATOP). */
    private fun streaks(c: Canvas, car: RectF, kmh: Float, t: Float) {
        val k = ((kmh - 60f) / 40f).coerceIn(0f, 1f); if (k <= 0f) return
        val w = car.width(); val h = car.height()
        val ax = 0.35f * w; val ay = -0.249f * h // front → rear along the car
        p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 6) {
            val ph = ((t * (1.2f + kmh / 80f) + i * 0.37f) % 1f)
            val bx = car.left + (0.12f + 0.08f * i) * w + ax * (ph * 2.2f - 0.6f); val by = car.top + (0.42f - 0.045f * i) * h + ay * (ph * 2.2f - 0.6f)
            p.strokeWidth = h * 0.006f
            p.shader = android.graphics.LinearGradient(bx, by, bx + ax * 0.5f, by + ay * 0.5f, Color.TRANSPARENT, Color.argb((170 * k * sin(ph * PI_F)).toInt(), 255, 255, 255), android.graphics.Shader.TileMode.CLAMP)
            c.drawLine(bx, by, bx + ax * 0.5f, by + ay * 0.5f, p)
        }
        p.shader = null; p.xfermode = null; p.style = Paint.Style.FILL
    }

    /** A thin light strip on the ground under the near sill that fills with the battery %, breathing slowly. */
    private fun chargeStrip(c: Canvas, car: RectF, u: Float, soc: Float, alpha: Float, t: Float) {
        val w = car.width(); val h = car.height()
        // near-side ground line, a little outboard of the tyres: rear (0.86, 0.60) → front (0.44, 0.90)
        val x0 = car.left + 0.86f * w; val y0 = car.top + 0.60f * h; val x1 = car.left + 0.44f * w; val y1 = car.top + 0.90f * h
        val f = (soc / 100f).coerceIn(0f, 1f)
        val breathe = 0.75f + 0.25f * sin(t * 1.4f)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 0.5f * u
        p.color = ink(50, (255 * alpha).toInt()); c.drawLine(x0, y0, x1, y1, p)
        val xf = x0 + (x1 - x0) * f; val yf = y0 + (y1 - y0) * f
        p.strokeWidth = 2.2f * u; p.color = ink(255, (60 * alpha * breathe).toInt()); c.drawLine(x0, y0, xf, yf, p)
        p.strokeWidth = 0.6f * u; p.color = ink(255, (255 * alpha).toInt()); c.drawLine(x0, y0, xf, yf, p)
        p.style = Paint.Style.FILL
    }

    /** Soft contact shadow under the car, so it sits on the ground rather than floating. */
    private fun shadow(c: Canvas, car: RectF, alpha: Float) {
        // along the car's own ground axes (see road()): centre of the footprint, long axis rear → front
        val w = car.width(); val h = car.height()
        val cx = car.left + 0.52f * w; val cy = car.top + 0.68f * h
        val len = kotlin.math.hypot(0.35f * w, 0.249f * h) * 1.15f
        val wid = kotlin.math.hypot(0.27f * w, 0.074f * h) * 0.75f
        val deg = Math.toDegrees(kotlin.math.atan2(0.249f * h, -0.35f * w).toDouble()).toFloat()
        val sh = if (dark) Color.argb((150 * alpha).toInt(), 0, 0, 0) else Color.argb((80 * alpha).toInt(), 0, 0, 0)
        p.shader = android.graphics.RadialGradient(cx, cy, len, intArrayOf(sh, sh, Color.TRANSPARENT), floatArrayOf(0f, 0.45f, 1f), android.graphics.Shader.TileMode.CLAMP)
        c.save(); c.rotate(deg, cx, cy); c.scale(1f, wid / len, cx, cy); c.drawCircle(cx, cy, len, p); c.restore()
        p.shader = null
    }

    private fun glint(c: Canvas, car: RectF, t: Float) {
        val g = ((t - 2.5f) % 7f) / 1.6f
        if (t < 2.5f || g !in 0f..1f) return
        val gx = car.left - car.width() * 0.3f + car.width() * 1.6f * g
        p.shader = android.graphics.LinearGradient(gx - car.width() * 0.08f, car.top, gx + car.width() * 0.08f, car.top + car.height() * 0.3f,
            intArrayOf(Color.TRANSPARENT, Color.argb(80, 255, 255, 255), Color.TRANSPARENT), null, android.graphics.Shader.TileMode.CLAMP)
        p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP)
        c.drawRect(car, p)
        p.xfermode = null; p.shader = null
    }

    private fun cap(c: Canvas, s: String, x: Float, y: Float, u: Float, color: Int? = null) {
        txt.textAlign = Paint.Align.LEFT; txt.typeface = medium; txt.textSize = CAP_U * u; txt.color = color ?: ink(170); txt.letterSpacing = 0.16f
        c.drawText(s, x, y, txt); txt.letterSpacing = 0f
    }
}

private const val PI_F = Math.PI.toFloat()

/**
 * Page two: range at steady speeds (left) and what you've used since the last charge (right).
 * Sized for a 7-inch head unit at arm's length: nothing smaller than 3.4% of the screen height.
 * Steady-speed use = rolling + drivetrain [ROLL], aero ∝ v², and the AC/electronics draw spread over the km.
 */
class RangeArt {
    class Band(val kmh: Int, val per100: Double, val km: Double)
    class Tally(val sinceLabel: String, val km: Double, val pctUsed: Double, val kwh: Double, val per100: Double,
                val regenKwh: Double, val auxShare: Double, val rupees: Double)

    companion object {
        const val ROLL = 6.5 // GUESS: kWh/100km at steady speed before aero and AC; fit against real highway logs later
        const val AERO = 0.000972 // kWh/100km per (km/h)²: ½·1.2·0.68 m² CdA, 90% drivetrain
        fun steadyPer100(kmh: Double, auxKw: Double) = ROLL + AERO * kmh * kmh + auxKw * 100 / kmh
        fun bands(kwhLeft: Double, auxKw: Double, mine: Double) =
            listOf(40, 60, 80, 100, 120).map { v -> steadyPer100(v.toDouble(), auxKw).let { Band(v, it, kwhLeft / it * 100) } } +
                Band(0, mine, kwhLeft / mine * 100)
        fun easeInOut(x: Float): Float { val k = x.coerceIn(0f, 1f); return if (k < .5f) 4 * k * k * k else 1 - (-2 * k + 2).pow(3) / 2 }
    }

    var dark = true
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private fun ink(v: Int, a: Int = 255): Int { val g = if (dark) v else 255 - (v * 1.08f).toInt().coerceAtMost(255); return Color.argb(a, g, g, g) }
    private fun ease(x: Float) = 1 - (1 - x.coerceIn(0f, 1f)).pow(3)

    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    /** Ease-out with a long, soft landing (expo): numbers and bars settle rather than stop. */
    private fun settle(x: Float) = x.coerceIn(0f, 1f).let { if (it >= 1f) 1f else 1 - 2f.pow(-10 * it) }

    fun draw(c: Canvas, a: Rect, t: Float, bands: List<Band>, tally: Tally?) {
        c.drawColor(ink(0))
        val u = a.height() / 100f
        val mid = a.left + a.width() * SPLIT

        // ---- Left: range at steady speeds, rows filling the height ----
        val l = a.left + 5f * u; val r = mid - 5f * u
        cap(c, "RANGE AT STEADY SPEED", l, a.top + 9f * u, u)
        val maxKm = bands.maxOfOrNull { it.km } ?: 1.0
        val top0 = a.top + 21f * u; val rowH = (a.bottom - 9f * u - top0) / (bands.size - 1)
        val labW = 17.5f * u; val barL = l + labW; val numR = r; val barR = numR - 27f * u
        bands.forEachIndexed { i, b ->
            val mine = b.kmh == 0
            val y = top0 + i * rowH
            val e = settle((t - 0.15f - i * 0.07f) / 1.1f)
            val slide = (1 - e) * 4f * u
            txt.textAlign = Paint.Align.LEFT
            if (mine) { txt.typeface = medium; txt.textSize = CAP_U * u; txt.color = ink(255); txt.letterSpacing = 0.06f; c.drawText("YOURS", l, y + 1.6f * u, txt); txt.letterSpacing = 0f }
            else { txt.typeface = regular; txt.textSize = 6.6f * u; txt.color = ink(215); c.drawText("${b.kmh}", l + slide, y + 2.4f * u, txt) }
            val bh = if (mine) 2.8f * u else 2.0f * u
            p.style = Paint.Style.FILL; p.color = ink(36)
            c.drawRoundRect(barL, y - bh / 2, barR, y + bh / 2, bh / 2, bh / 2, p)
            val w = (barR - barL) * (b.km / maxKm).toFloat() * e
            p.color = if (mine) ink(255) else ink((130 + 110 * (b.km / maxKm)).toInt())
            c.drawRoundRect(barL, y - bh / 2, barL + w, y + bh / 2, bh / 2, bh / 2, p)
            txt.textAlign = Paint.Align.RIGHT; txt.typeface = if (mine) medium else regular; txt.textSize = 8.6f * u; txt.color = ink(255, (255 * min(1f, e * 2)).toInt())
            c.drawText("${(b.km * e).roundToInt()}", numR - 8f * u, y + 3f * u, txt)
            txt.typeface = medium; txt.textSize = UNIT_U * u; txt.color = ink(165)
            c.drawText("km", numR, y + 3f * u, txt)
        }

        // divider draws itself in from the middle
        val dv = settle((t - 0.2f) / 0.9f)
        val cy = (a.top + a.bottom) / 2f; val half = (a.height() / 2f - 8f * u) * dv
        p.style = Paint.Style.FILL; p.color = ink(46)
        c.drawRect(mid - 0.12f * u, cy - half, mid + 0.12f * u, cy + half, p)

        // ---- Right: since last charge ----
        val rl = mid + 5f * u; val rr = a.right - 5f * u
        if (tally == null) {
            cap(c, "SINCE LAST FULL CHARGE", rl, a.top + 9f * u, u)
            txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = 5.4f * u; txt.color = ink(190)
            c.drawText("Shows after your next charge", rl, a.top + 24f * u, txt); return
        }
        cap(c, tally.sinceLabel, rl, a.top + 9f * u, u)
        val e0 = settle((t - 0.25f) / 1.3f)
        txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = 24f * u; txt.color = ink(255)
        val big = "%.1f".format(tally.km * e0)
        c.drawText(big, rl - 1f * u, a.top + 34f * u, txt)
        val bw = txt.measureText(big)
        txt.typeface = medium; txt.textSize = 6f * u; txt.color = ink(170); c.drawText("km driven", rl + bw + 2f * u, a.top + 34f * u, txt)
        val by = a.top + 39.5f * u; val bh = 1.4f * u
        p.color = ink(36); c.drawRoundRect(rl, by, rr, by + bh, bh / 2, bh / 2, p)
        p.color = ink(255); c.drawRoundRect(rl, by, rl + (rr - rl) * (tally.pctUsed / 100).toFloat().coerceIn(0f, 1f) * e0, by + bh, bh / 2, bh / 2, p)

        val cells = listOf(
            Triple("BATTERY USED", "${(tally.pctUsed * e0).roundToInt()}", "%"),
            Triple("AVERAGE", if (tally.per100.isNaN()) "–" else "%.1f".format(tally.per100), "kWh/100"),
            Triple("ENERGY", "%.1f".format(tally.kwh), "kWh"),
            Triple("REGEN", "%.1f".format(tally.regenKwh), "kWh"),
        )
        val cw = (rr - rl) / 2
        cells.forEachIndexed { i, (k, v, unit) ->
            val x = rl + (i % 2) * cw; val y = a.top + (if (i < 2) 64f else 91f) * u
            val e = settle((t - 0.5f - i * 0.09f) / 0.9f)
            val al = (255 * e).toInt(); val yy = y + (1 - e) * 3f * u
            cap(c, k, x, yy - VALUE_U * u * 0.9f, u, al)
            txt.textAlign = Paint.Align.LEFT; txt.typeface = regular; txt.textSize = VALUE_U * u; txt.color = ink(255, al)
            c.drawText(v, x, yy, txt)
            val vw = txt.measureText(v)
            txt.typeface = medium; txt.textSize = UNIT_U * u; txt.color = ink(165, al); c.drawText(unit, x + vw + 1.2f * u, yy, txt)
        }
    }

    private fun cap(c: Canvas, s: String, x: Float, y: Float, u: Float, alpha: Int = 255, color: Int? = null) {
        txt.textAlign = Paint.Align.LEFT; txt.typeface = medium; txt.textSize = CAP_U * u; txt.letterSpacing = 0.16f
        txt.color = color ?: ink(165, alpha)
        c.drawText(s, x, y, txt); txt.letterSpacing = 0f
    }
}

/**
 * Shown on the car screen only while the car reports it's plugged in. The silver Kona at rest, a cable into the
 * charge port in the grille with pulses of light flowing in (faster at higher kW), and the charge on the right.
 */
class ChargeArt(private val car: android.graphics.Bitmap) {
    companion object {
        /** Where the charge port sits in aa/charging.webp, as fractions of the image (projected from the 3D render). */
        const val PORT_X = 0.3574f; const val PORT_Y = 0.5841f
        val GREEN = Color.rgb(61, 220, 132); val BLUE = Color.rgb(76, 155, 255)
    }
    class State(val soc: Double, val kw: Double, val dc: Boolean, val addedPct: Double, val addedKwh: Double, val rangeKm: Double)

    var dark = true
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private fun ink(v: Int, a: Int = 255): Int { val g = if (dark) v else 255 - (v * 1.08f).toInt().coerceAtMost(255); return Color.argb(a, g, g, g) }
    private fun ease(x: Float) = 1 - (1 - x.coerceIn(0f, 1f)).pow(3)

    /** Minutes to [target] %, at the current power; DC slows above 80 %, so it aims there. */
    fun minutesLeft(s: State): Int? {
        val target = if (s.dc) 80.0 else 100.0
        if (s.kw < 0.5 || s.soc >= target) return null
        return ((target - s.soc) / 100 * CAPACITY_KWH / (s.kw * 0.9) * 60).roundToInt() // ~10 % charging losses
    }

    fun draw(c: Canvas, a: Rect, t: Float, s: State) {
        c.drawColor(ink(0))
        val u = a.height() / 100f
        val boxW = a.width() * 0.6f; val boxH = a.height() * 0.88f
        val sc = min(boxW / car.width, boxH / car.height)
        val cw = car.width * sc; val ch = car.height * sc
        val x0 = a.left + (boxW - cw) / 2 + 4f * u; val y0 = a.bottom - ch // cable runs off the bottom edge
        val fade = ease(t / 0.8f)

        // the car with the connector in the grille port; a thin LED ring at the port breathes while it charges
        val tint = if (s.dc) BLUE else GREEN
        val dst = RectF(x0, y0, x0 + cw, y0 + ch)
        p.style = Paint.Style.FILL; p.alpha = (255 * fade).toInt(); c.drawBitmap(car, null, dst, p)
        val px = x0 + cw * PORT_X; val py = y0 + ch * PORT_Y
        val glow = (0.55f + 0.45f * sin(t * 2.2f)) * fade
        p.style = Paint.Style.STROKE; p.strokeWidth = 0.9f * u
        p.color = tint; p.alpha = (70 * glow).toInt(); c.drawCircle(px, py, 2.3f * u, p)
        p.strokeWidth = 0.35f * u; p.alpha = (255 * glow).toInt(); c.drawCircle(px, py, 2.3f * u, p)
        p.style = Paint.Style.FILL

        // ---- right panel ----
        val rl = a.left + a.width() * 0.64f; val rr = a.right - 6f * u
        cap(c, if (s.dc) "FAST CHARGING · DC" else "CHARGING · AC", rl, a.top + 15f * u, u, color = tint)
        val e = ease((t - 0.4f) / 1.2f)
        txt.typeface = thin; txt.textSize = 24f * u; txt.color = ink(255); txt.textAlign = Paint.Align.LEFT
        val pct = "${(s.soc * e).roundToInt()}"
        c.drawText(pct, rl - 1f * u, a.top + 38f * u, txt)
        val pw = txt.measureText(pct)
        txt.typeface = light; txt.textSize = 7f * u; txt.color = ink(170); c.drawText("%", rl + pw + 0.5f * u, a.top + 38f * u, txt)
        // charge bar with a shimmer running along the filled part
        val by = a.top + 44f * u; val bh = 1.4f * u
        p.color = ink(34); c.drawRoundRect(rl, by, rr, by + bh, bh / 2, bh / 2, p)
        val fx = rl + (rr - rl) * (s.soc / 100).toFloat() * e
        p.color = tint; c.drawRoundRect(rl, by, fx, by + bh, bh / 2, bh / 2, p)
        val sx = rl + (fx - rl) * ((t * 0.45f) % 1f)
        p.shader = android.graphics.LinearGradient(sx - 10f * u, 0f, sx, 0f, intArrayOf(ink(0, 0), ink(0, 120)), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(maxOf(rl, sx - 10f * u), by, minOf(sx, fx), by + bh, p); p.shader = null

        txt.typeface = light; txt.textSize = 3.6f * u; txt.color = ink(150); txt.textAlign = Paint.Align.LEFT
        c.drawText("+${s.addedPct.roundToInt()}% this charge · from ${(s.soc - s.addedPct).roundToInt()}%", rl, by + 6.5f * u, txt)
        val left = minutesLeft(s)
        val cells = listOf(
            Triple("SPEED", "%.1f".format(s.kw), "kW"),
            Triple(if (s.dc) "TO 80%" else "FULL IN", left?.let { if (it >= 60) "${it / 60}h ${it % 60}" else "$it" } ?: "–", if (left != null && left < 60) "min" else if (left != null) "min" else ""),
            Triple("ENERGY", "%.1f".format(s.addedKwh), "kWh"),
            Triple("RANGE ADDED", if (s.rangeKm.isNaN()) "–" else "${s.rangeKm.roundToInt()}", "km"),
        )
        val colW = (rr - rl) / 2
        cells.forEachIndexed { i, (k, v, unit) ->
            val x = rl + (i % 2) * colW; val y = a.top + 66f * u + (i / 2) * 20f * u
            val ea = ease((t - 0.7f - i * 0.12f) / 0.8f)
            cap(c, k, x, y - 7f * u, u, (255 * ea).toInt())
            txt.typeface = light; txt.textSize = 9.5f * u; txt.color = ink(255, (255 * ea).toInt())
            c.drawText(v, x, y + 3f * u, txt)
            val vw = txt.measureText(v)
            txt.textSize = 3.4f * u; txt.color = ink(140, (255 * ea).toInt()); c.drawText(unit, x + vw + 1f * u, y + 3f * u, txt)
        }
    }

    private fun cap(c: Canvas, s: String, x: Float, y: Float, u: Float, alpha: Int = 255, color: Int? = null) {
        txt.textAlign = Paint.Align.LEFT; txt.typeface = medium; txt.textSize = 3.4f * u; txt.letterSpacing = 0.2f
        txt.color = color ?: ink(140, alpha)
        c.drawText(s, x, y, txt); txt.letterSpacing = 0f
    }
}
