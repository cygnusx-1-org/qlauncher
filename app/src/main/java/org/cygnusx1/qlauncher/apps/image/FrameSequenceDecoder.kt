/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.graphics.withTranslation
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.gif.repeatCount
import coil3.request.Options
import com.github.penfeizhou.animation.FrameAnimationDrawable
import com.github.penfeizhou.animation.apng.APNGDrawable
import com.github.penfeizhou.animation.loader.ByteBufferLoader
import com.github.penfeizhou.animation.webp.WebPDrawable
import kotlinx.coroutines.runInterruptible
import okio.BufferedSource
import okio.ByteString.Companion.decodeHex
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Plays the animated pictures Android's own decoder gets wrong, with APNG4Android's frame
 * decoders: an APNG on every version, since Android shows only its still image, and an animated
 * WebP below Android 10. Android 9 draws every frame after the first with a hard, saturated halo
 * wherever the frame is partly transparent (a glow pack's glow), and Android 7 and 8 do not
 * animate WebP at all. The same frames decoded one at a time come out right, which is what this
 * decoder does. Card pictures come here through Coil; wallpapers call [play] themselves.
 */
class FrameSequenceDecoder(
    private val source: ImageSource,
    private val options: Options,
    private val kind: Kind,
) : Decoder {
    enum class Kind { APNG, WEBP }

    override suspend fun decode(): DecodeResult = runInterruptible {
        val bytes = source.source().use { it.readByteArray() }
        val image = try {
            play(bytes, kind, loopLimit(options.repeatCount)).asImage()
        } catch (e: IOException) {
            // A file the frame decoder cannot read still shows its still picture, as Android would.
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImage() ?: throw e
        }
        DecodeResult(image, isSampled = false)
    }

    /** Takes the pictures [kindOf] names on Android [sdk]; every other picture goes to the next decoder. */
    class Factory(private val sdk: Int = Build.VERSION.SDK_INT) : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val kind = kindOf(head(result.source.source()), sdk) ?: return null
            return FrameSequenceDecoder(result.source, options, kind)
        }
    }

    companion object {
        /** Coil's repeat count when the request sets none: the file's own loop count. */
        private const val ENCODED_LOOP_COUNT = -2

        /** How much of a PNG is read to find its `acTL` chunk, which comes before the first `IDAT`. */
        private const val PNG_HEAD = 64L * 1024

        /** Enough of any other file to read a WebP's animation flag. */
        private const val OTHER_HEAD = 32L

        private val PNG_SIGNATURE = "89504e470d0a1a0a".decodeHex()

        /**
         * The largest picture played here, in pixels, about 1080p with room to spare. The frame
         * decoder works at the picture's full size, several frame buffers at a time, so anything
         * larger keeps Android's decoder, which decodes it no larger than it is shown.
         */
        const val MAX_PIXELS = 2_500_000L

        /** How much of a file [kindOf] needs to read. */
        const val HEAD_BYTES = PNG_HEAD

        /** Which picture this decoder plays, from the start of its file, on Android [sdk]; null for the rest. */
        fun kindOf(head: ByteArray, sdk: Int): Kind? {
            val kind = when {
                ImageBytes.isApng(head) -> Kind.APNG
                sdk < Build.VERSION_CODES.Q && ImageBytes.isAnimatedWebP(head) -> Kind.WEBP
                else -> return null
            }
            val (w, h) = ImageBytes.dimensions(head) ?: return null
            return kind.takeIf { w.toLong() * h <= MAX_PIXELS }
        }

        /**
         * The animated picture in [bytes] (a [kind] file) as a drawable that plays only when it is
         * started, [loopLimit] times (0 for no limit, null for the file's own loop count). Decodes
         * every frame once, so call it off the main thread; [IOException] when one cannot be.
         */
        fun play(bytes: ByteArray, kind: Kind, loopLimit: Int?): FrameSequenceDrawable {
            val loader = object : ByteBufferLoader() {
                override fun getByteBuffer(): ByteBuffer = ByteBuffer.wrap(bytes)
            }
            val animation: FrameAnimationDrawable<*> = when (kind) {
                Kind.APNG -> APNGDrawable(loader)
                Kind.WEBP -> WebPDrawable(loader)
            }
            // Its start() and stop() then act on its decoder at once. Nothing ever makes it visible
            // on its own (only [FrameSequenceDrawable] draws it), so it never starts by itself.
            animation.setAutoPlay(true)
            loopLimit?.let(animation::setLoopLimit)
            val decoder = animation.frameSeqDecoder
            val first = try {
                // Every frame once, here: a frame that cannot be decoded throws on the decoder's
                // own thread while playing, which would take the whole app down.
                decoder.getFrameBitmap(-1)?.recycle() ?: throw IOException("The animated picture has no frames")
                decoder.getFrameBitmap(0) ?: throw IOException("The animated picture has no first frame")
            } catch (e: RuntimeException) {
                throw IOException("Cannot decode the animated picture", e)
            } catch (e: AssertionError) {
                // The decoder asserts a frame decoded; with assertions on, that is how a bad one fails.
                throw IOException("Cannot decode the animated picture", e)
            }
            return FrameSequenceDrawable(animation, first)
        }

        /**
         * APNG4Android's loop limit (plays, 0 for no limit) for Coil's repeat count (repeats after
         * the first play, -1 for no limit); null keeps the file's own loop count.
         */
        fun loopLimit(repeatCount: Int): Int? = when {
            repeatCount == ENCODED_LOOP_COUNT -> null
            repeatCount < 0 -> 0
            else -> repeatCount + 1
        }

        /** The start of [source], left unread for the decoder that takes it. */
        private fun head(source: BufferedSource): ByteArray {
            val limit = if (source.rangeEquals(0, PNG_SIGNATURE)) PNG_HEAD else OTHER_HEAD
            val peek = source.peek()
            peek.request(limit)
            return peek.buffer.readByteArray(minOf(peek.buffer.size, limit))
        }
    }
}

/**
 * Plays [animation] once started. Until it has a frame of its own, which its decoder makes on
 * another thread, [first] (the picture's first frame) is drawn in its place, so an animation that
 * is starting never leaves the card empty. Both are drawn at the picture's own size, scaled by
 * the canvas to the bounds, so they land on the same pixels.
 */
class FrameSequenceDrawable(
    private val animation: FrameAnimationDrawable<*>,
    /** The picture's first frame, at its full size. */
    val first: Bitmap,
) : Drawable(), Animatable, Drawable.Callback {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Whether [animation] has drawn a frame since it was started. */
    private var framed = false

    init {
        animation.callback = this
        // At its own size the decoder never samples the picture down.
        animation.setBounds(0, 0, first.width, first.height)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        canvas.withTranslation(b.left.toFloat(), b.top.toFloat()) {
            scale(b.width().toFloat() / first.width, b.height().toFloat() / first.height)
            if (framed) animation.draw(this) else drawBitmap(first, 0f, 0f, paint)
        }
    }

    override fun getIntrinsicWidth(): Int = first.width

    override fun getIntrinsicHeight(): Int = first.height

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        animation.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        animation.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    /** Plays from the first frame, even when it is already playing. */
    override fun start() {
        framed = false
        animation.start()
    }

    override fun stop() = animation.stop()

    override fun isRunning(): Boolean = animation.isRunning

    // The animation asks to be redrawn on the main thread once a new frame is in its bitmap.
    override fun invalidateDrawable(who: Drawable) {
        if (animation.isRunning) framed = true
        invalidateSelf()
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = scheduleSelf(what, `when`)

    override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
}
