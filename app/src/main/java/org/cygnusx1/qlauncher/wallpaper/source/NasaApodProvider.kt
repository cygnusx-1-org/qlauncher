/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.wallpaper.source

import androidx.annotation.StringRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.cygnusx1.qlauncher.R
import org.cygnusx1.qlauncher.data.AppJson
import org.cygnusx1.qlauncher.settings.WallpaperProviders
import org.cygnusx1.qlauncher.wallpaper.UpdateMode
import org.cygnusx1.qlauncher.wallpaper.Wallpaper
import org.cygnusx1.qlauncher.wallpaper.WallpaperDisplayModes
import org.cygnusx1.qlauncher.wallpaper.WallpaperEvent
import org.cygnusx1.qlauncher.wallpaper.WallpaperType
import java.io.File
import java.io.IOException
import java.util.Locale

/** One page of the APOD feed: its wallpapers and how many posts it held, pictures or not. */
data class NasaApodPage(val wallpapers: List<Wallpaper>, val posts: Int)

/**
 * NASA's Astronomy Picture of the Day feed on science.nasa.gov, which needs no API key, and its
 * parsing, pure so it can be tested against fixtures.
 */
object NasaApodApi {
    const val ENDPOINT = "https://science.nasa.gov/wp-json/wp/v2/apod-basic"

    /** The feed's largest page: it answers 25 posts whatever `per_page` asks for above that. */
    const val PER_PAGE = 25

    /** The width NASA's image resizer is asked for. */
    const val RESIZED_WIDTH = 1920

    private const val ASSET_HOST = "assets.science.nasa.gov"
    private const val ORIGINAL_PATH = "/content/dam/"
    private const val RESIZED_PATH = "/dynamicimage/assets/"
    private const val MAX_AUTHOR = 80

    /** Asset names NASA uses for stand-in pictures rather than the day's image. */
    private val PLACEHOLDERS = listOf("news-thumbnail", "nasa-logo")

    private val TYPES = mapOf(
        "jpg" to WallpaperType.IMAGE, "jpeg" to WallpaperType.IMAGE, "png" to WallpaperType.IMAGE,
        "webp" to WallpaperType.IMAGE, "gif" to WallpaperType.ANIMATED,
    )

    /**
     * Page [page] (from 1) of the feed, newest post first, with only the fields [parse] reads:
     * a full post carries the explanation and an HTML rendering, about 290 KB a page instead of 18.
     */
    fun url(page: Int, base: HttpUrl = ENDPOINT.toHttpUrl()): HttpUrl = base.newBuilder()
        .addQueryParameter("per_page", PER_PAGE.toString())
        .addQueryParameter("page", page.toString())
        .addQueryParameter("_fields", FIELDS)
        .build()

    private const val FIELDS = "date,title,media_type,hdurl,permalink,copyright,credit"

    /** The wallpapers of one feed page; null when the reply is not a feed page. */
    fun parse(body: String): NasaApodPage? {
        val posts = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonArray ?: return null
        return NasaApodPage(posts.mapNotNull { (it as? JsonObject)?.let(::parsePost) }, posts.size)
    }

    /**
     * The wallpaper of one post: picture days only (`media_type` image), from the full-size
     * `hdurl`, which must be an https JPEG, PNG, WebP or GIF and not a placeholder.
     */
    private fun parsePost(post: JsonObject): Wallpaper? {
        if (post.string("media_type") != "image") return null
        val hd = post.string("hdurl")?.trim()?.takeIf { it.startsWith("https://") }?.toHttpUrlOrNull() ?: return null
        if (PLACEHOLDERS.any { it in hd.encodedPath }) return null
        val extension = hd.pathSegments.lastOrNull().orEmpty().substringAfterLast('.', "").lowercase(Locale.ROOT)
        val type = TYPES[extension] ?: return null
        val date = post.string("date")
        val author = (post.text("copyright") ?: post.text("credit"))?.let {
            if (it.length > MAX_AUTHOR) it.take(MAX_AUTHOR - 1).trimEnd() + "…" else it
        }
        return Wallpaper(
            uri = imageUrl(hd, extension),
            type = type,
            displayMode = WallpaperDisplayModes.CROP,
            title = post.text("title") ?: date,
            source = post.string("permalink")?.takeIf { it.startsWith("https://") },
            author = author,
        )
    }

    /**
     * A JPEG on NASA's asset host goes through its resizer at [RESIZED_WIDTH] wide, which turns
     * originals of several megabytes into a few hundred kilobytes. Anything else is used as it is:
     * the resizer makes PNGs larger than the original and would freeze a GIF.
     */
    private fun imageUrl(hd: HttpUrl, extension: String): String {
        val resizable = hd.host == ASSET_HOST && hd.encodedPath.startsWith(ORIGINAL_PATH) && (extension == "jpg" || extension == "jpeg")
        if (!resizable) return hd.toString()
        return hd.newBuilder()
            .encodedPath(RESIZED_PATH + hd.encodedPath.removePrefix(ORIGINAL_PATH))
            .query(null)
            .addQueryParameter("w", RESIZED_WIDTH.toString())
            .build()
            .toString()
    }

    private fun JsonObject.text(key: String): String? = string(key)?.let(::plainText)?.ifEmpty { null }

    /**
     * [html] as plain text: line breaks become spaces and other tags go without one, so
     * `<a>NASA</a>, <a>ESA</a>` reads `NASA, ESA`; entities are decoded in one pass, white space
     * is collapsed and separators left at either end are dropped.
     */
    private fun plainText(html: String): String {
        val noTags = html.replace(BREAK, " ").replace(TAG, "")
        val decoded = noTags.replace(ENTITY) { m ->
            val (dec, hex, name) = m.destructured
            if (name.isNotEmpty()) return@replace NAMED.getValue(name)
            val code = if (dec.isNotEmpty()) dec.toIntOrNull() else hex.toIntOrNull(16)
            if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else m.value
        }
        return decoded.replace('\u00A0', ' ').replace(SPACE, " ").trim(' ', ',', ';')
    }

    private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val TAG = Regex("<[^>]*>")
    private val ENTITY = Regex("&(?:#([0-9]{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos|nbsp));")
    private val NAMED = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ")
    private val SPACE = Regex("\\s+")

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}

/** The *Pictures* choices of NASA APOD. The parameter stores [param]; anything else reads as [RECENT]. */
enum class NasaApodMode(@param:StringRes val labelRes: Int, val param: String) {
    /** About 100 recent picture days in rotation, newest first. */
    RECENT(R.string.wp_apod_recent, ""),

    /** Only the newest picture day. */
    FOLLOW_DAY(R.string.wp_apod_follow_day, "day"),
    ;

    companion object {
        fun of(params: String): NasaApodMode = if (params.trim().equals(FOLLOW_DAY.param, ignoreCase = true)) FOLLOW_DAY else RECENT
    }
}

/**
 * *NASA APOD*: the picture days of NASA's Astronomy Picture of the Day, newest first, read a page
 * of 25 days at a time up to [MAX_PAGES] pages, with a failure backoff of 1 minute doubling to
 * 6 hours that honours `Retry-After` on 429 and 503.
 *
 * *Recent days* rotates through the list, kept on disk for six hours. *Follow the day* shows only
 * the newest picture day (on a video day, the one before it) and asks again after an hour, so a
 * new day arrives soon after NASA posts it.
 *
 * APOD days come in every shape, and many are square or portrait, so every picture accepts any
 * format: under *Automatic* it is cropped to the screen and *In case of bad ratio/quality* does
 * not skip or reframe it. A *Display mode* chosen in the settings still applies.
 */
class NasaApodProvider(
    private val client: OkHttpClient,
    private val cacheDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val endpoint: HttpUrl = NasaApodApi.ENDPOINT.toHttpUrl(),
) : WallpaperProvider {
    override val id: String = WallpaperProviders.NASA_APOD
    override val updateMode: Int = UpdateMode.TIME_ELAPSED
    override val cacheMillis: Long = 60 * 60_000L

    private val backoff = Backoff(clock)
    private val mutex = Mutex()

    @Serializable
    private class CachedList(val fetchedAt: Long, val items: List<Wallpaper>)

    /** A reply that is not a feed page; [rateLimited] for 429 and 503. */
    private class BadReply(val rateLimited: Boolean, val retryAfterSeconds: Long?) : IOException()

    override suspend fun getWallpapers(event: WallpaperEvent, params: String): List<Wallpaper> {
        val days = when (NasaApodMode.of(params)) {
            NasaApodMode.RECENT -> recentDays(LIST_CACHE_MILLIS)
            NasaApodMode.FOLLOW_DAY -> recentDays(DAY_CACHE_MILLIS).take(1)
        }
        // Set here rather than when parsing, so a list cached by an older version gets it too.
        return days.map { it.copy(anyFormat = true) }
    }

    /** The picture days, newest first, from the disk cache while it is younger than [freshFor]. */
    private suspend fun recentDays(freshFor: Long): List<Wallpaper> = mutex.withLock {
        val cached = readCache()
        // A list from the future (the clock was set back since) is stale, not fresh for good.
        if (cached != null && clock() - cached.fetchedAt in 0 until freshFor) return@withLock cached.items
        if (backoff.isBlocked()) {
            return@withLock cached?.items ?: throw ProviderException(R.string.wallpaper_error_rate_limited)
        }
        val items = try {
            fetch()
        } catch (e: BadReply) {
            backoff.fail(e.retryAfterSeconds)
            return@withLock cached?.items ?: throw ProviderException(
                if (e.rateLimited) R.string.wallpaper_error_rate_limited else R.string.wallpaper_error_server,
                e,
            )
        } catch (e: IOException) {
            backoff.fail()
            return@withLock cached?.items ?: throw ProviderException(R.string.wallpaper_error_network, e)
        }
        backoff.reset()
        if (items.isNotEmpty()) writeCache(CachedList(clock(), items))
        items.ifEmpty { cached?.items.orEmpty() }
    }

    /**
     * Reads pages until one comes back short (the feed's end) or [MAX_PAGES] are read. A failure
     * on the first page is thrown; on a later page the pictures so far are kept.
     */
    private suspend fun fetch(): List<Wallpaper> {
        val out = LinkedHashMap<String, Wallpaper>()
        for (page in 1..MAX_PAGES) {
            val result = try {
                readPage(page)
            } catch (e: IOException) {
                if (page == 1) throw e
                break
            }
            for (w in result.wallpapers) out.putIfAbsent(w.uri, w)
            if (result.posts < NasaApodApi.PER_PAGE) break
        }
        return out.values.toList()
    }

    private suspend fun readPage(page: Int): NasaApodPage {
        val request = Request.Builder().url(NasaApodApi.url(page, endpoint)).build()
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) {
                val limited = response.code == 429 || response.code == 503
                throw BadReply(limited, if (limited) Backoff.parseRetryAfter(response.header("Retry-After")) else null)
            }
            val body = withContext(Dispatchers.IO) { response.body.string() }
            return NasaApodApi.parse(body) ?: throw BadReply(rateLimited = false, retryAfterSeconds = null)
        }
    }

    private val cacheFile: File get() = File(cacheDir, CACHE_FILE)

    private suspend fun readCache(): CachedList? = withContext(Dispatchers.IO) {
        val f = cacheFile
        if (!f.isFile) return@withContext null
        runCatching { AppJson.decodeFromString(CachedList.serializer(), f.readText()) }.getOrNull()
    }

    private suspend fun writeCache(list: CachedList) = withContext(Dispatchers.IO) {
        runCatching {
            cacheDir.mkdirs()
            val f = cacheFile
            val tmp = File(f.path + ".tmp")
            tmp.writeText(AppJson.encodeToString(CachedList.serializer(), list))
            tmp.renameTo(f)
        }
    }

    companion object {
        /** *Recent days* keeps the list for six hours: APOD adds one day at a time. */
        const val LIST_CACHE_MILLIS = 6 * 60 * 60_000L

        /** *Follow the day* keeps it for an hour, so the new day is not hours late. */
        const val DAY_CACHE_MILLIS = 60 * 60_000L

        /** At most this many pages (of 25 days each) per refresh. */
        const val MAX_PAGES = 4

        private const val CACHE_FILE = "nasa-apod.json"
    }
}
