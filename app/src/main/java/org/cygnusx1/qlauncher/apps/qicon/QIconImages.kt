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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.Log
import android.util.LruCache
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.key.Keyer
import coil3.map.Mapper
import coil3.request.Options
import coil3.size.pxOrElse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.cygnusx1.qlauncher.R
import org.cygnusx1.qlauncher.data.QIconStyle
import org.cygnusx1.qlauncher.fonts.FontCatalog
import org.cygnusx1.qlauncher.fonts.GoogleFontsCss
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * A `.qicon` file drawn with a card's [style] (null: the file's own look), for Coil:
 * `AsyncImage(model = QIconImage(path, style))`. It is drawn at the size the image is laid out
 * at, so its words are sharp on any card. A plain `File` of a `.qicon` maps to this too.
 */
data class QIconImage(val path: String, val style: QIconStyle? = null)

/** A `.qicon` file ready to draw: its description, decoded logo and its font files by name. */
class LoadedQIcon(val spec: QIconSpec, val logo: Bitmap?, val fonts: Map<String, ByteArray>)

/** Draws a [LoadedQIcon] into a bitmap; the placement comes from [QIconLayoutEngine]. */
object QIconRenderer {
    /** [typeface] is the font of the look [style] gives ([QIconLook.font], [QIconLook.weight]). */
    fun render(icon: LoadedQIcon, style: QIconStyle?, typeface: Typeface, width: Int, height: Int): Bitmap {
        val look = icon.spec.resolve(style)
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        val background = look.background
        val bottom = look.bottomColor
        if (!look.transparent && background != null) {
            if (bottom == null) {
                canvas.drawColor(background)
            } else {
                val paint = Paint().apply { shader = LinearGradient(0f, 0f, 0f, height.toFloat(), background, bottom, Shader.TileMode.CLAMP) }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
        }

        val words = icon.spec.text?.words.orEmpty().map { it.text }
        val line = words.joinToString(" ")
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            this.typeface = typeface
            textSize = QIconLayoutEngine.INK_REFERENCE_PX
        }
        val ink = if (look.showText && line.isNotEmpty()) {
            val r = Rect()
            paint.getTextBounds(line, 0, line.length, r)
            TextInk(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
        } else {
            null
        }
        val logo = icon.logo
        val aspect = if (logo != null && logo.height > 0) logo.width.toFloat() / logo.height else 0f
        val p = QIconLayoutEngine.place(look, width, height, aspect, ink)

        if (logo != null && p.hasLogo) {
            val scaled = downscale(logo, p.logoWidth, p.logoHeight)
            val dst = RectF(p.logoLeft, p.logoTop, p.logoLeft + p.logoWidth, p.logoTop + p.logoHeight)
            look.shadow?.let { drawShadow(canvas, scaled, dst, it, height * p.logoHeight / (look.logoSize * height).coerceAtLeast(1f)) }
            canvas.drawBitmap(scaled, null, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            if (scaled !== logo) scaled.recycle()
        }
        if (p.fontPx > 0f) {
            paint.textSize = p.fontPx
            var start = 0
            words.forEachIndexed { i, word ->
                // Each word from the place it has in the whole line, so kerning across words is kept.
                val x = p.textX + paint.measureText(line, 0, start)
                paint.color = look.wordColors.getOrElse(i) { -0x1 }
                canvas.drawText(word, x, p.baseline, paint)
                start += word.length + 1
            }
        }
        return bitmap
    }

    /**
     * The logo's shadow: its outline at the size it is drawn, blurred and tinted, under [dst].
     * [cardHeight] is the height the shadow's sizes are fractions of (shrunk with the logo
     * when the group is shrunk to fit).
     */
    private fun drawShadow(canvas: Canvas, logo: Bitmap, dst: RectF, shadow: QIconShadow, cardHeight: Float) {
        val blur = shadow.blur * cardHeight
        val w = dst.width().toInt().coerceAtLeast(1)
        val h = dst.height().toInt().coerceAtLeast(1)
        val sized = if (logo.width == w && logo.height == h) logo else logo.scale(w, h)
        val offset = IntArray(2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { if (blur >= 0.5f) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL) }
        val mask = sized.extractAlpha(paint, offset)
        canvas.drawBitmap(mask, dst.left + offset[0], dst.top + offset[1] + shadow.dy * cardHeight, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = shadow.color })
        mask.recycle()
        if (sized !== logo) sized.recycle()
    }

    /**
     * Halves [src] until it is at most twice the size it is drawn at: one bilinear step from far
     * larger skips pixels and leaves the logo grainy.
     */
    private fun downscale(src: Bitmap, w: Float, h: Float): Bitmap {
        var b = src
        while (b.width / 2 >= w * 2 && b.height / 2 >= h * 2) {
            val next = b.scale(b.width / 2, b.height / 2)
            if (b !== src) b.recycle()
            b = next
        }
        return b
    }
}

/**
 * The text font of a `.qicon`: a font file in the archive, a system family, a Google font
 * (downloaded once into the cache *Font* uses), or QLauncher's own DM Sans.
 */
class QIconFonts(private val context: Context, private val http: () -> OkHttpClient) {
    private val css by lazy { GoogleFontsCss(http(), File(context.filesDir, "fonts")) }
    private val dir = File(context.cacheDir, "qicon_fonts")
    private val embedded = ConcurrentHashMap<String, Typeface>()

    private val named = ConcurrentHashMap<String, Typeface>()

    /** The font [name] at [weight]: one of [files] (an archive's font files), a family, or DM Sans. */
    suspend fun typeface(files: Map<String, ByteArray>, name: String?, weight: Int): Typeface {
        if (name != null) files[name]?.let { bytes -> return embedded(bytes, name) ?: default(weight) }
        if (name == null || FontCatalog.isDefault(name)) return default(weight)
        val key = "${name.trim().lowercase()}@$weight"
        named[key]?.let { return it }
        FontCatalog.systemFamily(name)?.let { return weighted(Typeface.create(it, Typeface.NORMAL), weight).also { tf -> named[key] = tf } }
        val fetched = runCatching { css.fetch(name, weight, false) }.getOrNull()
        val google = fetched?.let { f -> runCatching { Typeface.createFromFile(f.file) }.getOrNull()?.let { if (f.weight == weight) it else weighted(it, weight) } }
        // A font that could not be fetched is asked for again next time (the network may be back).
        return google?.also { named[key] = it } ?: default(weight)
    }

    private fun embedded(bytes: ByteArray, name: String): Typeface? {
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        embedded[hash]?.let { return it }
        return runCatching {
            dir.mkdirs()
            val ext = name.substringAfterLast('.', "ttf").lowercase()
            val file = File(dir, "$hash.$ext")
            if (!file.isFile || file.length() != bytes.size.toLong()) {
                val tmp = File(dir, "$hash.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) error("Cannot store the font")
            }
            Typeface.createFromFile(file)
        }.onFailure { Log.w(TAG, "Unusable font $name", it) }.getOrNull()?.also { embedded[hash] = it }
    }

    private fun default(weight: Int): Typeface {
        val base = runCatching { ResourcesCompat.getFont(context, R.font.dm_sans) }.getOrNull() ?: Typeface.DEFAULT
        return weighted(base, weight)
    }

    private fun weighted(base: Typeface, weight: Int): Typeface = when {
        weight == 400 -> base
        Build.VERSION.SDK_INT >= 28 -> Typeface.create(base, weight, false)
        weight >= 600 -> Typeface.create(base, Typeface.BOLD)
        else -> base
    }

    private companion object {
        const val TAG = "QLQIcon"
    }
}

/** Loads `.qicon` files for Coil; registered into the app's image loader. */
class QIconImages(private val fonts: QIconFonts) {
    /** Decoded files, by path and version: the same icon at several sizes is read once. */
    private val loaded = object : LruCache<String, LoadedQIcon>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: LoadedQIcon): Int = (value.logo?.byteCount ?: 0) + value.fonts.values.sumOf { it.size } + 1024
    }

    fun register(builder: ComponentRegistry.Builder) {
        builder.add(QIconFileMapper(), File::class)
        builder.add(QIconKeyer(), QIconImage::class)
        builder.add(QIconFetcherFactory(), QIconImage::class)
    }

    /** Reads, decodes and resolves the font of [file]. Blocking I/O; throws [QIconFormatException]. */
    suspend fun load(file: File): LoadedQIcon {
        val key = "${file.path}@${file.lastModified()}:${file.length()}"
        loaded.get(key)?.let { return it }
        val pkg = QIconArchive.read(file)
        val logo = pkg.logo?.let { bytes -> decodeLogo(bytes) ?: throw QIconFormatException("${pkg.spec.logo?.src} is not a picture") }
        return LoadedQIcon(pkg.spec, logo, pkg.fonts).also { loaded.put(key, it) }
    }

    /** Draws [icon] with [style] at [width] x [height], resolving the font the look uses. */
    suspend fun draw(icon: LoadedQIcon, style: QIconStyle?, width: Int, height: Int): Bitmap {
        val look = icon.spec.resolve(style)
        val typeface = fonts.typeface(icon.fonts, look.font, look.weight)
        return QIconRenderer.render(icon, style, typeface, width, height)
    }

    /** The logo at most [MAX_LOGO_SIDE] pixels on its longer side: no card needs more. */
    private fun decodeLogo(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_LOGO_SIDE) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private class QIconFileMapper : Mapper<File, QIconImage> {
        override fun map(data: File, options: Options): QIconImage? =
            if (QIconArchive.isQIconName(data.name)) QIconImage(data.path) else null
    }

    private class QIconKeyer : Keyer<QIconImage> {
        override fun key(data: QIconImage, options: Options): String {
            val f = File(data.path)
            return "qicon:${data.path}@${f.lastModified()}:${f.length()}#${data.style}#${options.size}"
        }
    }

    private inner class QIconFetcher(private val data: QIconImage, private val options: Options) : Fetcher {
        override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
            val icon = try {
                load(File(data.path))
            } catch (e: QIconFormatException) {
                Log.w(TAG, "Cannot show ${File(data.path).name}: ${e.message}")
                throw e
            }
            val (w, h) = size(options)
            ImageFetchResult(draw(icon, data.style, w, h).asImage(), isSampled = false, dataSource = DataSource.DISK)
        }
    }

    private inner class QIconFetcherFactory : Fetcher.Factory<QIconImage> {
        override fun create(data: QIconImage, options: Options, imageLoader: ImageLoader): Fetcher = QIconFetcher(data, options)
    }

    companion object {
        private const val TAG = "QLQIcon"
        private const val DEFAULT_WIDTH = 640
        private const val DEFAULT_HEIGHT = 360
        private const val MAX_SIDE = 1920
        private const val MAX_LOGO_SIDE = 1024
        private const val CACHE_BYTES = 24 * 1024 * 1024

        /**
         * The size to draw at: the size the image is laid out at, 16:9 for a side that is not
         * known, at most [MAX_SIDE] pixels on the longer side.
         */
        fun size(options: Options): Pair<Int, Int> {
            val w = options.size.width.pxOrElse { -1 }
            val h = options.size.height.pxOrElse { -1 }
            var (width, height) = when {
                w > 0 && h > 0 -> w to h
                w > 0 -> w to w * 9 / 16
                h > 0 -> h * 16 / 9 to h
                else -> DEFAULT_WIDTH to DEFAULT_HEIGHT
            }
            val longest = maxOf(width, height)
            if (longest > MAX_SIDE) {
                width = width * MAX_SIDE / longest
                height = height * MAX_SIDE / longest
            }
            return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        }
    }
}
