/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps

import org.cygnusx1.qlauncher.data.CategoryList
import org.cygnusx1.qlauncher.data.CategoryStore
import org.cygnusx1.qlauncher.data.ItemKeys
import org.cygnusx1.qlauncher.data.ItemOverride
import org.cygnusx1.qlauncher.data.ItemOverrideStore
import org.cygnusx1.qlauncher.settings.Keys
import org.cygnusx1.qlauncher.settings.SettingsRepository

/**
 * Keeps what is stored under an app key with the app when its launcher activity changes. An app
 * key names the activity (`app:<package>/<class>`), and an app that offers a choice of icons
 * enables another `<activity-alias>` for each one, so picking an icon gives the app a new key.
 *
 * A stored app key that no longer exists is moved to the key its package has now, when the
 * package has exactly one. A package with none (uninstalled, being updated) or several is left
 * alone. Nothing is overwritten: when the new key already has its own entry, the old one stays
 * where it is, unused, as it would without this.
 *
 * Everything here is pure.
 */
object AppKeyMigration {
    /** The moves for [stored]: each app key not in [current], to its package's one current key. */
    fun renames(stored: Iterable<String>, current: Set<String>): Map<String, String> {
        val byPackage by lazy(LazyThreadSafetyMode.NONE) { current.groupBy { ItemKeys.parseApp(it)?.first } }
        val out = LinkedHashMap<String, String>()
        for (key in stored) {
            if (key in current || key in out) continue
            val pkg = ItemKeys.parseApp(key)?.first ?: continue
            out[key] = byPackage[pkg]?.singleOrNull() ?: continue
        }
        return out
    }

    /** [keys] with each moved key replaced in place, unless its new key is already in the list. */
    fun renameIn(keys: List<String>, renames: Map<String, String>): List<String> {
        if (renames.isEmpty() || keys.none { it in renames }) return keys
        val present = keys.toHashSet()
        return keys.map { key ->
            val target = renames[key]
            if (target != null && present.add(target)) target else key
        }
    }

    /** Every app key in [list]'s category items and hidden items. */
    fun appKeys(list: CategoryList): Sequence<String> =
        list.categories.asSequence().flatMap { it.items.asSequence() + it.hiddenItems.asSequence() }.filter(ItemKeys::isApp)

    fun migrate(list: CategoryList, current: Set<String>): CategoryList {
        val renames = renames(appKeys(list).asIterable(), current)
        if (renames.isEmpty()) return list
        return list.copy(
            categories = list.categories.map { c ->
                c.copy(items = renameIn(c.items, renames), hiddenItems = renameIn(c.hiddenItems, renames))
            },
        )
    }

    fun migrate(overrides: Map<String, ItemOverride>, current: Set<String>): Map<String, ItemOverride> {
        val renames = renames(overrides.keys.filter(ItemKeys::isApp), current)
        if (renames.isEmpty()) return overrides
        val moves = renames.filter { (_, to) -> to !in overrides }
        if (moves.isEmpty()) return overrides
        val out = LinkedHashMap(overrides)
        for ((from, to) in moves) {
            if (to in out) continue
            out[to] = out.remove(from) ?: continue
        }
        return out
    }

    /** The *Autostart on boot* value ([AppKeys.autostartValue]) after the move, or null when unchanged. */
    fun migrateAutostart(value: String, current: Set<String>): String? {
        val key = AppKeys.itemKeyOfAutostart(value)?.takeIf(ItemKeys::isApp) ?: return null
        val target = renames(listOf(key), current)[key] ?: return null
        return AppKeys.autostartValue(target)
    }
}

/** Applies [AppKeyMigration] to the stores that hold app keys. */
class AppKeyMigrator(
    private val categories: CategoryStore,
    private val overrides: ItemOverrideStore,
    private val settings: SettingsRepository,
) {
    /** Call with every current app key after a scan. Writes only what changes. */
    suspend fun migrate(current: Set<String>) {
        if (categories.state.value.let { AppKeyMigration.migrate(it, current) != it }) {
            categories.edit { AppKeyMigration.migrate(it, current) }
        }
        if (overrides.overrides.value.let { AppKeyMigration.migrate(it, current) != it }) {
            overrides.edit { AppKeyMigration.migrate(it, current) }
        }
        AppKeyMigration.migrateAutostart(settings.current[Keys.Power.autostartSource], current)
            ?.let { settings.set(Keys.Power.autostartSource, it) }
    }
}
