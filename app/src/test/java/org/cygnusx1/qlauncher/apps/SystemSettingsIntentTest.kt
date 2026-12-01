/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Runs on Robolectric for a package manager to register settings handlers in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SystemSettingsIntentTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val pm: PackageManager = app.packageManager

    @Test
    fun fireOsStartsItsOwnSettingsScreenByName() {
        registerFireOs()

        val intent = SystemSettingsIntent.build(pm)

        assertEquals(FIRE_MAIN_SETTINGS, intent.component)
        assertEquals(SystemSettingsIntent.FIRE_OS_ACTION, intent.action)
        assertTrue(intent.hasCategory(SystemSettingsIntent.FIRE_OS_CATEGORY))
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun otherDevicesKeepTheSystemSettingsHandler() {
        register(TV_SETTINGS, system = true, settingsFilter())
        register(ComponentName("com.launcher.manager", "com.launcher.manager.Settings"), system = false, settingsFilter())

        val intent = SystemSettingsIntent.build(pm)

        assertEquals(TV_SETTINGS, intent.component)
        assertEquals(Settings.ACTION_SETTINGS, intent.action)
    }

    @Test
    fun aThirdPartyMainSettingsHandlerIsIgnored() {
        register(TV_SETTINGS, system = true, settingsFilter())
        register(ComponentName("com.fake.settings", "com.fake.settings.Main"), system = false, fireOsFilter())

        assertEquals(TV_SETTINGS, SystemSettingsIntent.build(pm).component)
    }

    @Test
    fun withNoHandlerTheGenericIntentIsTried() {
        val intent = SystemSettingsIntent.build(pm)

        assertNull(intent.component)
        assertEquals(Settings.ACTION_SETTINGS, intent.action)
    }

    /** The Fire TV Stick's handlers: two that answer the generic intent and its own Settings screen. */
    private fun registerFireOs() {
        register(ComponentName(FIRE_OS_SETTINGS, "$FIRE_OS_SETTINGS.compliance.CTSDummySettingsHandler"), system = true, settingsFilter())
        register(ComponentName(FIRE_LAUNCHER, "$FIRE_LAUNCHER.ui.SettingsActivity"), system = true, IntentFilter(Settings.ACTION_SETTINGS))
        register(FIRE_MAIN_SETTINGS, system = true, fireOsFilter())
    }

    private fun settingsFilter() = IntentFilter(Settings.ACTION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) }

    /** As on Fire OS 8: no DEFAULT category. */
    private fun fireOsFilter() = IntentFilter(SystemSettingsIntent.FIRE_OS_ACTION).apply {
        addCategory(SystemSettingsIntent.FIRE_OS_CATEGORY)
    }

    private fun register(component: ComponentName, system: Boolean, filter: IntentFilter) {
        val shadow = shadowOf(pm)
        val appInfo = ApplicationInfo().apply {
            packageName = component.packageName
            flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0
        }
        if (runCatching { pm.getPackageInfo(component.packageName, 0) }.isFailure) {
            shadow.installPackage(PackageInfo().apply {
                packageName = component.packageName
                applicationInfo = appInfo
            })
        }
        shadow.addOrUpdateActivity(ActivityInfo().apply {
            packageName = component.packageName
            name = component.className
            applicationInfo = appInfo
            exported = true
        })
        shadow.addIntentFilterForActivity(component, filter)
    }

    private companion object {
        const val FIRE_OS_SETTINGS = "com.amazon.tv.settings.v2"
        const val FIRE_LAUNCHER = "com.amazon.tv.launcher"
        val FIRE_MAIN_SETTINGS = ComponentName(FIRE_LAUNCHER, "$FIRE_LAUNCHER.ui.MainSettingsActivity")
        val TV_SETTINGS = ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")
    }
}
