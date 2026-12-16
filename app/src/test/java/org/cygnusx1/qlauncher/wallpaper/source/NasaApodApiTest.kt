/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.wallpaper.source

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.cygnusx1.qlauncher.wallpaper.Fixtures
import org.cygnusx1.qlauncher.wallpaper.WallpaperDisplayModes
import org.cygnusx1.qlauncher.wallpaper.WallpaperType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NasaApodApiTest {
    private val page = NasaApodApi.parse(Fixtures.read("nasa_apod_page.json"))!!
    private val parsed = page.wallpapers

    @Test
    fun keepsPictureDaysWithAnHttpsJpegPngWebpOrGif() {
        assertEquals(
            listOf(
                "https://assets.science.nasa.gov/dynamicimage/assets/science/cds/apod/apod/2026/december/Example_Nebula.jpg?w=1920",
                "https://assets.science.nasa.gov/content/dam/science/cds/apod/apod/2026/december/rings.png",
                "https://assets.science.nasa.gov/content/dam/science/cds/apod/apod/2026/december/asteroid_spin.gif",
                "https://apod.nasa.gov/apod/image/2612/OldArchive_4000.jpg",
                "https://assets.science.nasa.gov/dynamicimage/assets/science/cds/apod/apod/2026/december/Long_Credit.JPEG?w=1920",
            ),
            parsed.map { it.uri },
        )
    }

    @Test
    fun countsEveryPostOfThePage() {
        assertEquals(10, page.posts)
    }

    @Test
    fun carriesTheMetadata() {
        val first = parsed[0]
        assertEquals("Example\u2019s Nebula", first.title)
        assertEquals("Example Photographer", first.author)
        assertEquals("https://science.nasa.gov/image-article/apod-2026-december-16-examples-nebula/", first.source)
        assertEquals(WallpaperType.IMAGE, first.type)
        assertEquals(WallpaperDisplayModes.CROP, first.displayMode)
        assertNull(first.licence)
        assertEquals(0, first.width)
        assertEquals(0, first.height)
    }

    @Test
    fun fallsBackToTheCreditAndTrimsSeparators() {
        assertEquals("Image: NASA, ESA", parsed[1].author)
    }

    @Test
    fun aGifStaysAnimatedAndIsNotResized() {
        assertEquals(WallpaperType.ANIMATED, parsed[2].type)
    }

    @Test
    fun anHttpSourceLinkIsDropped() {
        assertNull(parsed[3].source)
        assertEquals("Example Archivist", parsed[3].author)
    }

    @Test
    fun longAuthorsAreCutAt80CharactersAndAMissingTitleIsTheDate() {
        val last = parsed[4]
        val author = last.author!!
        assertTrue(author, author.length <= 80)
        assertEquals('…', author.last())
        assertTrue(author, author.startsWith("Image: Example Space Agency, Example Institute; Processing: A. Very Long Name &"))
        assertEquals("2026-12-07", last.title)
    }

    @Test
    fun aReplyThatIsNotAFeedPageIsNull() {
        assertNull(NasaApodApi.parse("{\"code\":\"rest_post_invalid_page_number\",\"data\":{\"status\":400}}"))
        assertNull(NasaApodApi.parse("<html>busy</html>"))
    }

    @Test
    fun asksForPagesOf25() {
        val url = NasaApodApi.url(3, "https://example.org/feed".toHttpUrl())
        assertEquals("25", url.queryParameter("per_page"))
        assertEquals("3", url.queryParameter("page"))
    }
}
