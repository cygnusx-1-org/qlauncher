/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps

import org.cygnusx1.qlauncher.apps.qicon.QIconLayout
import org.cygnusx1.qlauncher.apps.qicon.QIconLayoutEngine
import org.cygnusx1.qlauncher.apps.qicon.QIconLook
import org.cygnusx1.qlauncher.apps.qicon.TextInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QIconLayoutEngineTest {
    private val ref = QIconLayoutEngine.INK_REFERENCE_PX

    /** Ink of a line 3 em wide and 0.7 em tall (cap height), starting 0.05 em after its origin. */
    private val ink = TextInk(0.05f * ref, -0.7f * ref, 3.05f * ref, 0f)

    private fun look(
        layout: QIconLayout = QIconLayout.Auto,
        logo: Float = 0.5f,
        showText: Boolean = true,
        text: Float = 0.1f,
        gap: Float = 0.05f,
    ) = QIconLook(layout, transparent = true, background = null, logoSize = logo, showText = showText, textSize = text, gap = gap, wordColors = listOf(0))

    private fun eq(expected: Float, actual: Float) = assertEquals(expected, actual, 0.01f)

    @Test
    fun rowIsCentredOnTheCard() {
        // 640x360: logo 180x180, gap 18, text 3 em of 36 px = 108 wide, 25.2 tall.
        val p = QIconLayoutEngine.place(look(), 640, 360, 1f, ink)
        val group = 180f + 18f + 108f
        eq((640 - group) / 2, p.logoLeft)
        eq(90f, p.logoTop)
        eq(180f, p.logoWidth)
        eq(36f, p.fontPx)
        // The ink starts one gap after the logo: the origin sits its left bearing before that.
        eq(p.logoLeft + 180f + 18f - 0.05f * 36f, p.textX)
        // The ink (baseline-25.2 to baseline) is centred on the card.
        eq(180f + 12.6f, p.baseline)
    }

    @Test
    fun withoutTextTheLogoIsCentredAndKeepsItsSize() {
        val withText = QIconLayoutEngine.place(look(), 640, 360, 0.9f, ink)
        val p = QIconLayoutEngine.place(look(showText = false), 640, 360, 0.9f, ink)
        eq(withText.logoWidth, p.logoWidth)
        eq(withText.logoHeight, p.logoHeight)
        eq((640 - p.logoWidth) / 2, p.logoLeft)
        eq((360 - p.logoHeight) / 2, p.logoTop)
        eq(0f, p.fontPx)
    }

    @Test
    fun autoStacksOnNarrowCards() {
        val p = QIconLayoutEngine.place(look(), 360, 360, 1f, ink)
        // Column: logo 180, gap 18, ink 25.2; the group is centred.
        val group = 180f + 18f + 25.2f
        eq((360 - group) / 2, p.logoTop)
        eq(90f, p.logoLeft)
        eq(p.logoTop + 180f + 18f + 25.2f, p.baseline)
        eq((360 - 108f) / 2 - 0.05f * 36f, p.textX)
        assertTrue(QIconLayoutEngine.ROW_ASPECT * 360 > 360)
    }

    @Test
    fun forcedLayoutsWin() {
        val row = QIconLayoutEngine.place(look(layout = QIconLayout.Row), 360, 360, 1f, ink)
        eq(row.logoTop, (360 - row.logoHeight) / 2)
        val column = QIconLayoutEngine.place(look(layout = QIconLayout.Column), 640, 360, 1f, ink)
        assertTrue(column.baseline > column.logoTop + column.logoHeight)
    }

    @Test
    fun tooBigShrinksAsOneWithinTheMargin() {
        val p = QIconLayoutEngine.place(look(logo = 1f, text = 0.5f), 640, 360, 1f, ink)
        // Unshrunk: 360 + 18 + 540 = 918 wide; the group fits 92% of 640.
        val fit = 640 * (1 - 2 * QIconLayoutEngine.MARGIN) / 918f
        eq(360f * fit, p.logoWidth)
        eq(180f * fit, p.fontPx)
        eq(640 * QIconLayoutEngine.MARGIN, p.logoLeft)
    }

    @Test
    fun nothingToDraw() {
        val p = QIconLayoutEngine.place(look(logo = 0f, showText = false), 640, 360, 0f, null)
        assertEquals(false, p.hasLogo)
        eq(0f, p.fontPx)
    }
}
