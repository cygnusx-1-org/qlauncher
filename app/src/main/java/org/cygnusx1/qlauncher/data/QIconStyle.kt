/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.data

import kotlinx.serialization.Serializable

/**
 * How one card shows its `.qicon` icon: the card's own choices on top of the look the file
 * describes. Null (and an empty map) keeps the file's choice. An icon's presets are values of
 * this class too.
 */
@Serializable
data class QIconStyle(
    /** Shows the icon's words. */
    val showText: Boolean? = null,
    /** The logo's size, in percent of the size the file gives it. */
    val logoScale: Int? = null,
    /** The words' size, in percent of the size the file gives them. */
    val textScale: Int? = null,
    /** The space between logo and words, in percent of the file's; set by presets only. */
    val gapScale: Int? = null,
    /** No background: the icon sits straight on the wallpaper. */
    val transparent: Boolean? = null,
    /** ARGB of the background when it is not transparent. */
    val background: Int? = null,
    /** ARGB of every word. */
    val textColor: Int? = null,
    /** ARGB of single words, by their position from 0; wins over [textColor]. */
    val wordColors: Map<Int, Int> = emptyMap(),
    /** Draws the shadow the file gives the logo. */
    val shadow: Boolean? = null,
    /** The words' font (a file in the archive or a family name); set by presets only. */
    val font: String? = null,
    /** The words' weight, 100 to 900; set by presets only. */
    val fontWeight: Int? = null,
) {
    companion object {
        const val MIN_SCALE = 50
        const val MAX_SCALE = 200
    }
}
