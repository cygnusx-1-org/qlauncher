/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.ui.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Test

class CardColorsTest {
    @Test
    fun aBannerShrinksToTheWholeBox() {
        assertEquals(64 to 36, CardColors.paletteSize(320, 180))
        assertEquals(64 to 36, CardColors.paletteSize(640, 360))
    }

    @Test
    fun otherShapesKeepTheirShapeInsideTheBox() {
        assertEquals(36 to 36, CardColors.paletteSize(512, 512))
        assertEquals(64 to 21, CardColors.paletteSize(300, 100))
        assertEquals(18 to 36, CardColors.paletteSize(100, 200))
    }

    @Test
    fun smallPicturesAreReadAsTheyAre() {
        assertEquals(48 to 27, CardColors.paletteSize(48, 27))
        assertEquals(64 to 36, CardColors.paletteSize(64, 36))
    }

    @Test
    fun aVeryThinPictureKeepsAtLeastOnePixel() {
        assertEquals(64 to 1, CardColors.paletteSize(10_000, 10))
    }

    @Test
    fun aSmallerBannerIsEnlargedWhileDecodingToFillTheCardWidth() {
        // The YouTube pack banner on a 330 x 186 card: no sampling, scaled by 330 / 320, and the
        // height rounds up to the card's 186 (a fit-centre after decoding gives 185).
        val d = CardColors.fitDecode(320, 180, 330, 186, "image/png")
        assertEquals(1, d.sampleSize)
        assertEquals(1.03125f, d.scale, 1e-6f)
        assertEquals(330 to 186, d.decodedSize(320, 180))
    }

    @Test
    fun aPictureTwiceTheCardIsScaledNotSampled() {
        val d = CardColors.fitDecode(640, 360, 330, 186, "image/png")
        assertEquals(1, d.sampleSize)
        assertEquals(330 to 186, d.decodedSize(640, 360))
    }

    @Test
    fun aPictureThreeTimesTheCardIsSampledByTwoFirst() {
        val d = CardColors.fitDecode(1280, 720, 330, 186, "image/png")
        assertEquals(2, d.sampleSize)
        assertEquals(330 to 186, d.decodedSize(640, 360))
    }

    @Test
    fun anExactFitIsNotScaled() {
        val d = CardColors.fitDecode(330, 186, 330, 186, "image/png")
        assertEquals(1, d.sampleSize)
        assertEquals(false, d.scales)
    }

    @Test
    fun samplingRoundsBySourceType() {
        assertEquals(160 to 90, CardColors.sampledSize(321, 181, 2, "image/png"))
        assertEquals(161 to 91, CardColors.sampledSize(321, 181, 2, "image/jpeg"))
        assertEquals(161 to 91, CardColors.sampledSize(321, 181, 2, "image/webp"))
        // JPEG samples by at most 8 itself, then divides the rest.
        assertEquals(312 to 187, CardColors.sampledSize(5000, 3000, 16, "image/jpeg"))
    }

    @Test
    fun fadeEndsTransparentAndShineEndsWhite() {
        val glow = Color(0xFFF47920.toInt())
        assertEquals(glow.toArgb(), CardColors.lerpArgb(glow, Color.Transparent, 0f).toArgb())
        assertEquals(0, CardColors.lerpArgb(glow, Color.Transparent, 1f).toArgb())
        assertEquals(Color.White.toArgb(), CardColors.lerpArgb(glow, Color.White, 1f).toArgb())
    }

    @Test
    fun colourMovesInThirtySecondSteps() {
        val glow = Color(0xFF000000.toInt())
        // 0.5 is step 16 of 32: half way, each channel truncated.
        assertEquals(0xFF7F7F7F.toInt(), CardColors.lerpArgb(glow, Color.White, 0.5f).toArgb())
        // 0.01 rounds to step 0: no change yet.
        assertEquals(glow.toArgb(), CardColors.lerpArgb(glow, Color.White, 0.01f).toArgb())
    }
}
