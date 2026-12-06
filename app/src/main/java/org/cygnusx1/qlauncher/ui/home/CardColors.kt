/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.ui.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.drawable.Animatable
import android.net.Uri
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.DrawableImage
import coil3.Image
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cygnusx1.qlauncher.apps.image.AppImage
import org.cygnusx1.qlauncher.apps.image.AppImages
import org.cygnusx1.qlauncher.apps.image.ImageBytes
import org.cygnusx1.qlauncher.container
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** A card's own colour and the colour steps of its focus glow. */
internal object CardColors {
    /** The largest box the picture is shrunk into before its colours are read. */
    private const val MAX_W = 64
    private const val MAX_H = 36

    /**
     * The size [w] x [h] is shrunk to for reading its colours: unchanged when it already fits
     * 64 x 36, else the largest size inside that box with the same shape, at least 1 x 1.
     */
    fun paletteSize(w: Int, h: Int): Pair<Int, Int> {
        if (w <= MAX_W && h <= MAX_H) return w to h
        val ratio = w.toFloat() / h
        var outW = MAX_W
        var outH = MAX_H
        val fitH = (MAX_W / ratio).toInt()
        if (fitH > MAX_H) outW = (MAX_H * ratio).toInt() else outH = fitH
        return outW.coerceAtLeast(1) to outH.coerceAtLeast(1)
    }

    /**
     * The card's own colour, read the way Projectivy reads it: the picture is decoded to fit the
     * card's pixel size [cardW] x [cardH] (see [FitDecode]), shrunk pixel for pixel to fit
     * 64 x 36, and the colour is its light vibrant tone, else its vibrant tone, else white.
     *
     * The colour can hang on a single pixel, so the bytes and the decode have to be the same
     * ones: when the file behind [model] can be read (a custom icon, an icon pack's icon, an
     * app's banner or icon at this screen density), its bytes are decoded again; otherwise
     * [image], the picture Coil decoded, is scaled as that decode would. An animated picture
     * has no colour of its own to Projectivy, which then uses white; so does this. Null when the
     * picture cannot be read. Runs off the main thread.
     */
    suspend fun read(context: Context, model: Any?, image: Image, cardW: Int, cardH: Int): Color? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = sourceUri(context, model)?.let { uri -> context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
            if (bytes?.let(ImageBytes::isAnimated) == true || (bytes == null && (image as? DrawableImage)?.drawable is Animatable)) {
                return@runCatching Color.White
            }
            val decoded = bytes?.let { decodeToFit(it, cardW, cardH) } ?: scaleToFit(software(image), cardW, cardH)
            val fitted = fitCenter(decoded, cardW, cardH)
            val (w, h) = paletteSize(fitted.width, fitted.height)
            val small = if (w < fitted.width || h < fitted.height) {
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    Canvas(it).drawBitmap(fitted, null, Rect(0, 0, w, h), null)
                }
            } else {
                fitted
            }
            val p = Palette.from(small).resizeBitmapArea(0).generate()
            Color(p.getLightVibrantColor(p.getVibrantColor(-1)) or 0xFF000000.toInt())
        }.getOrNull()
    }

    /**
     * The file behind [model] when QLauncher can read it again: an item's picture as
     * [AppImages.colorSource] finds it, or a file, content or resource URI; not a `.qicon`.
     */
    private fun sourceUri(context: Context, model: Any?): Uri? {
        val uri = when (model) {
            is AppImage -> context.container.apps.images.colorSource(model)
            is String -> Uri.parse(model)
            is Uri -> model
            else -> null
        }
        return uri?.takeIf { it.scheme in OPENABLE }
    }

    private val OPENABLE = setOf("file", "content", "android.resource")

    /** [image] as a bitmap whose pixels can be read. */
    private fun software(image: Image): Bitmap {
        val source = (image as? BitmapImage)?.bitmap ?: image.toBitmap()
        return if (Build.VERSION.SDK_INT >= 26 && source.config == Bitmap.Config.HARDWARE) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            source
        }
    }

    /**
     * How Projectivy's image loader (Glide, fit-centre) decodes a [srcW] x [srcH] picture for a
     * [w] x [h] card: a power-of-two [sampleSize] (every n-th pixel), then a density scale of
     * [targetDensity] / [density] applied while decoding (a smooth scale), or none when equal.
     */
    data class FitDecode(val sampleSize: Int, val targetDensity: Int, val density: Int) {
        val scales: Boolean get() = targetDensity > 0 && density > 0 && targetDensity != density

        /** The decoder's scale as it computes it. */
        val scale: Float get() = if (scales) targetDensity.toFloat() / density else 1f

        /** The size of the decoded picture, given the size after sampling. */
        fun decodedSize(sampledW: Int, sampledH: Int): Pair<Int, Int> =
            if (scales) (sampledW * scale + 0.5f).toInt() to (sampledH * scale + 0.5f).toInt() else sampledW to sampledH
    }

    /** See [FitDecode]; [mime] is the picture's type, which sets how sampling rounds its size. */
    fun fitDecode(srcW: Int, srcH: Int, w: Int, h: Int, mime: String?): FitDecode {
        val exact = minOf(w / srcW.toFloat(), h / srcH.toFloat())
        val outW = round((exact * srcW).toDouble()).coerceAtLeast(1)
        val outH = round((exact * srcH).toDouble()).coerceAtLeast(1)
        val sample = maxOf(1, Integer.highestOneBit(minOf(srcW / outW, srcH / outH)))
        val (sw, sh) = sampledSize(srcW, srcH, sample, mime)
        val adjusted = minOf(w / sw.toFloat(), h / sh.toFloat()).toDouble()
        val density = densityMultiplier(adjusted)
        val target = round(density * adjusted)
        val withError = target / density.toFloat()
        val targetDensity = round(adjusted / withError * target)
        return FitDecode(sample, targetDensity, density)
    }

    /** The size a [sample] power-of-two sample leaves of a [w] x [h] picture of type [mime]. */
    fun sampledSize(w: Int, h: Int, sample: Int, mime: String?): Pair<Int, Int> = when (mime) {
        "image/jpeg" -> {
            val native = minOf(sample, 8)
            var sw = ceil(w / native.toFloat()).toInt()
            var sh = ceil(h / native.toFloat()).toInt()
            val more = sample / 8
            if (more > 0) {
                sw /= more
                sh /= more
            }
            sw to sh
        }
        "image/webp" -> (w / sample.toFloat()).roundToInt() to (h / sample.toFloat()).roundToInt()
        else -> floor(w / sample.toFloat()).toInt() to floor(h / sample.toFloat()).toInt()
    }

    private fun round(v: Double): Int = (v + 0.5).toInt()

    private fun densityMultiplier(scale: Double): Int =
        Math.round(Int.MAX_VALUE * (if (scale <= 1.0) scale else 1 / scale)).toInt()

    /** [bytes] decoded as [fitDecode] says, into a software bitmap; null when they are no picture. */
    fun decodeToFit(bytes: ByteArray, w: Int, h: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || w <= 0 || h <= 0) return null
        val d = fitDecode(bounds.outWidth, bounds.outHeight, w, h, bounds.outMimeType)
        val options = BitmapFactory.Options().apply {
            inSampleSize = d.sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = d.scales
            inDensity = if (d.scales) d.density else 0
            inTargetDensity = if (d.scales) d.targetDensity else 0
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /**
     * [src], an already decoded picture, taken through the same steps as [decodeToFit] would
     * take its file: every n-th pixel (from the middle of each n x n block), then the smooth
     * density scale, each side rounded as the decoder rounds it.
     */
    fun scaleToFit(src: Bitmap, w: Int, h: Int): Bitmap {
        if (w <= 0 || h <= 0) return src
        val d = fitDecode(src.width, src.height, w, h, null)
        val sampled = if (d.sampleSize > 1) sample(src, d.sampleSize) else src
        if (!d.scales) return sampled
        val (outW, outH) = d.decodedSize(sampled.width, sampled.height)
        if (outW <= 0 || outH <= 0) return sampled
        return Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).also {
            Canvas(it).apply { scale(outW / sampled.width.toFloat(), outH / sampled.height.toFloat()) }
                .drawBitmap(sampled, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) })
        }
    }

    /** Every [n]-th pixel of [src] both ways, starting [n] / 2 in, as a decoder samples. */
    private fun sample(src: Bitmap, n: Int): Bitmap {
        val argb = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        val w = (argb.width / n).coerceAtLeast(1)
        val h = (argb.height / n).coerceAtLeast(1)
        val inBuf = ByteBuffer.allocate(argb.byteCount).also { argb.copyPixelsToBuffer(it) }.array()
        val out = ByteArray(w * h * 4)
        val start = n / 2
        for (y in 0 until h) {
            val sy = minOf(start + y * n, argb.height - 1)
            for (x in 0 until w) {
                val sx = minOf(start + x * n, argb.width - 1)
                System.arraycopy(inBuf, sy * argb.rowBytes + sx * 4, out, (y * w + x) * 4, 4)
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(ByteBuffer.wrap(out)) }
    }

    /**
     * [src] scaled, keeping its shape, to fit [w] x [h] with a smooth scale, the image loader's
     * last step; [src] itself when it already fits, as it does after [decodeToFit].
     */
    private fun fitCenter(src: Bitmap, w: Int, h: Int): Bitmap {
        if (w <= 0 || h <= 0 || (src.width == w && src.height == h)) return src
        val scale = minOf(w / src.width.toFloat(), h / src.height.toFloat())
        if ((scale * src.width).roundToInt() == src.width && (scale * src.height).roundToInt() == src.height) return src
        val outW = (scale * src.width).toInt().coerceAtLeast(1)
        val outH = (scale * src.height).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888).also {
            it.setHasAlpha(src.hasAlpha())
            Canvas(it).drawBitmap(src, Matrix().apply { setScale(scale, scale) }, Paint(Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
    }

    /**
     * [from] moved towards [to] by [f], channel by channel on 0..255 ARGB values, in 32 steps:
     * the glow colour of *Fade* and *Shine*.
     */
    fun lerpArgb(from: Color, to: Color, f: Float): Color {
        val step = (f * 32f).roundToInt() / 32f
        val a = from.toArgb()
        val b = to.toArgb()
        fun ch(shift: Int): Int {
            val x = (a ushr shift) and 0xFF
            val y = (b ushr shift) and 0xFF
            return (x + ((y - x) * step).toInt()) and 0xFF
        }
        return Color((ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0))
    }
}
