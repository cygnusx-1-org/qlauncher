/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps

import android.util.Xml
import org.cygnusx1.qlauncher.apps.qicon.QIconArchive
import org.cygnusx1.qlauncher.apps.qicon.QIconFiles
import org.cygnusx1.qlauncher.apps.qicon.QIconFormat
import org.cygnusx1.qlauncher.apps.qicon.QIconFormatException
import org.cygnusx1.qlauncher.apps.qicon.QIconLayout
import org.cygnusx1.qlauncher.apps.qicon.QIconShadow
import org.cygnusx1.qlauncher.apps.qicon.QIconSpec
import org.cygnusx1.qlauncher.apps.qicon.resolve
import org.cygnusx1.qlauncher.data.QIconStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.StringReader
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class QIconFormatTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun parse(xml: String): QIconSpec {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml.trimIndent()))
        return QIconFormat.parse(parser)
    }

    private val full = """
        <?xml version="1.0" encoding="utf-8"?>
        <qicon version="1" layout="row">
            <background color="#212D41" bottom-color="#101010" />
            <logo src="logo.png" size="0.5" shadow="#80000000" shadow-blur="0.08" shadow-y="0.01" />
            <future-element with="anything"><nested /></future-element>
            <text font="Fira Sans" weight="800" size="0.2" gap="0.1" color="#EEE">
                <word>Electric</word>
                <word color="#8000D4FF">Eel</word>
            </text>
            <presets default="Mark">
                <preset name="Clear" transparent="true" logo-scale="125%" text-scale="0.9" gap-scale="0%" />
                <preset name="Mark" text="off" background="#000000" text-color="#FF0000" shadow="off" font="Inter" weight="800">
                    <word index="2" color="#00FF00" />
                </preset>
                <unknown />
            </presets>
        </qicon>
    """

    @Test
    fun readsEverything() {
        val s = parse(full)
        assertEquals(QIconLayout.Row, s.layout)
        assertEquals(0xFF212D41.toInt(), s.background)
        assertEquals(0xFF101010.toInt(), s.bottomColor)
        assertFalse("a background colour means opaque unless it says otherwise", s.transparent)
        assertEquals("logo.png", s.logo?.src)
        assertEquals(0.5f, s.logo?.size)
        assertEquals(QIconShadow(0x80000000.toInt(), 0.08f, 0.01f), s.logo?.shadow)
        val t = s.text!!
        assertEquals("Fira Sans", t.font)
        assertEquals(800, t.weight)
        assertEquals(0.2f, t.size)
        assertEquals(0.1f, t.gap)
        assertEquals(0xFFEEEEEE.toInt(), t.color)
        assertEquals(listOf("Electric", "Eel"), t.words.map { it.text })
        assertNull(t.words[0].color)
        assertEquals(0x8000D4FF.toInt(), t.words[1].color)
        assertEquals(listOf("Clear", "Mark"), s.presets.map { it.name })
        assertEquals("Mark", s.defaultPreset)
        assertEquals(s.presets[1].style, s.defaultStyle)
        assertEquals(QIconStyle(transparent = true, logoScale = 125, textScale = 90, gapScale = 0), s.presets[0].style)
        assertEquals(
            QIconStyle(
                showText = false, background = 0xFF000000.toInt(), textColor = 0xFFFF0000.toInt(), wordColors = mapOf(1 to 0xFF00FF00.toInt()),
                shadow = false, font = "Inter", fontWeight = 800,
            ),
            s.presets[1].style,
        )
    }

    @Test
    fun defaults() {
        val s = parse("""<qicon><logo src="a.png" /></qicon>""")
        assertEquals(QIconLayout.Auto, s.layout)
        assertNull(s.background)
        assertTrue("no background colour means transparent", s.transparent)
        assertEquals(0.6f, s.logo?.size)
        assertNull(s.text)
        assertTrue(s.presets.isEmpty())
    }

    @Test
    fun presetNamesInTheAppsLanguage() {
        val s = parse(
            """
            <qicon><logo src="a.png" />
                <presets default="Logo">
                    <preset name="Logo" text="off">
                        <name lang="de">Logo-DE</name>
                        <name lang="pt-BR">Logo-BR</name>
                        <name lang="pt_PT">Logo-PT</name>
                        <name lang="he">Logo-HE</name>
                        <name lang="id">Logo-ID</name>
                        <name lang="zh">Logo-Hans</name>
                        <name lang="zh-TW">Logo-Hant</name>
                    </preset>
                </presets>
            </qicon>
            """,
        )
        val p = s.presets.single()
        assertEquals("Logo", p.name)
        assertEquals("Logo", s.defaultPreset)
        assertEquals(QIconStyle(showText = false), p.style)
        assertEquals("Logo-DE", p.label(Locale.GERMANY))
        assertEquals("Logo-DE", p.label(Locale.forLanguageTag("de-AT")))
        assertEquals("Logo-BR", p.label(Locale.forLanguageTag("pt-BR")))
        assertEquals("Logo-PT", p.label(Locale.forLanguageTag("pt-PT")))
        assertEquals("no name for Portuguese without a region", "Logo", p.label(Locale.forLanguageTag("pt")))
        // Android still reports Hebrew as iw and Indonesian as in.
        assertEquals("Logo-HE", p.label(Locale("iw")))
        assertEquals("Logo-ID", p.label(Locale("in", "ID")))
        assertEquals("Logo-Hans", p.label(Locale.forLanguageTag("zh-CN")))
        assertEquals("Logo-Hant", p.label(Locale.forLanguageTag("zh-TW")))
        assertEquals("Logo-Hant", p.label(Locale.forLanguageTag("zh-Hant")))
        assertEquals("Logo", p.label(Locale.ENGLISH))
    }

    @Test
    fun languageTags() {
        assertEquals("pt-br", QIconFormat.languageTag("pt_BR"))
        assertEquals("he-il", QIconFormat.languageTag("iw-IL"))
        assertEquals("ro", QIconFormat.languageTag("mo"))
        assertEquals("es-419", QIconFormat.languageTag("es-419"))
        assertNull(QIconFormat.languageTag(""))
        assertNull(QIconFormat.languageTag("english!"))
        assertNull(QIconFormat.languageTag("e"))
    }

    @Test
    fun plainTextIsOneWordPerSpace() {
        val s = parse("""<qicon><text color="#123456">  Electric   Eel </text></qicon>""")
        assertEquals(listOf("Electric", "Eel"), s.text?.words?.map { it.text })
        assertNull(s.logo)
    }

    @Test
    fun aCardWithNoStyleShowsTheDefaultPreset() {
        val s = parse(full)
        assertFalse("Mark hides the words", s.resolve(null).showText)
        assertEquals(0xFF000000.toInt(), s.resolve(null).background)
        assertNull("a preset's colour is a plain background", s.resolve(null).bottomColor)
        assertNull("Mark has no shadow", s.resolve(null).shadow)
        assertEquals("Inter", s.resolve(null).font)
        assertEquals(800, s.resolve(null).weight)
        // An empty style is the file's own look, not the default preset.
        assertTrue(s.resolve(QIconStyle()).showText)
        val plain = parse(full.replace(" default=\"Mark\"", ""))
        assertNull(plain.defaultPreset)
        assertEquals(QIconStyle(), plain.defaultStyle)
        assertTrue(plain.resolve(null).showText)
    }

    @Test
    fun cardChoicesOverTheFile() {
        val s = parse(full.replace(" default=\"Mark\"", ""))
        val own = s.resolve(null)
        assertEquals(listOf(0xFFEEEEEE.toInt(), 0x8000D4FF.toInt()), own.wordColors)
        assertEquals(0xFF101010.toInt(), own.bottomColor)
        assertEquals(s.logo?.shadow, own.shadow)
        assertEquals("Fira Sans", own.font)
        assertEquals(800, own.weight)
        assertNull(s.resolve(QIconStyle(shadow = false)).shadow)
        assertEquals(0.5f, own.logoSize)
        assertTrue(own.showText)
        // A colour for every word, then one word of its own on top.
        val all = s.resolve(QIconStyle(textColor = 0xFF111111.toInt(), wordColors = mapOf(0 to 0xFF222222.toInt())))
        assertEquals(listOf(0xFF222222.toInt(), 0xFF111111.toInt()), all.wordColors)
        val scaled = s.resolve(QIconStyle(logoScale = 150, textScale = 50, showText = false, transparent = true))
        assertEquals(0.75f, scaled.logoSize, 1e-6f)
        assertEquals(0.1f, scaled.textSize, 1e-6f)
        assertFalse(scaled.showText)
        assertTrue(scaled.transparent)
        // Scales are kept within what a card offers; a logo never outgrows the card.
        assertEquals(1f, s.resolve(QIconStyle(logoScale = 1000)).logoSize, 1e-6f)
        assertEquals(0f, s.resolve(s.presets[0].style).gap, 1e-6f)
    }

    @Test
    fun colours() {
        assertEquals(0xFFFFFFFF.toInt(), QIconFormat.parseColor("#FFF"))
        assertEquals(0xFF00D4FF.toInt(), QIconFormat.parseColor(" #00d4ff "))
        assertEquals(0x8000D4FF.toInt(), QIconFormat.parseColor("#8000D4FF"))
        listOf("00D4FF", "#00D4F", "#GG0000", "#", "red").forEach { bad ->
            assertThrows(bad, QIconFormatException::class.java) { QIconFormat.parseColor(bad) }
        }
    }

    @Test
    fun scales() {
        assertEquals(125, QIconFormat.parseScale("125%"))
        assertEquals(125, QIconFormat.parseScale("1.25"))
        assertEquals(QIconStyle.MAX_SCALE, QIconFormat.parseScale("900%"))
        assertEquals(QIconStyle.MIN_SCALE, QIconFormat.parseScale("1%"))
        assertEquals(0, QIconFormat.parseScale("0%", minimum = 0))
        assertThrows(QIconFormatException::class.java) { QIconFormat.parseScale("big") }
    }

    @Test
    fun mistakesAreErrors() {
        listOf(
            """<icon><logo src="a.png" /></icon>""",
            """<qicon />""",
            """<qicon><text>   </text></qicon>""",
            """<qicon layout="diagonal"><logo src="a.png" /></qicon>""",
            """<qicon><logo /></qicon>""",
            """<qicon><logo src="a.png" size="2" /></qicon>""",
            """<qicon><logo src="a.png" size="big" /></qicon>""",
            """<qicon><text weight="950">A</text></qicon>""",
            """<qicon><background color="blue" /><logo src="a.png" /></qicon>""",
            """<qicon><background bottom-color="#000" /><logo src="a.png" /></qicon>""",
            """<qicon><logo src="a.png" shadow="#000" shadow-blur="1" /></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset name="x" weight="bold" /></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset name="x"><name>X</name></preset></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset name="x"><name lang="de"> </name></preset></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset name="x"><name lang="!!">X</name></preset></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset /></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset name="x" text="maybe" /></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset name="x"><word color="#FFF" /></preset></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets default="y"><preset name="x" /></presets></qicon>""",
            """<qicon><logo src="a.png" /><presets><preset name="x" /><preset name="x" text="off" /></presets></qicon>""",
        ).forEach { xml -> assertThrows(xml, QIconFormatException::class.java) { parse(xml) } }
    }

    private fun archive(name: String, entries: Map<String, ByteArray>): File {
        val f = tmp.newFile(name)
        ZipOutputStream(f.outputStream()).use { zip ->
            entries.forEach { (n, bytes) ->
                zip.putNextEntry(ZipEntry(n))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return f
    }

    @Test
    fun readsTheArchive() {
        val xml = """<qicon><logo src="art/logo.png" /><text font="Font.TTF">Hi</text></qicon>""".toByteArray()
        val f = archive("ok.qicon", mapOf("icon.xml" to xml, "art/logo.png" to byteArrayOf(1, 2, 3), "Font.TTF" to byteArrayOf(4, 5)))
        val pkg = QIconArchive.read(f)
        assertEquals(listOf<Byte>(1, 2, 3), pkg.logo?.toList())
        assertEquals(listOf("Font.TTF"), pkg.fonts.keys.toList())
        assertEquals(listOf<Byte>(4, 5), pkg.fonts["Font.TTF"]?.toList())
        assertEquals(pkg.spec, QIconArchive.cachedSpec(f))
    }

    @Test
    fun presetFontFilesAreRead() {
        val xml = """<qicon><text font="A.ttf">Hi</text><presets><preset name="b" font="B.otf" /><preset name="c" font="Inter" /></presets></qicon>""".toByteArray()
        val pkg = QIconArchive.read(archive("presetfonts.qicon", mapOf("icon.xml" to xml, "A.ttf" to byteArrayOf(1), "B.otf" to byteArrayOf(2))))
        assertEquals(setOf("A.ttf", "B.otf"), pkg.fonts.keys)
        val missing = """<qicon><text>Hi</text><presets><preset name="b" font="Gone.otf" /></presets></qicon>""".toByteArray()
        assertThrows(QIconFormatException::class.java) { QIconArchive.read(archive("missingfont.qicon", mapOf("icon.xml" to missing))) }
    }

    @Test
    fun aFontFamilyIsNotAFile() {
        val xml = """<qicon><text font="Fira Sans">Hi</text></qicon>""".toByteArray()
        val pkg = QIconArchive.read(archive("family.qicon", mapOf("icon.xml" to xml)))
        assertTrue(pkg.fonts.isEmpty())
    }

    @Test
    fun brokenArchives() {
        val missingLogo = archive("nologo.qicon", mapOf("icon.xml" to """<qicon><logo src="logo.png" /></qicon>""".toByteArray()))
        assertThrows(QIconFormatException::class.java) { QIconArchive.read(missingLogo) }
        assertThrows(QIconFormatException::class.java) { QIconArchive.read(archive("noxml.qicon", mapOf("logo.png" to byteArrayOf(1)))) }
        val notZip = tmp.newFile("text.qicon").apply { writeText("not a zip") }
        assertThrows(QIconFormatException::class.java) { QIconArchive.read(notZip) }
        assertNull("unreadable files are cached as unreadable, not thrown", QIconArchive.cachedSpec(notZip))
    }

    @Test
    fun cardIconUris() {
        assertEquals("/data/icons/set_1.qicon", QIconFiles.fileOf("file:///data/icons/set_1.qicon")?.path)
        assertEquals("/data/icons/set 1.QICON", QIconFiles.fileOf("file:///data/icons/set%201.QICON")?.path)
        assertNull(QIconFiles.fileOf("file:///data/icons/set_1.png"))
        assertNull(QIconFiles.fileOf("content://media/1.qicon"))
        assertNull(QIconFiles.fileOf(null))
    }
}
