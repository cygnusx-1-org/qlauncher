/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ImageBytesTest {
    private fun ascii(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun be32(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    /** A WebP whose first chunk is [chunk], with [flags] as its first payload byte. */
    private fun webp(chunk: String, flags: Int): ByteArray {
        val payload = ByteArray(10).also { it[0] = flags.toByte() }
        val body = ascii("WEBP") + ascii(chunk) + le32(payload.size) + payload
        return ascii("RIFF") + le32(body.size) + body
    }

    private fun gif(frames: Int, withExtension: Boolean = true): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ascii("GIF89a"))
        out.write(byteArrayOf(1, 0, 1, 0, 0, 0, 0))                                  // 1x1, no global colours
        repeat(frames) {
            if (withExtension) out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0, 10, 0, 0, 0))  // frame delay
            out.write(byteArrayOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0))                   // descriptor, no local colours
            out.write(byteArrayOf(2, 1, 0x44, 0))                                     // LZW size, one data sub-block
        }
        out.write(0x3B)
        return out.toByteArray()
    }

    private fun pngChunk(type: String, data: ByteArray) = be32(data.size) + ascii(type) + data + ByteArray(4)

    private fun png(vararg chunks: String): ByteArray {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        return chunks.fold(sig + pngChunk("IHDR", ByteArray(13))) { acc, t -> acc + pngChunk(t, ByteArray(8)) } + pngChunk("IEND", ByteArray(0))
    }

    @Test
    fun webpWithTheAnimationFlagIsAnimated() {
        assertEquals("webp", ImageBytes.extension(webp("VP8X", 0x02)))
        assertEquals("image/webp", ImageBytes.mimeType(webp("VP8X", 0x02)))
        assertTrue(ImageBytes.isAnimated(webp("VP8X", 0x12)))        // alpha + animation
    }

    @Test
    fun stillWebpIsNot() {
        assertFalse(ImageBytes.isAnimated(webp("VP8X", 0x10)))       // alpha only
        assertFalse(ImageBytes.isAnimated(webp("VP8 ", 0x02)))       // simple lossy: no flags chunk
        assertFalse(ImageBytes.isAnimated(webp("VP8L", 0x02)))
    }

    @Test
    fun gifWithTwoFramesIsAnimated() {
        assertEquals("gif", ImageBytes.extension(gif(2)))
        assertTrue(ImageBytes.isAnimated(gif(2)))
        assertTrue(ImageBytes.isAnimated(gif(3, withExtension = false)))
        assertFalse(ImageBytes.isAnimated(gif(1)))
    }

    @Test
    fun pngWithAnAnimationControlChunkIsAnimated() {
        assertEquals("png", ImageBytes.extension(png("IDAT")))
        assertTrue(ImageBytes.isAnimated(png("acTL", "IDAT")))
        assertFalse(ImageBytes.isAnimated(png("IDAT")))
        assertFalse(ImageBytes.isAnimated(png("IDAT", "acTL")))      // after the image data it is not APNG
    }

    @Test
    fun apngAndAnimatedWebpAreToldFromTheStartOfTheFile() {
        val apng = png("acTL", "IDAT")
        assertTrue(ImageBytes.isApng(apng))
        assertTrue(ImageBytes.isApng(apng.copyOfRange(0, 8 + 25 + 20)))  // up to the end of acTL
        assertFalse(ImageBytes.isApng(apng.copyOfRange(0, 8 + 25)))      // acTL not reached
        assertFalse(ImageBytes.isApng(png("IDAT")))
        assertFalse(ImageBytes.isApng(webp("VP8X", 0x12)))
        assertTrue(ImageBytes.isAnimatedWebP(webp("VP8X", 0x12).copyOfRange(0, 21)))
        assertFalse(ImageBytes.isAnimatedWebP(webp("VP8X", 0x10)))
        assertFalse(ImageBytes.isAnimatedWebP(png("acTL", "IDAT")))
    }

    @Test
    fun dimensionsComeFromThePngHeaderOrTheWebpCanvas() {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val ihdr = be32(1920) + be32(1080) + ByteArray(5)
        assertEquals(1920 to 1080, ImageBytes.dimensions(sig + pngChunk("IHDR", ihdr)))
        // VP8X payload: flags, 3 reserved bytes, then canvas width - 1 and height - 1 in 24-bit little endian.
        val vp8x = byteArrayOf(0x12, 0, 0, 0, 0x3F, 0x01, 0, 0xB3.toByte(), 0, 0)  // 320 x 180
        val body = ascii("WEBP") + ascii("VP8X") + le32(vp8x.size) + vp8x
        assertEquals(320 to 180, ImageBytes.dimensions(ascii("RIFF") + le32(body.size) + body))
        assertNull(ImageBytes.dimensions(webp("VP8L", 0)))
        assertNull(ImageBytes.dimensions(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
    }

    @Test
    fun jpegAndUnknownBytes() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals("jpg", ImageBytes.extension(jpeg))
        assertFalse(ImageBytes.isAnimated(jpeg))
        assertNull(ImageBytes.extension(ascii("<?xml version")))
        assertNull(ImageBytes.extension(ByteArray(0)))
        assertFalse(ImageBytes.isAnimated(ByteArray(3)))
    }
}
