/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.qicon

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.cygnusx1.qlauncher.apps.iconpack.IconMatcher
import org.cygnusx1.qlauncher.apps.iconpack.IconSetIcon
import java.io.File
import java.io.IOException

/**
 * *Change icon › Built-in icons*: the `.qicon` icons QLauncher ships in its assets (`qicons/`,
 * from the repository's `examples/qicon`). They are copied out once per process, since a
 * `.qicon` is read as a file; putting one on a card copies it again, like an icon set's.
 */
class BundledQIcons(private val context: Context) {
    private val dir = File(context.cacheDir, DIR)
    private val lock = Mutex()
    @Volatile private var copied: List<IconSetIcon>? = null

    /** The asset names, read once: whether the entry is offered at all. */
    val available: Boolean by lazy {
        runCatching { context.assets.list(DIR).orEmpty().any(QIconArchive::isQIconName) }.getOrDefault(false)
    }

    /** The built-in icons, those whose name fits [title] first. */
    suspend fun iconsFor(title: String): List<IconSetIcon> {
        val all = icons()
        return withContext(Dispatchers.Default) { IconMatcher.rank(title, all) { it.name } }
    }

    private suspend fun icons(): List<IconSetIcon> = withContext(Dispatchers.IO) {
        lock.withLock {
            copied ?: copyOut().also { copied = it }
        }
    }

    private fun copyOut(): List<IconSetIcon> {
        val names = runCatching { context.assets.list(DIR).orEmpty().filter(QIconArchive::isQIconName) }.getOrDefault(emptyList())
        dir.mkdirs()
        return names.mapNotNull { name ->
            val out = File(dir, name)
            try {
                // Copied over the last process's: an app update may have changed it.
                val tmp = File(dir, "$name.tmp")
                context.assets.open("$DIR/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (!tmp.renameTo(out)) throw IOException("Cannot store $name")
                IconSetIcon(name.substringBeforeLast('.'), out)
            } catch (e: IOException) {
                Log.w(TAG, "Cannot copy the built-in icon $name", e)
                null
            }
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    private companion object {
        const val TAG = "QLQIcon"
        const val DIR = "qicons"
    }
}
