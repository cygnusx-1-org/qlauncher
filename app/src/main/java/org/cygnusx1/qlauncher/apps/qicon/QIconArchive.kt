/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.qicon

import android.util.Log
import android.util.Xml
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/** A `.qicon` file read whole: its description, the logo's bytes and its font files' bytes by name. */
class QIconPackage(val spec: QIconSpec, val logo: ByteArray?, val fonts: Map<String, ByteArray>)

/**
 * `.qicon` files: a zip archive with `icon.xml` at its top, the logo picture it names and,
 * optionally, the font files it (or its presets) name. Kept small: a file over the limits is refused.
 */
object QIconArchive {
    private const val TAG = "QLQIcon"
    private const val MAX_XML = 256L * 1024
    private const val MAX_LOGO = 8L * 1024 * 1024
    private const val MAX_FONT = 8L * 1024 * 1024
    private const val MAX_FONTS = 4
    private val FONT_FILE = Regex(""".*\.(ttf|otf)$""", RegexOption.IGNORE_CASE)

    /** Whether [name] is a `.qicon` file name. */
    fun isQIconName(name: String): Boolean = name.lowercase(Locale.ROOT).endsWith(".${QIconFormat.EXTENSION}")

    /** True when the text font names a file inside the archive rather than a font family. */
    fun isFontFile(font: String?): Boolean = font != null && FONT_FILE.matches(font)

    /** Reads only `icon.xml`. */
    fun readSpec(file: File): QIconSpec = open(file) { zip -> spec(zip) }

    /** Reads `icon.xml` and the files it names. */
    fun read(file: File): QIconPackage = open(file) { zip ->
        val spec = spec(zip)
        val logo = spec.logo?.let { bytes(zip, it.src, MAX_LOGO) }
        val fontNames = (listOf(spec.text?.font) + spec.presets.map { it.style.font }).filterNotNull().filter(::isFontFile).distinct()
        if (fontNames.size > MAX_FONTS) throw QIconFormatException("More than $MAX_FONTS font files")
        QIconPackage(spec, logo, fontNames.associateWith { bytes(zip, it, MAX_FONT) })
    }

    private inline fun <T> open(file: File, block: (ZipFile) -> T): T = try {
        ZipFile(file).use(block)
    } catch (e: IOException) {
        throw QIconFormatException("Not a readable .qicon archive: ${e.message}")
    }

    private fun spec(zip: ZipFile): QIconSpec {
        val xml = bytes(zip, QIconFormat.ICON_XML, MAX_XML)
        return try {
            val parser = Xml.newPullParser()
            parser.setInput(xml.inputStream(), null)
            QIconFormat.parse(parser)
        } catch (e: XmlPullParserException) {
            throw QIconFormatException("icon.xml: ${e.message}")
        }
    }

    private fun bytes(zip: ZipFile, name: String, limit: Long): ByteArray {
        val entry = zip.getEntry(name)?.takeIf { !it.isDirectory } ?: throw QIconFormatException("$name is missing")
        if (entry.size > limit) throw QIconFormatException("$name is larger than ${limit / 1024} KB")
        return zip.getInputStream(entry).use { readLimited(it, limit, name) }
    }

    /** Reads at most [limit] bytes: the size an entry declares is not trusted. */
    private fun readLimited(input: InputStream, limit: Long, name: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw QIconFormatException("$name is larger than ${limit / 1024} KB")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    // --- Cached descriptions, for building the home rows without reading the archive each time ---

    private val specs = ConcurrentHashMap<String, Pair<String, QIconSpec?>>()

    /** The description of [file], cached until the file changes; null when it cannot be read. */
    fun cachedSpec(file: File): QIconSpec? {
        val stamp = "${file.lastModified()}:${file.length()}"
        specs[file.path]?.let { (s, spec) -> if (s == stamp) return spec }
        val spec = try {
            readSpec(file)
        } catch (e: QIconFormatException) {
            Log.w(TAG, "Cannot read ${file.name}: ${e.message}")
            null
        }
        if (specs.size > 256) specs.clear()
        specs[file.path] = stamp to spec
        return spec
    }
}

/** `.qicon` icons put on cards (`ItemOverride.iconUri`). */
object QIconFiles {
    /** The file of [uri] when it is a `file:` URI of a `.qicon` file, else null. */
    fun fileOf(uri: String?): File? {
        if (uri == null || !uri.startsWith("file:")) return null
        val path = runCatching { java.net.URI(uri).path }.getOrNull() ?: return null
        return File(path).takeIf { QIconArchive.isQIconName(it.name) }
    }

    fun isQIcon(uri: String?): Boolean = fileOf(uri) != null
}
