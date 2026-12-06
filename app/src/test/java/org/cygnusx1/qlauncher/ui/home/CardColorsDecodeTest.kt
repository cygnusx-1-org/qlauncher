/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/**
 * The card colour hangs on single pixels, so scaling an already decoded picture must give exactly
 * what decoding its file for the card gives. Checked with Android's real graphics.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardColorsDecodeTest {
    /** A see-through banner with soft edges: a red rounded box and a white disc. */
    private fun banner(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFFF80000.toInt()
        c.drawRoundRect(RectF(w * 0.1f, h * 0.25f, w * 0.45f, h * 0.75f), h * 0.1f, h * 0.1f, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(w * 0.7f, h * 0.5f, h * 0.2f, p)
    }

    private fun png(b: Bitmap): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private fun assertSame(w: Int, h: Int) {
        val picture = banner(w, h)
        val decoded = CardColors.decodeToFit(png(picture), 330, 186)!!
        val scaled = CardColors.scaleToFit(picture, 330, 186)
        assertEquals("size for ${w}x$h", decoded.width to decoded.height, scaled.width to scaled.height)
        assertTrue("pixels for ${w}x$h", decoded.sameAs(scaled))
    }

    @Test
    fun aSmallerPictureIsEnlargedAsTheDecoderEnlargesIt() {
        assertSame(320, 180)
        val d = CardColors.decodeToFit(png(banner(320, 180)), 330, 186)!!
        // Scaled to fit the width, each side rounded on its own: one row more than a fit-centre.
        assertEquals(330 to 186, d.width to d.height)
    }

    @Test
    fun aBiggerPictureIsSampledThenScaledAsTheDecoderDoes() {
        assertSame(1280, 720)
        assertSame(640, 360)
    }

    @Test
    fun aSquarePictureKeepsItsShape() {
        assertSame(512, 512)
    }
}
