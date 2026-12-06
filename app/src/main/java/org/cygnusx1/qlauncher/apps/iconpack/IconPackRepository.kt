/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.iconpack

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import android.util.TypedValue
import android.util.Xml
import androidx.core.net.toUri
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.content.IntentCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.cygnusx1.qlauncher.apps.PackageEvent
import org.cygnusx1.qlauncher.apps.PmCompat
import org.cygnusx1.qlauncher.apps.image.ImageBytes
import org.cygnusx1.qlauncher.apps.image.resourceUri
import org.cygnusx1.qlauncher.apps.qicon.QIconArchive
import org.cygnusx1.qlauncher.apps.qicon.QIconFiles
import org.cygnusx1.qlauncher.apps.qicon.QIconFormat
import org.cygnusx1.qlauncher.data.ItemOverrideStore
import org.cygnusx1.qlauncher.data.QIconStyle
import org.cygnusx1.qlauncher.settings.Keys
import org.cygnusx1.qlauncher.settings.SettingsRepository
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** An installed icon pack. */
data class IconPack(
    val packageName: String,
    val label: String,
    val versionCode: Long,
    val versionName: String?,
    /** The pack has a Leanback launcher activity (it was made with TV in mind). */
    val hasLeanbackActivity: Boolean,
)

/** One icon of a pack in the *Change icon* grid: its drawable [name] and resource id in the pack. */
data class PackIcon(val name: String, val resId: Int)

/**
 * Icon packs: discovery, `appfilter.xml` maps (cached in the cache directory per pack and
 * version), drawables, and single icons picked with the pack's own picker or from our grid of its
 * icons.
 *
 * The selected pack is `Keys.Cards.iconPack` (a package name, empty for none).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IconPackRepository internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val overrides: ItemOverrideStore,
    packageEvents: SharedFlow<PackageEvent>,
) {
    private val pm: PackageManager = context.packageManager
    private val cacheDir = File(context.cacheDir, "apps_iconpacks")
    private val iconsDir = File(context.filesDir, "icons")
    private val resources = ConcurrentHashMap<String, Resources>()
    private val filters = ConcurrentHashMap<String, AppFilter>()
    private val loadLock = Mutex()
    private val _packs = MutableStateFlow<List<IconPack>>(emptyList())

    /** Installed icon packs, by label. */
    val packs: StateFlow<List<IconPack>> = _packs.asStateFlow()

    /** The selected pack's map, or null for none (or while it loads, or when it is gone). */
    val selected: StateFlow<AppFilter?> = combine(settings.flow(Keys.Cards.iconPack), _packs) { pkg, packs ->
        packs.firstOrNull { it.packageName == pkg }
    }.distinctUntilChanged()
        .mapLatest { pack -> pack?.let { load(it) } }
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch(Dispatchers.IO) { discover() }
        scope.launch {
            packageEvents.collect { e ->
                e.packageName?.let { resources.remove(it) }
                withContext(Dispatchers.IO) { discover() }
            }
        }
    }

    fun refresh() {
        scope.launch(Dispatchers.IO) { discover() }
    }

    fun find(packageName: String): IconPack? = _packs.value.firstOrNull { it.packageName == packageName }

    /** Selects [packageName] (empty for none) as *Cards › Icon pack*. */
    fun select(packageName: String) = settings.update(Keys.Cards.iconPack, packageName)

    /** The selected pack's drawable for an activity, or null. Call off the main thread. */
    fun iconFor(packageName: String, className: String): Drawable? {
        val filter = selected.value ?: return null
        val name = filter.drawableFor(packageName, className) ?: return null
        return drawable(filter.packPackage, name)
    }

    /**
     * The selected pack's icon for an activity as a resource URI
     * (`android.resource://<pack>/<id>`), which reads the pack's own file for this screen
     * density, unscaled; null when the pack has none. Call off the main thread.
     */
    fun iconUriFor(packageName: String, className: String): Uri? {
        val filter = selected.value ?: return null
        val name = filter.drawableFor(packageName, className) ?: return null
        val res = resourcesOf(filter.packPackage) ?: return null
        val id = resourceId(res, filter.packPackage, name)
        return if (id == 0) null else resourceUri(filter.packPackage, id)
    }

    /**
     * The selected pack's icon for an activity as its file's bytes when that file is an animated
     * picture (WebP, GIF or APNG), so it can be decoded as an animation; null otherwise. Call off
     * the main thread.
     */
    fun animatedIconBytes(packageName: String, className: String): ByteArray? {
        val uri = iconUriFor(packageName, className) ?: return null
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: return null
        return bytes.takeIf(ImageBytes::isAnimated)
    }

    /** True when the selected pack has an icon for this activity (or its package). */
    fun hasIconFor(packageName: String, className: String): Boolean =
        selected.value?.drawableFor(packageName, className) != null

    /** A drawable of [packPackage] by name ([resourceId]). */
    fun drawable(packPackage: String, name: String): Drawable? {
        val res = resourcesOf(packPackage) ?: return null
        val id = resourceId(res, packPackage, name)
        if (id == 0) return null
        return try {
            ResourcesCompat.getDrawable(res, id, null)
        } catch (e: Resources.NotFoundException) {
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "Cannot load $name from $packPackage", e)
            null
        }
    }

    /**
     * The id of [packPackage]'s icon [name], a `drawable` or else a `mipmap`, or 0 when it has none.
     * The name is tried lower-cased too: resource names are, but an appfilter may not spell them
     * so (Projectivy Icon Pack's `Kinopoisk` is the drawable `kinopoisk`).
     */
    @Suppress("DiscouragedApi")
    private fun resourceId(res: Resources, packPackage: String, name: String): Int {
        for (n in listOf(name, name.lowercase()).distinct()) {
            for (type in ICON_TYPES) {
                val id = res.getIdentifier(n, type, packPackage)
                if (id != 0) return id
            }
        }
        return 0
    }

    /**
     * The icons of [packPackage] for the *Change icon* grid, in [AppFilterParser.pickerOrder]:
     * every drawable its appfilter names, the one it gives the activity [component] first. Names
     * the pack has no drawable for are left out. Call off the main thread.
     */
    fun pickerIcons(packPackage: String, component: ComponentName?): List<PackIcon> {
        val res = resourcesOf(packPackage) ?: return emptyList()
        val builder = read(packPackage) ?: return emptyList()
        val first = component?.let { builder.build(packPackage, 0).drawableFor(it.packageName, it.className) }
        return AppFilterParser.pickerOrder(builder.drawableNames, first)
            .mapNotNull { name -> resourceId(res, packPackage, name).takeIf { it != 0 }?.let { PackIcon(name, it) } }
            // `Kinopoisk` and `kinopoisk` are one drawable: list it once.
            .distinctBy { it.resId }
    }

    /** The parsed map of [pack], from the cache when it is current. */
    suspend fun load(pack: IconPack): AppFilter? = withContext(Dispatchers.IO) {
        loadLock.withLock {
            val key = "${pack.packageName}@${pack.versionCode}"
            filters[key]?.let { return@withLock it }
            val cacheFile = File(cacheDir, "${pack.packageName}@${pack.versionCode}.tsv")
            val fromCache = if (cacheFile.isFile) {
                runCatching { AppFilter.deserialize(pack.packageName, pack.versionCode, cacheFile.readText()) }.getOrNull()
            } else {
                null
            }
            val filter = fromCache ?: parse(pack)?.also { writeCache(pack, cacheFile, it) }
            filter?.also { filters[key] = it }
        }
    }

    private fun writeCache(pack: IconPack, file: File, filter: AppFilter) {
        runCatching {
            cacheDir.mkdirs()
            cacheDir.listFiles { f -> f.name.startsWith("${pack.packageName}@") }?.forEach { it.delete() }
            val tmp = File(cacheDir, file.name + ".tmp")
            tmp.writeText(filter.serialize())
            tmp.renameTo(file)
        }.onFailure { Log.w(TAG, "Cannot cache ${pack.packageName}", it) }
    }

    private fun parse(pack: IconPack): AppFilter? = read(pack.packageName)?.build(pack.packageName, pack.versionCode)

    /** Reads [pkg]'s `xml/appfilter` resource, else its `assets/appfilter.xml`; null when [pkg] is gone. */
    private fun read(pkg: String): AppFilterParser.Builder? {
        val builder = AppFilterParser.Builder()
        val res = resourcesOf(pkg) ?: return null
        @Suppress("DiscouragedApi")
        val id = res.getIdentifier("appfilter", "xml", pkg)
        if (id != 0) {
            runCatching {
                val parser = res.getXml(id)
                try {
                    AppFilterParser.parse(parser, builder)
                } finally {
                    parser.close()
                }
            }.onFailure { Log.w(TAG, "Bad appfilter resource in $pkg", it) }
        }
        if (builder.isEmpty) {
            runCatching {
                context.createPackageContext(pkg, 0).assets.open("appfilter.xml").use { stream ->
                    val parser = Xml.newPullParser()
                    parser.setInput(stream, null)
                    AppFilterParser.parse(parser, builder)
                }
            }
        }
        return builder
    }

    private fun resourcesOf(pkg: String): Resources? = resources[pkg] ?: try {
        pm.getResourcesForApplication(pkg).also { resources[pkg] = it }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    private fun discover() {
        val found = PmCompat.queryActivities(pm, Intent(ACTION_PICK_ICON))
            .mapNotNull { it.activityInfo?.packageName }
            .distinct()
            .mapNotNull { pkg -> describe(pkg) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        _packs.value = found
    }

    private fun describe(pkg: String): IconPack? {
        val res = resourcesOf(pkg) ?: return null
        @Suppress("DiscouragedApi")
        val hasFilter = res.getIdentifier("appfilter", "xml", pkg) != 0
        @Suppress("DiscouragedApi")
        val boolId = res.getIdentifier("config_iconpack", "bool", pkg)
        val flagged = boolId != 0 && runCatching { res.getBoolean(boolId) }.getOrDefault(false)
        val inAssets = !hasFilter && !flagged && runCatching {
            context.createPackageContext(pkg, 0).assets.list("")?.contains("appfilter.xml") == true
        }.getOrDefault(false)
        if (!hasFilter && !flagged && !inAssets) return null
        val info = PmCompat.packageInfo(pm, pkg) ?: return null
        val label = info.applicationInfo?.loadLabel(pm)?.toString() ?: pkg
        return IconPack(
            packageName = pkg,
            label = label,
            versionCode = PmCompat.versionCode(info),
            versionName = info.versionName,
            hasLeanbackActivity = pm.getLeanbackLaunchIntentForPackage(pkg) != null,
        )
    }

    // --- A single icon from a pack: its picker, or our grid of its icons -----------------------

    /**
     * Stores the icon a pack's picker returned as the custom icon of [itemKey]. The picture's own
     * bytes are kept when the pack points at them (a resource, or a file link like Glow
     * Reflections returns), so an animated WebP, GIF or APNG stays animated; a bare bitmap is
     * stored as a PNG.
     */
    suspend fun savePickedIcon(itemKey: String, result: Intent?): Boolean = withContext(Dispatchers.IO) {
        val picked = result?.let(::pictureFrom) ?: return@withContext false
        when (picked) {
            is Picked.Bytes -> storeIcon(itemKey, OWN_PREFIX, picked.extension) { file -> file.writeBytes(picked.bytes) }
                ?.let { uri -> setStored(itemKey, uri) } ?: false
            is Picked.Image -> saveIcon(itemKey, picked.bitmap)
        }
    }

    /**
     * Stores [packPackage]'s icon [name] (picked in the *Change icon* grid) as the custom icon of
     * [itemKey]. A picture file is copied as it is, so an animated WebP (Glow Reflections') keeps
     * playing on the card, as in Projectivy; a drawable made in XML is drawn to a PNG.
     */
    suspend fun savePackIcon(itemKey: String, packPackage: String, name: String): Boolean = withContext(Dispatchers.IO) {
        copyPackIcon(itemKey, packPackage, name)?.let { uri -> return@withContext setStored(itemKey, uri) }
        val bitmap = drawable(packPackage, name)?.let(::bitmapOf) ?: return@withContext false
        saveIcon(itemKey, bitmap)
    }

    /** Our copy of [packPackage]'s icon [name] when it is a picture file, by URI; null for an XML drawable or one that cannot be read. */
    private fun copyPackIcon(itemKey: String, packPackage: String, name: String): String? {
        val res = resourcesOf(packPackage) ?: return null
        val id = resourceId(res, packPackage, name).takeIf { it != 0 } ?: return null
        val path = runCatching { TypedValue().also { res.getValue(id, it, true) }.string?.toString() }.getOrNull() ?: return null
        val extension = path.substringAfterLast('.', "").lowercase().takeIf { it in PICTURE_EXTENSIONS } ?: return null
        return storeIcon(itemKey, OWN_PREFIX, extension) { file ->
            res.openRawResource(id).use { input -> file.outputStream().use { input.copyTo(it) } }
        }
    }

    private fun saveIcon(itemKey: String, bitmap: Bitmap): Boolean {
        val uri = storeIcon(itemKey, bitmap) ?: return false
        return setStored(itemKey, uri)
    }

    /** Makes [uri], a new file of ours, [itemKey]'s custom icon. */
    private fun setStored(itemKey: String, uri: String): Boolean {
        overrides.update(itemKey) { it.copy(iconUri = uri, iconStyle = null) }
        return true
    }

    private sealed interface Picked {
        class Bytes(val bytes: ByteArray, val extension: String) : Picked
        class Image(val bitmap: Bitmap) : Picked
    }

    /**
     * Sets [itemKey]'s custom icon to [uri] (a picture, or null for none: the menu's *Reset*),
     * deleting our copy of the icon it replaces.
     */
    fun setIcon(itemKey: String, uri: String?) {
        val current = overrides[itemKey]?.iconUri
        overrides.update(itemKey) { it.copy(iconUri = uri, iconStyle = styleFor(uri, it.iconStyle)) }
        if (current != null && current != uri) scope.launch(Dispatchers.IO) { deleteOwnIcon(current) }
    }

    /** Removes [itemKey]'s custom icon, deleting our copy of it. */
    fun resetIcon(itemKey: String) = setIcon(itemKey, null)

    /**
     * The picture a pack's picker returned, looked for in Projectivy's order: the shortcut-icon
     * resource (the ADW protocol's), the `icon` bitmap, then a stream or data link.
     */
    @Suppress("DEPRECATION")
    private fun pictureFrom(data: Intent): Picked? {
        IntentCompat.getParcelableExtra(data, Intent.EXTRA_SHORTCUT_ICON_RESOURCE, Intent.ShortcutIconResource::class.java)?.let { res ->
            resourcePicture(res)?.let { return it }
        }
        IntentCompat.getParcelableExtra(data, "icon", Bitmap::class.java)?.let { return Picked.Image(it) }
        val link = IntentCompat.getParcelableExtra(data, Intent.EXTRA_STREAM, Uri::class.java) ?: data.data ?: return null
        return runCatching { context.contentResolver.openInputStream(link)?.use { it.readBytes() } }
            .onFailure { Log.w(TAG, "Cannot read the picked icon $link", it) }
            .getOrNull()?.let(::bytesPicture)
    }

    /** A pack resource: its own file when that is a picture, else the drawable drawn to a bitmap. */
    private fun resourcePicture(res: Intent.ShortcutIconResource): Picked? {
        val r = resourcesOf(res.packageName) ?: return null
        @Suppress("DiscouragedApi")
        val id = r.getIdentifier(res.resourceName, null, null)
        if (id == 0) return null
        runCatching { r.openRawResource(id).use { it.readBytes() } }.getOrNull()?.let(::bytesPicture)?.let { return it }
        val d = runCatching { ResourcesCompat.getDrawable(r, id, null) }.getOrNull() ?: return null
        return Picked.Image(bitmapOf(d))
    }

    /** [d] drawn at its own size (256 px for a side it has none of). */
    private fun bitmapOf(d: Drawable): Bitmap {
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: 256
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: 256
        return d.toBitmap(w, h)
    }

    private fun bytesPicture(bytes: ByteArray): Picked? = ImageBytes.extension(bytes)?.let { Picked.Bytes(bytes, it) }

    /**
     * Stores a copy of [source] (an icon set's PNG or `.qicon` file) as the custom icon of
     * [itemKey], so it is backed up and outlives the set. A `.qicon` replacing another keeps the
     * card's style (the same app in another style of the set); anything else drops it.
     */
    suspend fun saveIconFile(itemKey: String, source: File): Boolean = withContext(Dispatchers.IO) {
        val ext = if (QIconArchive.isQIconName(source.name)) QIconFormat.EXTENSION else "png"
        val uri = storeIcon(itemKey, SET_PREFIX, ext) { file -> source.copyTo(file, overwrite = true) } ?: return@withContext false
        overrides.update(itemKey) { it.copy(iconUri = uri, iconStyle = styleFor(uri, it.iconStyle)) }
        true
    }

    /** The card style to keep with a new icon [uri]: only a `.qicon` has one. */
    private fun styleFor(uri: String?, current: QIconStyle?): QIconStyle? = current?.takeIf { QIconFiles.isQIcon(uri) }

    private fun storeIcon(itemKey: String, bitmap: Bitmap): String? =
        storeIcon(itemKey, OWN_PREFIX, "png") { file -> file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    /**
     * Writes a new file of ours with [write], deletes the item's previous one, and returns its URI.
     * [prefix] tells an icon set's icons ([SET_PREFIX]) from the rest, for [resetSetIcons].
     */
    private fun storeIcon(itemKey: String, prefix: String, extension: String, write: (File) -> Unit): String? = runCatching {
        iconsDir.mkdirs()
        val name = "$prefix${sha1(itemKey).take(16)}_${System.currentTimeMillis()}.$extension"
        val file = File(iconsDir, name)
        write(file)
        overrides[itemKey]?.iconUri?.let(::deleteOwnIcon)
        Uri.fromFile(file).toString()
    }.onFailure { Log.w(TAG, "Cannot store the icon of $itemKey", it) }.getOrNull()

    /**
     * *Icon set › Reset icons*: every card whose icon is one an icon set put there goes back to
     * its own image. A card given another icon since is left alone. Returns how many were reset.
     *
     * [isSetCopy] recognises the icon-set copies saved before they had their own prefix: those
     * are named like a pack's icon, but are byte for byte a file of the set.
     */
    suspend fun resetSetIcons(isSetCopy: (File) -> Boolean): Int = withContext(Dispatchers.IO) {
        val keys = overrides.overrides.value.filterValues { o ->
            val file = ownFile(o.iconUri) ?: return@filterValues false
            file.name.startsWith(SET_PREFIX) || (file.name.startsWith(OWN_PREFIX) && isSetCopy(file))
        }.keys
        keys.forEach(::resetIcon)
        keys.size
    }

    private fun deleteOwnIcon(uri: String) {
        val file = ownFile(uri) ?: return
        if (file.name.startsWith(OWN_PREFIX) || file.name.startsWith(SET_PREFIX)) file.delete()
    }

    /** The file of a `file:` URI in our icons folder, or null. */
    private fun ownFile(uri: String?): File? {
        val path = uri?.toUri()?.takeIf { it.scheme == "file" }?.path ?: return null
        val file = File(path)
        return file.takeIf { it.parentFile?.canonicalPath == iconsDir.canonicalPath }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        /** The ADW icon-pack action: packs answer it, and it starts a pack's own icon picker. */
        const val ACTION_PICK_ICON = "org.adw.launcher.icons.ACTION_PICK_ICON"
        private const val TAG = "QLIconPacks"

        /** Where a pack's icon is looked for by name, in this order. */
        private val ICON_TYPES = listOf("drawable", "mipmap")

        /** A pack's icon files that are copied whole when picked; anything else (XML) is drawn. */
        private val PICTURE_EXTENSIONS = setOf("png", "webp", "jpg", "jpeg", "gif")

        /** Our copies of icons picked from a pack. */
        private const val OWN_PREFIX = "app_"

        /** Our copies of icons from an icon set ([saveIconFile]). */
        private const val SET_PREFIX = "set_"

        /**
         * Whether [uri] is our copy of an icon set's icon, which is drawn with no card behind it
         * (a `.qicon` icon may ask for its background instead).
         */
        fun isSetIcon(uri: String?): Boolean =
            uri != null && uri.startsWith("file:") && uri.substringAfterLast('/').startsWith(SET_PREFIX)
    }
}

/**
 * Starts an icon pack's own picker (input: the pack's package) and returns its result intent,
 * or null when cancelled. Hand the result to [IconPackRepository.savePickedIcon].
 */
class PickIconFromPack : ActivityResultContract<String, Intent?>() {
    override fun createIntent(context: Context, input: String): Intent =
        Intent(IconPackRepository.ACTION_PICK_ICON).setPackage(input)

    override fun parseResult(resultCode: Int, intent: Intent?): Intent? =
        intent.takeIf { resultCode == Activity.RESULT_OK }
}
