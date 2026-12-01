/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.qicon

import org.cygnusx1.qlauncher.data.QIconStyle
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

/** How the logo and the words are put together. [Auto] is a row on wide cards and a column on narrow ones. */
enum class QIconLayout { Auto, Row, Column }

/**
 * A soft shadow under the logo: [color] (its alpha is the shadow's strength), blurred over
 * [blur] and moved down by [dy], both as fractions of the card's height.
 */
data class QIconShadow(val color: Int, val blur: Float, val dy: Float)

/** The logo: a picture in the archive, [size] its height as a fraction of the card's. */
data class QIconLogo(val src: String, val size: Float, val shadow: QIconShadow? = null)

/** One word of the text, in its own colour or the text's. */
data class QIconWord(val text: String, val color: Int?)

/**
 * The words next to (or under) the logo. [font] is a font file in the archive, a font family
 * name (a system or Google font) or null for QLauncher's own font. [size] is the font size and
 * [gap] the space between logo and words, both as fractions of the card's height.
 */
data class QIconText(
    val font: String?,
    val weight: Int,
    val size: Float,
    val gap: Float,
    val color: Int,
    val words: List<QIconWord>,
)

/**
 * A named look the file offers: a [QIconStyle] applied over the file's own. [name] identifies
 * it (`<presets default>`) and is shown when [names], its translations by language tag
 * ([QIconFormat.languageTag]), have none for the app's language.
 */
data class QIconPreset(val name: String, val style: QIconStyle, val names: Map<String, String> = emptyMap()) {
    /** The name to show in [locale]: its region's, else its language's, else [name]. */
    fun label(locale: Locale): String = QIconFormat.lookupTags(locale).firstNotNullOfOrNull { names[it] } ?: name
}

/** What `icon.xml` of a `.qicon` file describes. */
data class QIconSpec(
    val layout: QIconLayout,
    /** The background colour, the top of a vertical gradient when there is a [bottomColor]. */
    val background: Int?,
    val transparent: Boolean,
    val logo: QIconLogo?,
    val text: QIconText?,
    val presets: List<QIconPreset>,
    /** The name of the preset a card starts with, or null to start with the file's own look. */
    val defaultPreset: String? = null,
    /** The bottom colour of a vertical background gradient, or null for a plain background. */
    val bottomColor: Int? = null,
) {
    val hasText: Boolean get() = text != null && text.words.isNotEmpty()

    /** The look of a card that has no style of its own: the default preset's, else the file's own. */
    val defaultStyle: QIconStyle get() = presets.firstOrNull { it.name == defaultPreset }?.style ?: QIconStyle()
}

/** The look of an icon on one card, the file's choices and the card's together. */
data class QIconLook(
    val layout: QIconLayout,
    val transparent: Boolean,
    val background: Int?,
    /** The background's bottom colour for a gradient, or null. */
    val bottomColor: Int? = null,
    /** The logo's shadow, or null for none. */
    val shadow: QIconShadow? = null,
    /** The words' font and weight. */
    val font: String? = null,
    val weight: Int = 400,
    /** The logo's height as a fraction of the card's; 0 without a logo. */
    val logoSize: Float,
    val showText: Boolean,
    val textSize: Float,
    val gap: Float,
    val wordColors: List<Int>,
)

/**
 * The file's look with [style] (a card's choices or a preset) applied; null is a card with no
 * style of its own, which shows the [QIconSpec.defaultStyle].
 */
fun QIconSpec.resolve(style: QIconStyle?): QIconLook {
    val s = style ?: defaultStyle
    val text = text
    return QIconLook(
        layout = layout,
        transparent = s.transparent ?: transparent,
        background = s.background ?: background,
        // A colour chosen for the card is a plain background, in place of the file's gradient.
        bottomColor = bottomColor.takeIf { s.background == null },
        shadow = logo?.shadow?.takeIf { s.shadow ?: true },
        font = s.font ?: text?.font,
        weight = s.fontWeight ?: text?.weight ?: 400,
        logoSize = logo?.let { (it.size * scaleOf(s.logoScale)).coerceIn(QIconFormat.MIN_LOGO, QIconFormat.MAX_LOGO) } ?: 0f,
        showText = hasText && (s.showText ?: true),
        textSize = text?.let { (it.size * scaleOf(s.textScale)).coerceIn(QIconFormat.MIN_TEXT, QIconFormat.MAX_TEXT) } ?: 0f,
        gap = (text?.gap ?: 0f) * scaleOf(s.gapScale, minimum = 0),
        wordColors = text?.words?.mapIndexed { i, w -> s.wordColors[i] ?: s.textColor ?: w.color ?: text.color }.orEmpty(),
    )
}

private fun scaleOf(percent: Int?, minimum: Int = QIconStyle.MIN_SCALE): Float =
    (percent ?: 100).coerceIn(minimum, QIconStyle.MAX_SCALE) / 100f

/** A `.qicon` file that cannot be read. */
class QIconFormatException(message: String) : Exception(message)

/**
 * Reads `icon.xml`. Unknown elements and attributes are skipped, so newer files still show;
 * a value that is not understood is an error, so a mistake is not silently drawn differently.
 */
object QIconFormat {
    const val ICON_XML = "icon.xml"
    const val EXTENSION = "qicon"

    const val MIN_LOGO = 0.05f
    const val MAX_LOGO = 1f
    const val MIN_TEXT = 0.02f
    const val MAX_TEXT = 0.6f
    private const val MAX_GAP = 0.5f
    private const val MAX_WORDS = 12
    private const val MAX_WORD_LENGTH = 64
    private const val MAX_PRESETS = 24
    private const val MAX_NAME_LENGTH = 48

    private const val DEFAULT_LOGO_SIZE = 0.6f
    private const val DEFAULT_TEXT_SIZE = 0.16f
    private const val DEFAULT_GAP = 0.05f
    private const val DEFAULT_COLOR = -0x1 // opaque white
    private const val DEFAULT_SHADOW_BLUR = 0.04f
    private const val MAX_SHADOW = 0.25f

    fun parse(parser: XmlPullParser): QIconSpec {
        var event = parser.eventType
        while (event != XmlPullParser.START_TAG) {
            if (event == XmlPullParser.END_DOCUMENT) throw QIconFormatException("Empty icon.xml")
            event = parser.next()
        }
        if (parser.name != "qicon") throw QIconFormatException("The root element is <${parser.name}>, not <qicon>")
        val layout = when (val v = parser.attr("layout")?.lowercase(Locale.ROOT)) {
            null, "auto" -> QIconLayout.Auto
            "row" -> QIconLayout.Row
            "column" -> QIconLayout.Column
            else -> throw QIconFormatException("Unknown layout \"$v\"")
        }
        var background: Int? = null
        var bottomColor: Int? = null
        var transparent: Boolean? = null
        var logo: QIconLogo? = null
        var text: QIconText? = null
        val presets = mutableListOf<QIconPreset>()
        var defaultPreset: String? = null
        children(parser) { name ->
            when (name) {
                "background" -> {
                    background = parser.attr("color")?.let(::parseColor)
                    bottomColor = parser.attr("bottom-color")?.let(::parseColor)
                    if (bottomColor != null && background == null) throw QIconFormatException("<background> has a bottom-color but no color")
                    transparent = parser.attr("transparent")?.let { parseBoolean("transparent", it) }
                    skip(parser)
                }
                "logo" -> {
                    val src = parser.attr("src")?.trim()?.takeIf { it.isNotEmpty() } ?: throw QIconFormatException("<logo> has no src")
                    val shadow = parser.attr("shadow")?.let(::parseColor)?.let { color ->
                        QIconShadow(color, parser.fraction("shadow-blur", DEFAULT_SHADOW_BLUR, 0f, MAX_SHADOW), parser.fraction("shadow-y", 0f, -MAX_SHADOW, MAX_SHADOW))
                    }
                    logo = QIconLogo(src, parser.fraction("size", DEFAULT_LOGO_SIZE, MIN_LOGO, MAX_LOGO), shadow)
                    skip(parser)
                }
                "text" -> text = parseText(parser)
                "presets" -> {
                    defaultPreset = parser.attr("default")?.trim()?.takeIf { it.isNotEmpty() }
                    children(parser) { child ->
                        if (child == "preset") {
                            if (presets.size >= MAX_PRESETS) throw QIconFormatException("More than $MAX_PRESETS presets")
                            presets += parsePreset(parser)
                        } else {
                            skip(parser)
                        }
                    }
                }
                else -> skip(parser)
            }
        }
        if (logo == null && text?.words.isNullOrEmpty()) throw QIconFormatException("Neither a logo nor any words")
        presets.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { throw QIconFormatException("Two presets are called \"$it\"") }
        if (defaultPreset != null && presets.none { it.name == defaultPreset }) throw QIconFormatException("No preset is called \"$defaultPreset\"")
        return QIconSpec(layout, background, transparent ?: (background == null), logo, text, presets, defaultPreset, bottomColor)
    }

    private fun XmlPullParser.weight(): Int? = attr("weight")?.let { v ->
        v.trim().toIntOrNull()?.takeIf { it in 100..900 } ?: throw QIconFormatException("Weight \"$v\" is not 100 to 900")
    }

    private fun parseText(parser: XmlPullParser): QIconText {
        val font = parser.attr("font")?.trim()?.takeIf { it.isNotEmpty() }
        val weight = parser.weight() ?: 400
        val size = parser.fraction("size", DEFAULT_TEXT_SIZE, MIN_TEXT, MAX_TEXT)
        val gap = parser.fraction("gap", DEFAULT_GAP, 0f, MAX_GAP)
        val color = parser.attr("color")?.let(::parseColor) ?: DEFAULT_COLOR
        val words = mutableListOf<QIconWord>()
        val loose = StringBuilder()
        var event = parser.next()
        while (event != XmlPullParser.END_TAG) {
            when (event) {
                XmlPullParser.START_TAG -> if (parser.name == "word") {
                    val wordColor = parser.attr("color")?.let(::parseColor)
                    val value = parser.nextText().trim()
                    if (value.isNotEmpty()) words += QIconWord(value, wordColor)
                } else {
                    skip(parser)
                }
                XmlPullParser.TEXT -> loose.append(parser.text)
                XmlPullParser.END_DOCUMENT -> throw QIconFormatException("<text> is not closed")
            }
            event = parser.next()
        }
        // <text>Electric Eel</text>: one word per space, all in the text's colour.
        if (words.isEmpty()) loose.split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { words += QIconWord(it, null) }
        if (words.size > MAX_WORDS) throw QIconFormatException("More than $MAX_WORDS words")
        words.firstOrNull { it.text.length > MAX_WORD_LENGTH }?.let { throw QIconFormatException("Word \"${it.text.take(20)}…\" is too long") }
        return QIconText(font, weight, size, gap, color, words)
    }

    private fun parsePreset(parser: XmlPullParser): QIconPreset {
        val name = parser.attr("name")?.trim()?.takeIf { it.isNotEmpty() } ?: throw QIconFormatException("<preset> has no name")
        if (name.length > MAX_NAME_LENGTH) throw QIconFormatException("Preset name \"${name.take(20)}…\" is too long")
        var style = QIconStyle(
            showText = parser.attr("text")?.let { parseBoolean("Preset \"$name\" text", it) },
            logoScale = parser.attr("logo-scale")?.let(::parseScale),
            textScale = parser.attr("text-scale")?.let(::parseScale),
            gapScale = parser.attr("gap-scale")?.let { parseScale(it, minimum = 0) },
            transparent = parser.attr("transparent")?.let { parseBoolean("transparent", it) },
            background = parser.attr("background")?.let(::parseColor),
            textColor = parser.attr("text-color")?.let(::parseColor),
            shadow = parser.attr("shadow")?.let { parseBoolean("Preset \"$name\" shadow", it) },
            font = parser.attr("font")?.trim()?.takeIf { it.isNotEmpty() },
            fontWeight = parser.weight(),
        )
        val wordColors = mutableMapOf<Int, Int>()
        val names = mutableMapOf<String, String>()
        children(parser) { child ->
            when (child) {
                "word" -> {
                    val index = parser.attr("index")?.trim()?.toIntOrNull()?.takeIf { it in 1..MAX_WORDS }
                        ?: throw QIconFormatException("Preset \"$name\": a <word> needs an index from 1 to $MAX_WORDS")
                    val color = parser.attr("color")?.let(::parseColor) ?: throw QIconFormatException("Preset \"$name\": word $index has no color")
                    wordColors[index - 1] = color
                }
                // <name lang="de">Logo mit Hintergrund</name>: the name in one language.
                "name" -> {
                    val lang = parser.attr("lang")?.let(::languageTag) ?: throw QIconFormatException("Preset \"$name\": a <name> needs a lang")
                    val text = parser.nextText().trim()
                    if (text.isEmpty() || text.length > MAX_NAME_LENGTH) throw QIconFormatException("Preset \"$name\": the $lang name is empty or too long")
                    names[lang] = text
                }
            }
            skip(parser)
        }
        if (wordColors.isNotEmpty()) style = style.copy(wordColors = wordColors)
        return QIconPreset(name, style, names)
    }

    /** Languages whose codes changed: Android still reports the old ones. */
    private val OLD_LANGUAGES = mapOf("iw" to "he", "in" to "id", "ji" to "yi", "mo" to "ro")

    /**
     * A language tag as files and lookups compare them: lower case, `-` between parts, the
     * current code of a renamed language (`iw-IL` → `he-il`, `pt_BR` → `pt-br`). Null when it is
     * not a tag.
     */
    fun languageTag(value: String): String? {
        val parts = value.trim().replace('_', '-').lowercase(Locale.ROOT).split('-').filter { it.isNotEmpty() }
        val lang = parts.firstOrNull()?.takeIf { it.length in 2..3 && it.all { c -> c in 'a'..'z' } } ?: return null
        if (parts.drop(1).any { p -> p.length !in 2..8 || !p.all { it.isLetterOrDigit() } }) return null
        return (listOf(OLD_LANGUAGES[lang] ?: lang) + parts.drop(1)).joinToString("-")
    }

    /**
     * The tags to try for [locale], most specific first: language with script and region, with
     * region, with script, then the language alone. Traditional Chinese without a region is
     * Taiwan's.
     */
    fun lookupTags(locale: Locale): List<String> {
        val lang = languageTag(locale.language) ?: return emptyList()
        val script = locale.script.lowercase(Locale.ROOT)
        val region = locale.country.lowercase(Locale.ROOT)
            .ifEmpty { if (lang == "zh" && script == "hant") "tw" else "" }
        return buildList {
            if (script.isNotEmpty() && region.isNotEmpty()) add("$lang-$script-$region")
            if (region.isNotEmpty()) add("$lang-$region")
            if (script.isNotEmpty()) add("$lang-$script")
            add(lang)
        }
    }

    /** `#RGB`, `#RRGGBB` or `#AARRGGBB`, as ARGB. */
    fun parseColor(value: String): Int {
        val v = value.trim()
        val hex = v.removePrefix("#")
        if (!v.startsWith("#") || hex.any { Character.digit(it, 16) < 0 }) throw QIconFormatException("Colour \"$value\" is not #RRGGBB")
        return when (hex.length) {
            3 -> (0xFF000000 or hex.map { c -> Character.digit(c, 16) * 0x11L }.fold(0L) { acc, c -> (acc shl 8) or c }).toInt()
            6 -> (0xFF000000 or hex.toLong(16)).toInt()
            8 -> hex.toLong(16).toInt()
            else -> throw QIconFormatException("Colour \"$value\" is not #RRGGBB")
        }
    }

    /** `125%` or `1.25`, as a percentage within the range a card offers ([minimum] to the maximum). */
    fun parseScale(value: String, minimum: Int = QIconStyle.MIN_SCALE): Int {
        val v = value.trim()
        val percent = if (v.endsWith("%")) v.dropLast(1).trim().toFloatOrNull() else v.toFloatOrNull()?.times(100)
        if (percent == null || percent.isNaN()) throw QIconFormatException("Scale \"$value\" is not a number")
        return Math.round(percent).coerceIn(minimum, QIconStyle.MAX_SCALE)
    }

    private fun parseBoolean(attr: String, value: String): Boolean = when (value.trim().lowercase(Locale.ROOT)) {
        "true", "yes", "on" -> true
        "false", "no", "off" -> false
        else -> throw QIconFormatException("$attr=\"$value\" is not on or off")
    }

    private fun XmlPullParser.attr(name: String): String? = getAttributeValue(null, name)

    private fun XmlPullParser.fraction(name: String, default: Float, min: Float, max: Float): Float {
        val v = attr(name) ?: return default
        val f = v.trim().toFloatOrNull()?.takeIf { !it.isNaN() } ?: throw QIconFormatException("$name=\"$v\" is not a number")
        if (f < min || f > max) throw QIconFormatException("$name=\"$v\" is not between $min and $max")
        return f
    }

    /** Calls [onChild] with each child element of the element the parser is on, which it must consume. */
    private inline fun children(parser: XmlPullParser, onChild: (String) -> Unit) {
        val depth = parser.depth
        var event = parser.next()
        while (!(event == XmlPullParser.END_TAG && parser.depth == depth)) {
            if (event == XmlPullParser.END_DOCUMENT) throw QIconFormatException("<${parser.name ?: "?"}> is not closed")
            if (event == XmlPullParser.START_TAG) onChild(parser.name)
            event = parser.next()
        }
    }

    /** Skips the element the parser is on, with everything inside it. */
    private fun skip(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) return
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> throw QIconFormatException("Unclosed element")
            }
        }
    }
}
