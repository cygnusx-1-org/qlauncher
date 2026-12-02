/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.system

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs on Robolectric for real [ComponentName]s. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StockHomesTest {

    @Test
    fun shieldHomesPickTvLauncherAndSkipFallbackAndThirdParty() {
        // shield1's HOME activities, as `cmd package query-activities` lists them.
        val homes = StockHomes.from(
            listOf(
                home("com.google.android.tvlauncher", ".MainActivity", priority = 2, system = true),
                home("com.klevico.monet", ".HomeActivity", priority = 0, system = false),
                home("com.spocky.projengmenu", ".ui.home.MainActivity", priority = 0, system = false),
                home(OWN, ".MainActivity", priority = 0, system = false),
                home("com.android.tv.settings", ".system.FallbackHome", priority = -1000, system = true),
            ),
            OWN,
        )
        assertEquals("com.google.android.tvlauncher", homes.launcher)
        assertEquals(
            setOf(
                ComponentName("com.google.android.tvlauncher", "com.google.android.tvlauncher.MainActivity"),
                ComponentName("com.android.tv.settings", "com.android.tv.settings.system.FallbackHome"),
            ),
            homes.activities,
        )
    }

    @Test
    fun googleTvLauncherOutranksSetupRecovery() {
        // The Onn's HOME activities: the setup wizard's recovery screen is a system HOME too.
        val homes = StockHomes.from(
            listOf(
                home("com.google.android.tungsten.setupwraith", ".RecoveryActivity", priority = 1, system = true),
                home("com.google.android.apps.tv.launcherx", ".home.HomeActivity", priority = 2, system = true),
                home(OWN, ".MainActivity", priority = 0, system = false),
                home("com.android.tv.settings", ".system.FallbackHome", priority = -1000, system = true),
            ),
            OWN,
        )
        assertEquals("com.google.android.apps.tv.launcherx", homes.launcher)
    }

    @Test
    fun onlyAFallbackHomeLeavesNoLauncher() {
        val homes = StockHomes.from(
            listOf(home("com.android.tv.settings", ".system.FallbackHome", priority = -1000, system = true)),
            OWN,
        )
        assertNull(homes.launcher)
        assertEquals(1, homes.activities.size)
    }

    @Test
    fun ownHomeNeverCountsEvenAsASystemApp() {
        val homes = StockHomes.from(listOf(home(OWN, ".MainActivity", priority = 5, system = true)), OWN)
        assertNull(homes.launcher)
        assertEquals(emptySet<ComponentName>(), homes.activities)
    }

    private fun home(pkg: String, cls: String, priority: Int, system: Boolean) = ResolveInfo().apply {
        this.priority = priority
        activityInfo = ActivityInfo().apply {
            packageName = pkg
            name = pkg + cls
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
            }
        }
    }

    private companion object {
        const val OWN = "org.cygnusx1.qlauncher"
    }
}
