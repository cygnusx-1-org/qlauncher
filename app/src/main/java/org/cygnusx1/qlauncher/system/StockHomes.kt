/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.system

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo

/**
 * The HOME activities that *Override current launcher* replaces. They are found by resolving
 * the HOME intent, never by name: every system app's HOME activity except QLauncher's.
 * Third-party HOME apps (other launchers, launcher pickers) are left alone so the user can still
 * open them.
 *
 * [launcher] is the package of the stock launcher itself, which the system shows whenever
 * QLauncher is gone: the stock HOME with the highest priority. Fallback homes such as TV
 * Settings' `FallbackHome` have a negative priority and never count.
 */
internal class StockHomes(val activities: Set<ComponentName>, val launcher: String?) {
    companion object {
        val NONE = StockHomes(emptySet(), null)

        fun from(homes: List<ResolveInfo>, ownPackage: String): StockHomes {
            val stock = homes.filter {
                val a = it.activityInfo
                a != null && a.packageName != ownPackage && a.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
            }
            return StockHomes(
                activities = stock.mapTo(HashSet()) { ComponentName(it.activityInfo.packageName, it.activityInfo.name) },
                launcher = stock.filter { it.priority >= 0 }.maxByOrNull { it.priority }?.activityInfo?.packageName,
            )
        }
    }
}
