/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.wallpaper

import org.cygnusx1.qlauncher.settings.Keys
import org.cygnusx1.qlauncher.settings.WallpaperProviders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffledSourcesTest {
    private val default = Keys.Wallpaper.shuffled.default

    @Test
    fun onlyRedditShufflesByDefault() {
        assertTrue(ShuffledSources.isOn(default, WallpaperProviders.REDDIT))
        assertFalse(ShuffledSources.isOn(default, WallpaperProviders.FOLDER))
        assertFalse(ShuffledSources.isOn(default, WallpaperProviders.THEME))
        assertFalse(ShuffledSources.isOn(default, WallpaperProviders.WIKIMEDIA))
        assertFalse(ShuffledSources.isOn(default, WallpaperProviders.NASA_APOD))
        assertFalse(ShuffledSources.isOn(default, "9d0c5a52-plugin"))
    }

    @Test
    fun switchingOneSourceKeepsTheOthers() {
        val withFolder = ShuffledSources.with(default, WallpaperProviders.FOLDER, true)
        assertTrue(ShuffledSources.isOn(withFolder, WallpaperProviders.FOLDER))
        assertTrue(ShuffledSources.isOn(withFolder, WallpaperProviders.REDDIT))
        assertEquals(withFolder, ShuffledSources.with(withFolder, WallpaperProviders.FOLDER, true))
        val folderOnly = ShuffledSources.with(withFolder, WallpaperProviders.REDDIT, false)
        assertFalse(ShuffledSources.isOn(folderOnly, WallpaperProviders.REDDIT))
        assertEquals(WallpaperProviders.FOLDER, folderOnly)
        assertEquals("", ShuffledSources.with(folderOnly, WallpaperProviders.FOLDER, false))
    }

    @Test
    fun sourcesWithNothingToShuffleAreNeverShuffled() {
        val single = listOf(
            WallpaperProviders.NONE,
            WallpaperProviders.DEFAULT,
            WallpaperProviders.DYNAMIC_COLORS,
            WallpaperProviders.MEDIA_FILE,
            WallpaperProviders.FOCUSED_PROGRAM,
            WallpaperProviders.RANDOM_PROGRAM,
            WallpaperProviders.NOW_PLAYING,
        )
        val stored = single.joinToString(",")
        for (id in single) {
            assertFalse(id, ShuffledSources.offered(id))
            assertFalse(id, ShuffledSources.isOn(stored, id))
        }
        assertFalse(ShuffledSources.offered(""))
        assertTrue(ShuffledSources.offered(WallpaperProviders.FOLDER))
    }

    @Test
    fun blankEntriesAndSpacesAreIgnored() {
        val stored = " , ${WallpaperProviders.FOLDER} ,,"
        assertTrue(ShuffledSources.isOn(stored, WallpaperProviders.FOLDER))
        assertEquals(WallpaperProviders.FOLDER, ShuffledSources.with(stored, WallpaperProviders.REDDIT, false))
    }
}
