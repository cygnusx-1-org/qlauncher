/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.ui.home

import android.graphics.drawable.Animatable as DrawableAnimatable
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.tv.material3.Text
import coil3.BitmapImage
import coil3.DrawableImage
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.gif.repeatCount
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.launch
import org.cygnusx1.qlauncher.settings.Keys
import org.cygnusx1.qlauncher.settings.Settings
import org.cygnusx1.qlauncher.ui.theme.DynamicPalette
import org.cygnusx1.qlauncher.ui.theme.MaterialIcon
import org.cygnusx1.qlauncher.ui.theme.QPalette
import org.cygnusx1.qlauncher.ui.theme.QTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/** Everything about how cards look, resolved once per settings change. */
@Immutable
data class CardStyle(
    val corner: Float,
    val background: Color,
    val iconTint: Color?,
    val zoom: Float,
    /** 0 None, 1 Drop shadow, 2 Glow. */
    val effect: Int,
    /** 0 None, 1 Pulse, 2 Breath, 3 Fade, 4 Shine. */
    val animation: Int,
    val glowSize: Dp,
    /** Null = the card's own colour. */
    val glowColor: Color?,
    /** 0 None, 1 Swap background/tint, 2 Custom. */
    val override: Int,
    val focusedBackground: Color,
    val focusedTint: Color?,
    val ripple: Boolean,
    val showProgress: Boolean,
    val showBadge: Boolean,
    val programZoom: Boolean,
    /** 0 Never, 1 Always, 2 When no background media is playing. */
    val playPreview: Int = 1,
    /** *Animated icons loop limit*: plays of an animated picture per focus, 0 for no limit. */
    val loopLimit: Int = 0,
) {
    companion object {
        fun from(s: Settings, palette: DynamicPalette, accent: Color): CardStyle {
            val bg = palette.resolve(s[Keys.Cards.background], QPalette.DefaultCardBackground)
            val tintStored = s[Keys.Cards.iconTint]
            val tint = if (tintStored == -1 || s[Keys.Cards.iconPack].isEmpty()) null else palette.resolve(tintStored, Color.White)
            val glowStored = s[Keys.Focus.glowColor]
            return CardStyle(
                corner = s[Keys.Cards.roundedCorners],
                background = bg,
                iconTint = tint,
                zoom = HomeGeometry.ZOOM.getOrElse(s[Keys.Focus.scale]) { 1.3f },
                effect = s[Keys.Focus.effect],
                animation = s[Keys.Focus.animation],
                glowSize = s[Keys.Focus.glowSize].dp,
                glowColor = if (glowStored == 0) null else palette.resolve(glowStored, accent),
                override = s[Keys.Focus.colorOverride],
                focusedBackground = palette.resolve(s[Keys.Focus.background], bg),
                focusedTint = s[Keys.Focus.iconTint].let { if (it == -1) null else palette.resolve(it, Color.White) },
                ripple = s[Keys.Cards.ripple],
                showProgress = s[Keys.Program.showProgress],
                showBadge = s[Keys.Program.showBadge],
                programZoom = s[Keys.Program.zoomOnFocus],
                playPreview = s[Keys.Program.playPreview],
                loopLimit = s[Keys.Cards.loopLimit],
            )
        }
    }
}

private fun Easing(interp: android.view.animation.Interpolator): Easing = Easing { interp.getInterpolation(it) }

/**
 * One card. The focused card is drawn scaled about its centre above its neighbours, which keep
 * their places; the glow is the card's elevation shadow drawn in a colour.
 */
@Composable
fun HomeCard(
    item: CardItem,
    width: Dp,
    height: Dp,
    focused: Boolean,
    style: CardStyle,
    pressed: Boolean,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    /** True while some app plays media in the background (for *Play preview video*). */
    mediaPlaying: Boolean = false,
) {
    val zoomTarget = if (focused && (item.kind != CardKind.Program || style.programZoom)) style.zoom else 1f
    val scale by animateFloatAsState(zoomTarget, tween(if (animate) 150 else 0), label = "zoom")
    // The card's own colour, read from its picture; null until it is known.
    var cardColor by remember(item.key) { mutableStateOf<Color?>(null) }
    // Whether the card's picture may let the card show through: null until it is known.
    var imageHasAlpha by remember(item.key) { mutableStateOf<Boolean?>(null) }
    val density = LocalDensity.current
    // The card's shape as a whole-number ratio of its pixel size (16:9 and 1:1 cards both give 1),
    // which is what the picture's own ratio is compared with.
    val cardWPx = with(density) { width.roundToPx() }
    val cardHPx = with(density) { height.roundToPx() }
    val cardRatio = if (cardHPx != 0) (cardWPx / cardHPx).toFloat() else 0f
    val baseBg = when {
        focused && style.override == 2 -> style.focusedBackground
        focused && style.override == 1 -> style.iconTint ?: cardColor ?: style.background
        else -> style.background
    }
    val animatedBg by animateColorAsState(baseBg, tween(if (animate) 1000 else 0), label = "cardBg")
    // An icon set's transparent icon (a .qicon one with a transparent background too) sits
    // straight on the wallpaper, focused or not, from its first frame: never faded out from the
    // card colour a slot showed before.
    val bg = if (item.transparentImage) Color.Transparent else animatedBg
    val targetBg = if (item.transparentImage) Color.Transparent else baseBg
    val radius = height * style.corner / 2
    val shape = RoundedCornerShape(radius)

    // Focus effect: the card's own elevation shadow. With *Glow* the ambient shadow (the halo
    // all around the card) is drawn in the glow colour and the spot shadow (cast down from the
    // light above the screen) stays the usual faint dark one; *Drop shadow* is both dark ones.
    // The theme raises the shadow alphas to full, so these colours' alphas are what shows.
    val glowBase = style.glowColor ?: cardColor ?: QTheme.colors.accent
    val hasAlpha = imageHasAlpha
    // How the platform sees the card as a shadow caster: 0 casts nothing (a see-through picture
    // on a fully transparent card), 1 is solid. Always solid otherwise, even for a see-through
    // card: below 1 the platform paints the whole shadow under the card too, which fills a
    // transparent icon's card with the glow colour.
    val outlineAlpha = when {
        hasAlpha == null -> 0f
        hasAlpha && bg.toArgb() == 0 && targetBg.toArgb() == 0 -> 0f
        else -> 1f
    }
    // A see-through picture on a card background below alpha 200 is a see-through card: it casts
    // no dark shadow, and its background is not painted, so the picture sits straight on the
    // wallpaper instead of in a faintly tinted box. The background colour still shapes the glow.
    val seeThrough = hasAlpha == true && targetBg.alpha < 200f / 255f
    val darkShadows = !seeThrough
    val paintedBg = if (seeThrough) Color.Transparent else bg
    // No shadow behind an icon set's icon: with no card, the shadow of the card's box shows
    // through it. The zoom and the title still mark the focused card.
    val effectShown = focused && style.effect != 0 && outlineAlpha > 0f && !item.transparentImage
    val ambient = when {
        style.effect == 2 -> glowBase
        darkShadows -> AMBIENT_SHADOW
        else -> Color.Transparent
    }
    val spot = if (darkShadows) SPOT_SHADOW else Color.Transparent
    // Elevations in whole pixels: the glow size (at least 4 dp) for Glow, 5 dp for Drop shadow.
    val basePx = with(density) { (if (style.effect == 2) maxOf(style.glowSize, 4.dp) else 5.dp).toPx().toInt() }
    val pulseTargetPx = with(density) { 15.dp.toPx().toInt() }

    // The glow animation starts 300 ms after the card gains focus, from its start, and runs back
    // and forth until focus leaves. Pulse and Breath move the elevation from the glow size
    // towards 15 dp (Pulse overshoots); Fade takes the glow colour to transparent, Shine to white.
    val animating = effectShown && style.effect == 2 && style.animation != 0 && animate && glowBase.alpha > 0f
    val phase = remember { Animatable(0f) }
    LaunchedEffect(animating, style.animation) {
        phase.snapTo(0f)
        if (animating) {
            phase.animateTo(
                1f,
                infiniteRepeatable(
                    tween(
                        if (style.animation == 2) 2000 else 1000,
                        easing = when (style.animation) {
                            1 -> Easing(OvershootInterpolator(4f))
                            4 -> Easing(AccelerateInterpolator())
                            else -> Easing(DecelerateInterpolator())
                        },
                    ),
                    RepeatMode.Reverse,
                    StartOffset(GLOW_START_DELAY_MS),
                ),
            )
        }
    }

    Box(
        modifier
            .size(width, height)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (effectShown) {
                    // Read in the draw phase only, so the animation never recomposes the card.
                    Modifier.graphicsLayer {
                        val f = phase.value
                        shadowElevation = if (animating && (style.animation == 1 || style.animation == 2)) {
                            // Half-pixel steps, as the elevation moves.
                            basePx + ((pulseTargetPx - basePx) * f * 2f).roundToInt() / 2f
                        } else {
                            basePx.toFloat()
                        }
                        ambientShadowColor = when {
                            animating && style.animation == 3 -> CardColors.lerpArgb(ambient, Color.Transparent, f)
                            animating && style.animation == 4 -> CardColors.lerpArgb(ambient, Color.White, f)
                            else -> ambient
                        }
                        spotShadowColor = spot
                        this.shape = shape
                        clip = false
                        // The layer's alpha is the shadow outline's alpha.
                        alpha = outlineAlpha
                    }
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(paintedBg)
            .testTag("card_" + item.key),
    ) {
        CardContent(
            item, focused, style, cardWPx, cardHPx, cardRatio,
            play = focused && animate,
            onCardColor = { c -> cardColor = c },
            onImageAlpha = { a -> imageHasAlpha = a },
        )
        val preview = item.program?.previewVideoUri
        if (focused && animate && preview != null && (style.playPreview == 1 || (style.playPreview == 2 && !mediaPlaying))) {
            PreviewVideo(preview, Modifier.fillMaxSize())
        }
        if (item.kind == CardKind.Program) ProgramExtras(item, style, width, radius)
        if (pressed && style.ripple) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.25f)))
    }
}

@Composable
private fun CardContent(
    item: CardItem,
    focused: Boolean,
    style: CardStyle,
    cardWPx: Int,
    cardHPx: Int,
    cardRatio: Float,
    /** Whether an animated picture plays: the card has focus and cards animate here. */
    play: Boolean,
    onCardColor: (Color) -> Unit,
    onImageAlpha: (Boolean) -> Unit,
) {
    val tint = if (focused && style.override == 2) style.focusedTint else style.iconTint
    // A program whose poster cannot be loaded tries its thumbnail, then shows its title.
    val fallbacks = remember(item.image, item.program) {
        listOfNotNull(item.image, item.program?.thumbnailUri).distinct()
    }
    var attempt by remember(fallbacks) { mutableIntStateOf(0) }
    val model = fallbacks.getOrNull(attempt)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // An animated picture (WebP, GIF, APNG) plays only while its card has focus, as in
    // Projectivy: from its first frame on each focus, as many times as *Animated icons loop
    // limit* allows (0: no limit). Otherwise the card shows a still of its first frame, never
    // the frame it stopped on: a glow pack's frames rise from no glow to full glow and back, so
    // a stopped frame leaves the card half lit.
    // A stopped animation cannot be wound back to its first frame before it is drawn again
    // (start() rewinds it only on a later frame), so once it has played, the picture is decoded
    // anew for the next focus: [plays] counts those decodes and is part of the request.
    var plays by remember(model) { mutableIntStateOf(0) }
    val request = remember(model, style.loopLimit, context, plays) {
        model?.let {
            ImageRequest.Builder(context).data(it)
                .repeatCount(if (style.loopLimit > 0) style.loopLimit - 1 else -1)
                .apply { if (plays > 0) memoryCacheKeyExtra("plays", plays.toString()).crossfade(false) }
                .build()
        }
    }
    var animation by remember(model) { mutableStateOf<DrawableAnimatable?>(null) }
    // The animation that has played since it was decoded, so it is decoded anew before the next focus.
    var played by remember(model) { mutableStateOf<DrawableAnimatable?>(null) }
    // The first frame of the animated picture, drawn while the animation is not playing.
    var still by remember(model) { mutableStateOf<ImageBitmap?>(null) }
    // Only while QLauncher is on screen: the APNG and WebP frame decoder works on a thread of its
    // own and would go on decoding frames nobody sees.
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val playing = play && lifecycle.isAtLeast(Lifecycle.State.STARTED)
    LaunchedEffect(animation, playing) {
        val a = animation ?: return@LaunchedEffect
        if (playing) {
            a.start()
            played = a
        } else if (played === a) {
            a.stop()
            played = null
            animation = null
            plays++
        } else {
            // A new copy that Coil's painter started on its own (it does when there is no
            // crossfade) waits, stopped, for the card's focus.
            a.stop()
        }
    }
    // A card that leaves the screen while its animation plays stops it.
    DisposableEffect(model) { onDispose { animation?.stop() } }
    val stillShown = still != null && (!playing || animation == null)
    // A drawn icon or a title is not a picture: the card shows through around it.
    if (model == null) SideEffect { onImageAlpha(true) }
    when {
        model != null -> {
            // Banners, posters and artwork fill the card. The user's own picture is shown whole
            // (an icon that is not 16:9 keeps its edges) unless *Crop to fill* is on; on a TV
            // card it still spans the card, so a 16:9 one looks the same either way. A .qicon
            // icon is drawn at the card's own size, so it fills it exactly, in its own colours.
            val fill = when {
                item.qicon -> true
                item.customImage -> item.cropToFill
                else -> item.kind == CardKind.TvApp || item.kind == CardKind.Program || item.kind == CardKind.NowPlaying || item.cropToFill
            }
            val inset = !fill && item.kind != CardKind.TvApp
            val contentScale = if (fill) ContentScale.Crop else ContentScale.Fit
            val colorFilter = tint?.takeIf { !item.qicon }?.let { androidx.compose.ui.graphics.ColorFilter.tint(it) }
            val imageModifier = Modifier
                .fillMaxSize()
                .then(if (inset) Modifier.padding(12.dp) else Modifier)
            AsyncImage(
                model = request,
                contentDescription = item.title,
                contentScale = contentScale,
                colorFilter = colorFilter,
                modifier = imageModifier.alpha(if (stillShown) 0f else 1f),
                onState = { s ->
                    if (s is AsyncImagePainter.State.Error) {
                        Log.w(TAG, "Cannot load the image of ${item.key}: $model", s.result.throwable)
                        attempt++
                    }
                    if (s is AsyncImagePainter.State.Success) {
                        // See-through when it is not a plain bitmap, when the bitmap has an alpha
                        // channel, or when its shape differs from the card's by more than 0.1.
                        val image = s.result.image
                        val bitmap = (image as? BitmapImage)?.bitmap
                        val imageRatio = if (bitmap != null && bitmap.height != 0) bitmap.width.toFloat() / bitmap.height else 0f
                        onImageAlpha(bitmap == null || bitmap.hasAlpha() || abs(imageRatio - cardRatio) > 0.1f)
                        val drawable = (image as? DrawableImage)?.drawable
                        if (drawable is DrawableAnimatable) {
                            // Not started yet, so it shows its first frame.
                            firstFrame(drawable)?.let { still = it }
                            animation = drawable
                        } else {
                            animation = null
                            still = null
                        }
                        // A new decode of the same animated picture has the same colour.
                        if (plays == 0) scope.launch { CardColors.read(context, model, image, cardWPx, cardHPx)?.let(onCardColor) }
                    }
                },
            )
            // Drawn at the same size and place as the animated picture, which it stands in for.
            val s = still
            if (stillShown && s != null) {
                Image(s, contentDescription = null, modifier = imageModifier, contentScale = contentScale, colorFilter = colorFilter)
            }
        }
        item.icon != null -> Column(
            Modifier.fillMaxSize().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            MaterialIcon(item.icon, size = 28.dp, tint = tint ?: Color.White)
            if (item.title.isNotEmpty() && item.kind != CardKind.Placeholder) {
                Text(
                    item.title,
                    color = Color.White,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        else -> Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.CenterStart) {
            // Start-aligned: the platform centres an ellipsised line by its width before the
            // ellipsis, which pushes it past the card's left edge.
            Text(item.title, color = Color.White, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.ProgramExtras(item: CardItem, style: CardStyle, width: Dp, radius: Dp) {
    val p = item.program ?: return
    if (style.showBadge && p.logoUri != null) {
        AsyncImage(
            model = p.logoUri,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(5.dp)
                .size(width / 3, width / 3 * 9 / 16),
        )
    }
    val progress = item.progress
    if (style.showProgress && progress != null) {
        val trackW = width - radius * 2
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 5.dp)
                .size(trackW, 3.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.3f)),
        ) {
            Box(Modifier.fillMaxWidth(progress).height(3.dp).background(QTheme.colors.accent))
        }
    }
}

/**
 * What [d] shows now, as a bitmap of its own size: an animated picture's first frame while it
 * has never been started. Null when it has no size.
 */
private fun firstFrame(d: Drawable): ImageBitmap? {
    val w = d.intrinsicWidth
    val h = d.intrinsicHeight
    if (w <= 0 || h <= 0) return null
    val bitmap = createBitmap(w, h)
    val bounds = d.copyBounds()
    d.setBounds(0, 0, w, h)
    d.draw(android.graphics.Canvas(bitmap))
    d.bounds = bounds
    return bitmap.asImageBitmap()
}

/** ARGB of a colour, for passing to non-Compose code. */
fun Color.argb(): Int = toArgb()

private const val TAG = "QLCard"

/** The focus effect's dark shadows: the ambient one around the card and the spot one cast down. */
private val AMBIENT_SHADOW = Color(0x26000000)
private val SPOT_SHADOW = Color(0x4C000000)

/** How long a newly focused card waits before its glow animation starts. */
private const val GLOW_START_DELAY_MS = 300

