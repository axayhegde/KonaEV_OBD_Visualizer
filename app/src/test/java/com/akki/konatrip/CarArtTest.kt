package com.akki.konatrip

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.min
import kotlin.math.sin

/** Hero page: drives in, parks, lights come on at 3 s, then drives off at 30-50 km/h from 4.5 s. Akki's real tyre readings. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class HeroArtTest {
    @Test fun frames() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        fun bmp(n: String) = ctx.assets.open(n).use { android.graphics.BitmapFactory.decodeStream(it) }
        val out = File("build/outputs/hero").apply { mkdirs() }
        val tyres = listOf(37.0 to 26, 35.0 to 26, 36.0 to 25, 36.0 to 25)
        for (dark in listOf(true, false)) {
            val art = HeroArt((0..5).map { bmp("aa/off$it.webp") }, (0..5).map { bmp("aa/on$it.webp") }).also { it.dark = dark }
            // opens parked, pulls away to 90 km/h (air streaks), brakes hard at 8.5 s (brake lights), new score at 11 s
            for (f in 0 until 13 * 30) {
                val t = f / 30f
                val lv = if (!dark || t < 3f) 0f else art.lightLevel(true, t - 3f)
                val kmh = when { t < 3.5f -> 0f; t < 8.5f -> min(90f, (t - 3.5f) * 25f); else -> maxOf(0f, 90f - (t - 8.5f) * 30f) }
                val kw = when { t in 3.5f..6.5f -> 60f; t in 8.5f..11f -> -38f; else -> 12f }
                val b = Bitmap.createBitmap(1280, 620, Bitmap.Config.ARGB_8888)
                art.draw(Canvas(b), Rect(0, 0, 1280, 620), t, lv, kmh, HeroArt.Info("READY", true, 72f, 205.0, 28.0), kw = kw)
                if (f % 2 == 0) File(out, (if (dark) "night" else "day") + "-%03d.png".format(f / 2)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}

/** Charging page preview: home AC at 7.2 kW, 62 % and climbing. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ChargeArtTest {
    @Test fun frames() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val car = ctx.assets.open("aa/charging.webp").use { android.graphics.BitmapFactory.decodeStream(it) }
        val out = File("build/outputs/charge").apply { mkdirs() }
        for (dark in listOf(true, false)) {
            val art = ChargeArt(car).also { it.dark = dark }
            for (f in 0 until 6 * 30) {
                val b = Bitmap.createBitmap(1280, 620, Bitmap.Config.ARGB_8888)
                art.draw(Canvas(b), Rect(0, 0, 1280, 620), f / 30f, ChargeArt.State(62.0, 7.2, false, 28.0, 11.0, 81.0))
                if (f % 2 == 0) File(out, (if (dark) "night" else "day") + "-%03d.png".format(f / 2)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            // a DC fast-charge still, to show the blue
            val b = Bitmap.createBitmap(1280, 620, Bitmap.Config.ARGB_8888)
            ChargeArt(car).also { it.dark = dark }.draw(Canvas(b), Rect(0, 0, 1280, 620), 5f, ChargeArt.State(54.0, 46.0, true, 34.0, 13.3, 98.0))
            File(out, (if (dark) "night" else "day") + "-dc.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}

/** The four swipeable pages: car, current trip, since last full charge, car state. Stills plus a swipe-through. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class FourPagesTest {
    @Test fun frames() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        fun bmp(n: String) = ctx.assets.open(n).use { android.graphics.BitmapFactory.decodeStream(it) }
        val out = File("build/outputs/four").apply { mkdirs() }
        val tyres = listOf(37.0 to 26, 35.0 to 26, 36.0 to 25, 36.0 to 25)
        val bands = RangeArt.bands(0.72 * CAPACITY_KWH * 0.964, 0.67, 13.8)
        val tally = RangeArt.Tally("SINCE FULL CHARGE  ·  6 TRIPS", 96.2, 28.0, 12.6, 13.1, 2.9, 0.0)
        val trip = TripArt.Info(true, 18.4, 24.0, 62.0, 55.0, 2.4, 13.0, 13.8, 46.0, 3.1)
        val info = HeroArt.Info("READY", true, 72f, 205.0, 28.0)
        for (dark in listOf(true, false)) {
            val hero = HeroArt((0..5).map { bmp("aa/off$it.webp") }, (0..5).map { bmp("aa/on$it.webp") }).also { it.dark = dark }
            val range = RangeArt().also { it.dark = dark }
            val tr = TripArt().also { it.dark = dark }
            val hl = HealthArt().also { it.dark = dark }
            val area = Rect(0, 0, 1280, 620)
            fun page(c: Canvas, i: Int, since: Float) = when (i) {
                0 -> hero.draw(c, area, since, 0f, 0f, info, intro = 99f)
                1 -> tr.draw(c, area, since, trip)
                2 -> range.draw(c, area, since, bands, tally)
                else -> hl.draw(c, area, since, tyres, 25, 27, 28.0, 24.0)
            }
            val name = if (dark) "night" else "day"
            // narrowest full-height shape, and a split-screen half window
            // split screen cards: 2/3 of the screen (as on Akki's head unit) and 1/3
            val cp = CompactArt(bmp("aa/off0.webp"), bmp("aa/on0.webp")).also { it.dark = dark }
            for ((tag, w) in listOf("two-thirds" to 570, "one-third" to 360)) for (i in 0..3) {
                val b = Bitmap.createBitmap(w, 455, Bitmap.Config.ARGB_8888); val c = Canvas(b); val card = Rect(0, 0, w, 455)
                when (i) {
                    0 -> cp.car(c, card, 6f, info, dark)
                    1 -> cp.trip(c, card, 6f, trip)
                    2 -> cp.range(c, card, 6f, bands, tally)
                    else -> cp.health(c, card, 6f, tyres, 25, 27, 28.0, 24.0)
                }
                pageDots(c, card, i.toFloat(), 4, dark)
                File(out, "$name-$tag-${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            for ((tag, w, h) in listOf(Triple("narrow", 1240, 620))) for (i in 0..3) {
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
                val ar = fitPage(Rect(0, 0, w, h))
                when (i) {
                    0 -> hero.draw(c, ar, 6f, 0f, 0f, info, intro = 99f)
                    1 -> tr.draw(c, ar, 6f, trip)
                    2 -> range.draw(c, ar, 6f, bands, tally)
                    else -> hl.draw(c, ar, 6f, tyres, 25, 27, 28.0, 24.0)
                }
                pageDots(c, ar, i.toFloat(), 4, dark)
                File(out, "$name-$tag-page${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            for (i in 0..3) {
                val b = Bitmap.createBitmap(1280, 620, Bitmap.Config.ARGB_8888); val c = Canvas(b)
                page(c, i, 6f); pageDots(c, area, i.toFloat(), 4, dark)
                File(out, "$name-page${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            // swipe-through: hold 3 s on each page, then slide to the next as the app does
            var f = 0
            for (i in 0..3) for (k in 0 until 45 + (if (i < 3) 14 else 0)) {
                val b = Bitmap.createBitmap(1280, 620, Bitmap.Config.ARGB_8888); val c = Canvas(b)
                if (k < 45) { page(c, i, 1f + k / 15f); pageDots(c, area, i.toFloat(), 4, dark) }
                else {
                    val since = (k - 45) / 15f; val kk = (since / 0.9f).coerceIn(0f, 1f)
                    pageSlide(c, area, i, i + 1, kk, 1, since, if (dark) android.graphics.Color.BLACK else android.graphics.Color.WHITE) { cc, w, s2 -> page(cc, w, s2) }
                    pageDots(c, area, i + kk, 4, dark)
                }
                File(out, "$name-swipe-%03d.png".format(f++)).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}

/** Your own page of readings on the car screen: wide, and the two split screen cards; day and night. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class TilesArtTest {
    @Test fun frames() {
        val ctx = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val out = File("build/outputs/tiles").apply { mkdirs() }
        val car = CarData(socDisplay = 72.0, soh = 96.4, battMinC = 25, battMaxC = 27, outdoorC = 31.0, indoorC = 24.0, inletC = 26,
            tyres = listOf(37.0 to 26, 35.0 to 26, 36.0 to 25, 29.0 to 25), odoKm = 61234, auxV = 12.6)
        val tally = RangeArt.Tally("SINCE FULL CHARGE  ·  6 TRIPS", 96.2, 28.0, 12.6, 13.1, 2.9, 0.0, at = System.currentTimeMillis() - 30 * 3_600_000L)
        val f = CarFrame.of(Snap(car, LiveState(), emptyList(), tally), 0.67)
        val p = CarPainter(ctx.assets)
        val pages = listOf(
            CarPage(title = "Temperatures", tiles = listOf("outside", "cabin", "batt", "coolant", "tyretemps", "full.time")),
            CarPage(title = "At a glance", tiles = listOf("car", "soc", "range", "outside")),
            CarPage(title = "Tyres", tiles = listOf("tyre0", "tyre1", "tyre2", "tyre3")),
        )
        for (dark in listOf(true, false)) {
            p.dark = dark
            val name = if (dark) "night" else "day"
            pages.forEachIndexed { i, pg ->
                for ((tag, w, h) in listOf(Triple("full", 1280, 620), Triple("two-thirds", 570, 455), Triple("one-third", 360, 455))) {
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
                    val r = Rect(0, 0, w, h); val compact = w < h * COMPACT_ASPECT
                    p.paint(c, if (compact) r else fitPage(r), compact, pg, 6f, 99f, 0f, dark, f)
                    File(out, "$name-$tag-${i + 1}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        }
    }
}
