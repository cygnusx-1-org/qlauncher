/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.wallpaper

import org.cygnusx1.qlauncher.settings.WallpaperProviders

/**
 * *Shuffle*, one switch per wallpaper source, stored in `Keys.Wallpaper.shuffled` as the ids of
 * the sources that have it on, separated by commas. Its default holds Reddit alone.
 */
object ShuffledSources {
    /** Sources that give one wallpaper at a time, or shuffle on their own: no *Shuffle* there. */
    private val NOT_OFFERED = setOf(
        WallpaperProviders.NONE,
        WallpaperProviders.DEFAULT,
        WallpaperProviders.DYNAMIC_COLORS,
        WallpaperProviders.MEDIA_FILE,
        WallpaperProviders.FOCUSED_PROGRAM,
        WallpaperProviders.RANDOM_PROGRAM,
        WallpaperProviders.NOW_PLAYING,
    )

    /** True when [providerId] has a list that *Shuffle* can reorder. */
    fun offered(providerId: String): Boolean = providerId.isNotBlank() && providerId !in NOT_OFFERED

    /** True when [providerId] takes its wallpapers in a random order, given the [stored] value. */
    fun isOn(stored: String, providerId: String): Boolean = offered(providerId) && providerId in ids(stored)

    /** [stored] with [providerId] switched [on] or off; the other sources are kept as they are. */
    fun with(stored: String, providerId: String, on: Boolean): String {
        val ids = ids(stored)
        return (if (on) ids + providerId else ids - providerId).joinToString(",")
    }

    private fun ids(stored: String): Set<String> =
        stored.split(',').map { it.trim() }.filterTo(LinkedHashSet()) { it.isNotEmpty() }
}
