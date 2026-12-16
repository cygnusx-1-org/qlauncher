/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.wallpaper.source

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.cygnusx1.qlauncher.R
import org.cygnusx1.qlauncher.wallpaper.Fixtures
import org.cygnusx1.qlauncher.wallpaper.WallpaperDisplayModes
import org.cygnusx1.qlauncher.wallpaper.WallpaperEvent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NasaApodProviderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private var now = 10_000_000L
    private lateinit var provider: NasaApodProvider

    @Before
    fun setUp() {
        server.start()
        provider = NasaApodProvider(OkHttpClient(), tmp.newFolder("cache"), { now }, server.url("/wp-json/wp/v2/apod-basic"))
    }

    @After
    fun tearDown() = server.close()

    private suspend fun fetch(params: String = "") = provider.getWallpapers(WallpaperEvent.TimeElapsed, params)

    private fun ok(body: String) = MockResponse.Builder().body(body).build()

    /** A full page of 25 picture days, each with its own image. */
    private fun fullPage(page: Int): String = buildJsonArray {
        repeat(NasaApodApi.PER_PAGE) { i ->
            addJsonObject {
                put("date", "2026-12-%02d".format(i + 1))
                put("title", "Page $page day $i")
                put("media_type", "image")
                put("hdurl", "https://assets.science.nasa.gov/content/dam/apod/p$page-$i.jpg")
            }
        }
    }.toString()

    private suspend fun expectFailure(messageRes: Int) {
        try {
            fetch()
            fail("expected a ProviderException")
        } catch (e: ProviderException) {
            assertEquals(messageRes, e.messageRes)
        }
    }

    @Test
    fun readsAtMostFourPages() = runTest {
        repeat(5) { server.enqueue(ok(fullPage(it + 1))) }
        assertEquals(100, fetch().size)
        assertEquals(4, server.requestCount)
        val pages = (1..4).map { server.takeRequest().url }
        assertEquals(listOf("1", "2", "3", "4"), pages.map { it.queryParameter("page") })
        assertEquals("25", pages[0].queryParameter("per_page"))
    }

    @Test
    fun aShortPageIsTheEndOfTheFeed() = runTest {
        server.enqueue(ok(Fixtures.read("nasa_apod_page.json")))
        assertEquals(5, fetch().size)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aFailureAfterTheFirstPageKeepsWhatWasRead() = runTest {
        server.enqueue(ok(fullPage(1)))
        server.enqueue(MockResponse.Builder().code(400).body("{\"code\":\"rest_post_invalid_page_number\"}").build())
        assertEquals(25, fetch().size)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun cachesTheListOnDiskForSixHours() = runTest {
        server.enqueue(ok(Fixtures.read("nasa_apod_page.json")))
        assertEquals(5, fetch().size)
        now += 6 * 3_600_000L - 60_000L
        assertEquals(5, fetch().size)
        assertEquals(1, server.requestCount)
        now += 120_000L
        server.enqueue(ok(fullPage(1)))
        server.enqueue(ok("[]"))
        assertEquals(25, fetch().size)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun rateLimitHonoursRetryAfterAndBacksOff() = runTest {
        server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "600").build())
        expectFailure(R.string.wallpaper_error_rate_limited)
        // Within the 10 minutes nothing is requested.
        now += 300_000L
        expectFailure(R.string.wallpaper_error_rate_limited)
        assertEquals(1, server.requestCount)
        now += 301_000L
        server.enqueue(ok(Fixtures.read("nasa_apod_page.json")))
        assertEquals(5, fetch().size)
    }

    @Test
    fun aFailureServesTheStaleList() = runTest {
        server.enqueue(ok(Fixtures.read("nasa_apod_page.json")))
        fetch()
        now += 7 * 3_600_000L
        server.enqueue(MockResponse.Builder().code(503).build())
        assertEquals(5, fetch().size)
    }

    @Test
    fun aReplyThatIsNotAFeedIsAServerError() = runTest {
        server.enqueue(ok("{\"code\":\"rest_no_route\"}"))
        expectFailure(R.string.wallpaper_error_server)
    }

    @Test
    fun theParameterSelectsTheMode() {
        assertEquals(NasaApodMode.FOLLOW_DAY, NasaApodMode.of("day"))
        assertEquals(NasaApodMode.FOLLOW_DAY, NasaApodMode.of(" DAY "))
        assertEquals(NasaApodMode.RECENT, NasaApodMode.of(""))
        assertEquals(NasaApodMode.RECENT, NasaApodMode.of("tomorrow"))
    }

    @Test
    fun followTheDayCropsTheNewestPictureWhateverItsShapeAndAsksAgainAfterAnHour() = runTest {
        server.enqueue(ok(Fixtures.read("nasa_apod_page.json")))
        val day = fetch("day")
        assertEquals(
            listOf("https://assets.science.nasa.gov/dynamicimage/assets/science/cds/apod/apod/2026/december/Example_Nebula.jpg?w=1920"),
            day.map { it.uri },
        )
        assertEquals(WallpaperDisplayModes.CROP, day[0].displayMode)
        assertEquals(true, day[0].anyFormat)
        now += 59 * 60_000L
        assertEquals(day, fetch("day"))
        assertEquals(1, server.requestCount)
        now += 2 * 60_000L
        server.enqueue(ok(fullPage(1)))
        server.enqueue(ok("[]"))
        assertEquals(listOf("https://assets.science.nasa.gov/dynamicimage/assets/apod/p1-0.jpg?w=1920"), fetch("day").map { it.uri })
        assertEquals(3, server.requestCount)
    }

    @Test
    fun recentDaysAlsoAcceptAnyFormatAndKeepTheSixHourList() = runTest {
        server.enqueue(ok(Fixtures.read("nasa_apod_page.json")))
        fetch("day")
        now += 2 * 3_600_000L
        val recent = fetch()
        assertEquals(5, recent.size)
        assertEquals(WallpaperDisplayModes.CROP, recent[0].displayMode)
        assertEquals(true, recent.all { it.anyFormat })
        assertEquals(1, server.requestCount)
    }
}
