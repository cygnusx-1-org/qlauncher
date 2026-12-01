/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.cygnusx1.qlauncher.apps.qicon.LoadedQIcon
import org.cygnusx1.qlauncher.apps.qicon.QIconFonts
import org.cygnusx1.qlauncher.apps.qicon.QIconFormat
import org.cygnusx1.qlauncher.apps.qicon.QIconImages
import org.cygnusx1.qlauncher.data.QIconStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.abs

/**
 * Draws the Electric Eel example (`examples/qicon/Electric Eel.qicon`) with Android's real
 * graphics and checks where things land. Set `QICON_DUMP_DIR` to also write each preset as a PNG.
 * The network is off, so a Google font (Inter, in the transparent presets) is drawn in DM Sans;
 * `QICON_NETWORK=1` lets it be downloaded, to compare a preset with the picture it was made from.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QIconRenderTest {
    private lateinit var icon: LoadedQIcon
    private lateinit var images: QIconImages

    @Before
    fun load() {
        val file = File("../examples/qicon/Electric Eel.qicon").takeIf { it.isFile } ?: File("examples/qicon/Electric Eel.qicon")
        val http = if (System.getenv("QICON_NETWORK") == "1") {
            OkHttpClient()
        } else {
            OkHttpClient.Builder().addInterceptor { throw IOException("No network in tests") }.build()
        }
        images = QIconImages(QIconFonts(RuntimeEnvironment.getApplication()) { http })
        icon = runBlocking { images.load(file) }
    }

    private fun preset(name: String): QIconStyle = icon.spec.presets.first { it.name == name }.style

    private fun render(style: QIconStyle?, w: Int = 640, h: Int = 360): Bitmap =
        runBlocking { images.draw(icon, style, w, h) }.also { dump(it, style) }

    private fun dump(b: Bitmap, style: QIconStyle?) {
        val dir = System.getenv("QICON_DUMP_DIR") ?: return
        val name = icon.spec.presets.firstOrNull { it.style == style }?.name ?: style?.hashCode()?.toString() ?: "default"
        File(dir).mkdirs()
        File(dir, "${name.replace(Regex("[^A-Za-z0-9]+"), "_")}_${b.width}x${b.height}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Left, top, right, bottom (exclusive) of the pixels that are not fully transparent. */
    private fun content(b: Bitmap): IntArray {
        var l = b.width
        var t = b.height
        var r = 0
        var btm = 0
        for (y in 0 until b.height) {
            for (x in 0 until b.width) {
                if (Color.alpha(b.getPixel(x, y)) > 0) {
                    l = minOf(l, x)
                    t = minOf(t, y)
                    r = maxOf(r, x + 1)
                    btm = maxOf(btm, y + 1)
                }
            }
        }
        return intArrayOf(l, t, r, btm)
    }

    private fun assertCentred(box: IntArray, w: Int, h: Int) {
        val (l, t, r, b) = box.toList()
        assertTrue("horizontally centred: $l..$r in $w", abs(l - (w - r)) <= 1)
        assertTrue("vertically centred: $t..$b in $h", abs(t - (h - b)) <= 1)
    }

    /**
     * [opaque] is [clear] drawn over its background (a vertical gradient: each row's colour is at
     * its left edge): nothing moved when the background was added.
     */
    private fun assertSamePlacement(clear: Bitmap, opaque: Bitmap) {
        for (y in 0 until clear.height) {
            val bg = opaque.getPixel(0, y)
            assertEquals(255, Color.alpha(bg))
            for (x in 0 until clear.width) {
                val c = clear.getPixel(x, y)
                val a = Color.alpha(c) / 255f
                fun over(fg: Int, back: Int) = (fg * a + back * (1 - a)).toInt()
                val o = opaque.getPixel(x, y)
                val ok = abs(over(Color.red(c), Color.red(bg)) - Color.red(o)) <= 2 &&
                    abs(over(Color.green(c), Color.green(bg)) - Color.green(o)) <= 2 &&
                    abs(over(Color.blue(c), Color.blue(bg)) - Color.blue(o)) <= 2
                assertTrue("($x, $y): ${Integer.toHexString(c)} over ${Integer.toHexString(bg)} is not ${Integer.toHexString(o)}", ok)
            }
        }
    }

    @Test
    fun hasTheFivePresets() {
        assertEquals(
            listOf("Banner", "Transparent", "Transparent, large text", "Logo", "Logo on background"),
            icon.spec.presets.map { it.name },
        )
    }

    @Test
    fun everyPresetHasANameInEveryLanguageOfTheApp() {
        // The languages QLauncher is translated into, as Android reports them.
        val languages = listOf(
            "ar", "az", "bg", "ca", "cs", "da", "de", "el", "es", "et", "fa-IR", "fi", "fr", "gl-ES", "he", "hi", "hr", "hu", "hy",
            "in", "it", "iw", "ja", "ka-GE", "ko", "lt", "lv", "mo", "ms", "nb", "nl", "pl", "pt-BR", "pt-PT", "ro", "ru", "sk", "sl",
            "sq", "sr", "sv", "te", "th", "tr", "uk", "vi", "zh-CN", "zh-TW",
        )
        icon.spec.presets.forEach { p ->
            languages.forEach { tag ->
                val parts = tag.split('-')
                val locale = if (parts.size > 1) Locale(parts[0], parts[1]) else Locale(parts[0])
                // Some names are the same as in English ("Banner" in German), so ask for one, not a different one.
                assertTrue("${p.name} has a name for $tag", QIconFormat.lookupTags(locale).any { it in p.names })
            }
        }
    }

    @Test
    fun aCardStartsWithTheDefaultPreset() {
        assertEquals("Logo on background", icon.spec.defaultPreset)
        val own = render(null)
        val preset = render(preset("Logo on background"))
        assertTrue("a card with no style of its own is drawn as the default preset", own.sameAs(preset))
        assertNear(Color.rgb(0x22, 0x2E, 0x42), own.getPixel(0, 0))
    }

    private fun assertNear(expected: Int, actual: Int, tolerance: Int = 1) {
        val ok = abs(Color.red(expected) - Color.red(actual)) <= tolerance &&
            abs(Color.green(expected) - Color.green(actual)) <= tolerance &&
            abs(Color.blue(expected) - Color.blue(actual)) <= tolerance
        assertTrue("${Integer.toHexString(actual)} is not ${Integer.toHexString(expected)}", ok)
    }

    @Test
    fun bannerHasItsGradientAndIsCentred() {
        val b = render(preset("Banner"))
        // Top to bottom, #222E42 to #1C2636; the same along a row.
        assertNear(Color.rgb(0x22, 0x2E, 0x42), b.getPixel(0, 0))
        assertNear(Color.rgb(0x1C, 0x26, 0x36), b.getPixel(639, 359))
        assertEquals(b.getPixel(0, 100), b.getPixel(639, 100))
        assertCentred(content(render(preset("Banner").copy(transparent = true, shadow = false))), 640, 360)
    }

    @Test
    fun aCardColourReplacesTheGradient() {
        val b = render(preset("Banner").copy(background = Color.rgb(0x40, 0x10, 0x10)))
        assertEquals(Color.rgb(0x40, 0x10, 0x10), b.getPixel(0, 0))
        assertEquals(Color.rgb(0x40, 0x10, 0x10), b.getPixel(639, 359))
    }

    @Test
    fun theShadowDarkensAroundTheLogoOnly() {
        val shadowed = render(preset("Banner"))
        val plain = render(preset("Banner").copy(shadow = false))
        // Just left of the logo (which starts near x = 66) the shadow darkens the background...
        val y = 180
        assertTrue(Color.red(shadowed.getPixel(56, y)) < Color.red(plain.getPixel(56, y)))
        // ...and shows through the logo's see-through middle, as in the picture it was made from,
        // while the background far from the logo is untouched.
        assertTrue(Color.red(shadowed.getPixel(150, 180)) < Color.red(plain.getPixel(150, 180)))
        assertEquals(plain.getPixel(0, 0), shadowed.getPixel(0, 0))
        assertEquals(plain.getPixel(639, 359), shadowed.getPixel(639, 359))
        assertEquals(plain.getPixel(620, 20), shadowed.getPixel(620, 20))
    }

    @Test
    fun transparentPresetsHaveNoBackground() {
        listOf("Transparent", "Transparent, large text", "Logo").forEach { name ->
            val b = render(preset(name))
            assertEquals(name, 0, Color.alpha(b.getPixel(0, 0)))
            assertEquals(name, 0, Color.alpha(b.getPixel(639, 359)))
            assertCentred(content(b), 640, 360)
        }
    }

    @Test
    fun logoAloneIsCentred() {
        assertCentred(content(render(preset("Logo"))), 640, 360)
    }

    @Test
    fun backgroundDoesNotMoveAnything() {
        assertSamePlacement(render(preset("Banner").copy(transparent = true)), render(preset("Banner")))
        val logo = preset("Logo on background")
        assertSamePlacement(render(logo.copy(transparent = true)), render(logo))
    }

    @Test
    fun hiddenTextLeavesTheLogoCentred() {
        val withText = content(render(QIconStyle(transparent = true, shadow = false)))
        val without = content(render(QIconStyle(transparent = true, showText = false, shadow = false)))
        assertCentred(without, 640, 360)
        // The logo keeps its size: only the words are gone.
        assertEquals(withText[3] - withText[1], without[3] - without[1])
    }

    @Test
    fun squareCardStacksLogoAndText() {
        val both = content(render(QIconStyle(transparent = true, shadow = false), 360, 360))
        assertCentred(both, 360, 360)
        val logoOnly = content(render(QIconStyle(transparent = true, showText = false, shadow = false), 360, 360))
        assertTrue("stacked: ${both.toList()} is taller than ${logoOnly.toList()}", both[3] - both[1] > logoOnly[3] - logoOnly[1])
    }
}
