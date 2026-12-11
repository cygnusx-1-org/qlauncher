/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.wallpaper.ui

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import kotlin.math.roundToInt

/** Draws an Android [Drawable] (an animated picture) in Compose, redrawing on each frame it asks for. */
internal class DrawablePainter(private val drawable: Drawable) : Painter(), Drawable.Callback {
    private var tick by mutableIntStateOf(0)
    private val handler = Handler(Looper.getMainLooper())

    override fun invalidateDrawable(who: Drawable) {
        tick++
    }

    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
        handler.postAtTime(what, `when`)
    }

    override fun unscheduleDrawable(who: Drawable, what: Runnable) {
        handler.removeCallbacks(what)
    }

    override val intrinsicSize: Size
        get() = if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
            Size(drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        } else {
            Size.Unspecified
        }

    /**
     * Plays the drawable for this painter. The home screen and a settings preview can show the same
     * drawable: the painter that started it last gets its frames and is the only one that stops it,
     * so a preview closing after the home screen came back does not freeze the home screen's.
     */
    fun start() {
        // A drawable keeps only a weak reference to its callback, so the callback is this painter,
        // which Compose keeps while it is shown. A separate callback object held in a field read
        // nowhere else is one R8 removes, and the garbage collector then takes the callback, so a
        // drawable that redraws through it (a frame-sequence picture) stops on its first frame.
        drawable.callback = this
        (drawable as? Animatable)?.start()
    }

    fun stop() {
        if (drawable.callback !== this) return
        (drawable as? Animatable)?.stop()
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        drawable.colorFilter = colorFilter?.asAndroidColorFilter()
        return true
    }

    override fun applyAlpha(alpha: Float): Boolean {
        drawable.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        return true
    }

    override fun DrawScope.onDraw() {
        @Suppress("UNUSED_EXPRESSION")
        tick
        drawIntoCanvas { canvas ->
            drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
            drawable.draw(canvas.nativeCanvas)
        }
    }
}
