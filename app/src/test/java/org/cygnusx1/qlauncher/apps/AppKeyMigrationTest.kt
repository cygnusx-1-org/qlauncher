/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps

import org.cygnusx1.qlauncher.data.Category
import org.cygnusx1.qlauncher.data.CategoryIds
import org.cygnusx1.qlauncher.data.CategoryList
import org.cygnusx1.qlauncher.data.CategoryType
import org.cygnusx1.qlauncher.data.ItemOverride
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppKeyMigrationTest {
    private val default = "app:tv.nuvio/tv.nuvio.IconOriginal"
    private val copper = "app:tv.nuvio/tv.nuvio.IconCopper"
    private val other = "app:tv.other/tv.other.Main"

    @Test
    fun aVanishedKeyMovesToItsPackagesOneCurrentKey() {
        assertEquals(mapOf(default to copper), AppKeyMigration.renames(listOf(default, other), setOf(copper, other)))
    }

    @Test
    fun aPackageWithNoOrSeveralCurrentKeysIsLeftAlone() {
        assertEquals(emptyMap<String, String>(), AppKeyMigration.renames(listOf(default), setOf(other)))
        val second = "app:tv.nuvio/tv.nuvio.Second"
        assertEquals(emptyMap<String, String>(), AppKeyMigration.renames(listOf(default), setOf(copper, second)))
    }

    @Test
    fun keysThatAreNotAppsAreLeftAlone() {
        val keys = listOf("shortcut:tv.nuvio/x", "input:hdmi1", "action:all_apps", "folder:23")
        assertEquals(emptyMap<String, String>(), AppKeyMigration.renames(keys, setOf(copper)))
    }

    @Test
    fun aMovedKeyKeepsItsPlaceInEveryCategoryList() {
        val list = CategoryList(
            categories = listOf(
                Category(CategoryIds.FAVORITES, CategoryType.MANUAL, items = listOf(other, default)),
                Category(CategoryIds.TV_APPS, CategoryType.TV_APPS, items = listOf(default, other)),
                Category(CategoryIds.GAMES, CategoryType.MANUAL, hiddenItems = listOf(default)),
            ),
        )
        val out = AppKeyMigration.migrate(list, setOf(copper, other))
        assertEquals(listOf(other, copper), out.categories[0].items)
        assertEquals(listOf(copper, other), out.categories[1].items)
        assertEquals(listOf(copper), out.categories[2].hiddenItems)
    }

    @Test
    fun aListThatAlreadyHasTheNewKeyKeepsTheOldOneUnused() {
        assertEquals(listOf(default, copper), AppKeyMigration.renameIn(listOf(default, copper), mapOf(default to copper)))
    }

    @Test
    fun nothingToMoveReturnsTheSameObjects() {
        val list = CategoryList(categories = listOf(Category(CategoryIds.FAVORITES, items = listOf(other))))
        assertSame(list, AppKeyMigration.migrate(list, setOf(other)))
        val overrides = mapOf(other to ItemOverride(title = "Other"))
        assertSame(overrides, AppKeyMigration.migrate(overrides, setOf(other)))
    }

    @Test
    fun anOverrideMovesUnlessTheNewKeyHasItsOwn() {
        val mine = ItemOverride(title = "Mine", parentalLocked = true, launchCount = 7)
        assertEquals(mapOf(copper to mine), AppKeyMigration.migrate(mapOf(default to mine), setOf(copper)))

        val theirs = ItemOverride(launchCount = 1)
        val both = mapOf(default to mine, copper to theirs)
        assertSame(both, AppKeyMigration.migrate(both, setOf(copper)))
    }

    @Test
    fun switchingBackMovesEverythingBack() {
        val mine = ItemOverride(title = "Mine")
        val there = AppKeyMigration.migrate(mapOf(default to mine), setOf(copper))
        assertEquals(mapOf(default to mine), AppKeyMigration.migrate(there, setOf(default)))
    }

    @Test
    fun autostartFollowsTheApp() {
        assertEquals("tv.nuvio/tv.nuvio.IconCopper", AppKeyMigration.migrateAutostart("tv.nuvio/tv.nuvio.IconOriginal", setOf(copper)))
        assertNull(AppKeyMigration.migrateAutostart("tv.nuvio/tv.nuvio.IconCopper", setOf(copper)))
        assertNull(AppKeyMigration.migrateAutostart("", setOf(copper)))
        assertNull(AppKeyMigration.migrateAutostart(AppKeys.AUTOSTART_SCREENSAVER, setOf(copper)))
        assertNull(AppKeyMigration.migrateAutostart("input:hdmi1", setOf(copper)))
    }
}
