/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.qicon

/**
 * The inked extent of a line of text drawn with its origin at (0, baseline 0), at one font
 * size: [inkTop] is negative (above the baseline), [inkLeft] usually small and positive.
 */
data class TextInk(val inkLeft: Float, val inkTop: Float, val inkRight: Float, val inkBottom: Float) {
    val width: Float get() = inkRight - inkLeft
    val height: Float get() = inkBottom - inkTop

    fun scaled(f: Float) = TextInk(inkLeft * f, inkTop * f, inkRight * f, inkBottom * f)
}

/** Where things go on a card [width] x [height] pixels. */
data class QIconPlacement(
    val logoLeft: Float,
    val logoTop: Float,
    val logoWidth: Float,
    val logoHeight: Float,
    /** The text's origin: x of its first glyph's origin, y of its baseline. */
    val textX: Float,
    val baseline: Float,
    /** Font size in pixels; 0 when no text is drawn. */
    val fontPx: Float,
) {
    val hasLogo: Boolean get() = logoWidth > 0f && logoHeight > 0f
}

/**
 * Lays out a `.qicon`: the logo and the words form one group, side by side ([QIconLayout.Row])
 * or stacked ([QIconLayout.Column]), centred on the card. The logo is centred on the words'
 * ink, so a word with no ascenders sits where a word with them does. A group too big for the
 * card is shrunk as a whole to fit inside [MARGIN] of each edge. Without words the logo is
 * centred on its own. Plain arithmetic, so it is tested on the JVM.
 */
object QIconLayoutEngine {
    /** Kept clear on each side, as a fraction of the card's width or height. */
    const val MARGIN = 0.04f

    /** Wider than this (width / height), [QIconLayout.Auto] is a row; otherwise a column. */
    const val ROW_ASPECT = 1.25f

    /** The size [ink] is measured at, in pixels: large, so whole-pixel bounds are precise when scaled down. */
    const val INK_REFERENCE_PX = 400f

    /**
     * @param logoAspect the logo picture's width / height, or 0 without one.
     * @param ink the text's ink at [INK_REFERENCE_PX], or null without text.
     */
    fun place(look: QIconLook, width: Int, height: Int, logoAspect: Float, ink: TextInk?): QIconPlacement {
        val w = width.toFloat()
        val h = height.toFloat()
        var logoH = if (logoAspect > 0f) look.logoSize * h else 0f
        var logoW = logoH * logoAspect
        val withText = look.showText && ink != null && ink.width > 0f
        var fontPx = if (withText) look.textSize * h else 0f
        var textInk = if (withText) ink!!.scaled(fontPx / INK_REFERENCE_PX) else TextInk(0f, 0f, 0f, 0f)
        val both = logoW > 0f && withText
        var gap = if (both) look.gap * h else 0f
        val row = when (look.layout) {
            QIconLayout.Row -> true
            QIconLayout.Column -> false
            QIconLayout.Auto -> w >= ROW_ASPECT * h
        }

        fun groupWidth() = if (row) logoW + gap + textInk.width else maxOf(logoW, textInk.width)
        fun groupHeight() = if (row) maxOf(logoH, textInk.height) else logoH + gap + textInk.height

        val gw = groupWidth()
        val gh = groupHeight()
        if (gw <= 0f || gh <= 0f) return QIconPlacement(0f, 0f, 0f, 0f, 0f, 0f, 0f)
        val fit = minOf(1f, w * (1 - 2 * MARGIN) / gw, h * (1 - 2 * MARGIN) / gh)
        if (fit < 1f) {
            logoW *= fit
            logoH *= fit
            fontPx *= fit
            gap *= fit
            textInk = textInk.scaled(fit)
        }
        val groupW = groupWidth()
        val groupH = groupHeight()

        return if (row) {
            val left = (w - groupW) / 2
            val centreY = h / 2
            QIconPlacement(
                logoLeft = left,
                logoTop = centreY - logoH / 2,
                logoWidth = logoW,
                logoHeight = logoH,
                textX = left + logoW + gap - textInk.inkLeft,
                baseline = centreY - (textInk.inkTop + textInk.inkBottom) / 2,
                fontPx = fontPx,
            )
        } else {
            val top = (h - groupH) / 2
            val inkTopY = top + logoH + gap
            QIconPlacement(
                logoLeft = (w - logoW) / 2,
                logoTop = top,
                logoWidth = logoW,
                logoHeight = logoH,
                textX = (w - textInk.width) / 2 - textInk.inkLeft,
                baseline = inkTopY - textInk.inkTop,
                fontPx = fontPx,
            )
        }
    }
}
