/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.image

import org.cygnusx1.qlauncher.apps.image.FrameSequenceDecoder.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameSequenceDecoderTest {
    private fun ascii(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())

    private fun be32(v: Int) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

    /** A WebP whose first chunk is VP8X with [flags]. */
    private fun webp(flags: Int): ByteArray {
        val payload = ByteArray(10).also { it[0] = flags.toByte() }
        val body = ascii("WEBP") + ascii("VP8X") + le32(payload.size) + payload
        return ascii("RIFF") + le32(body.size) + body
    }

    private fun pngChunk(type: String, data: ByteArray) = be32(data.size) + ascii(type) + data + ByteArray(4)

    private fun png(vararg chunks: String): ByteArray {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        return chunks.fold(sig + pngChunk("IHDR", ByteArray(13))) { acc, t -> acc + pngChunk(t, ByteArray(8)) } + pngChunk("IEND", ByteArray(0))
    }

    @Test
    fun apngPlaysHereOnEveryVersion() {
        for (sdk in listOf(24, 28, 29, 30, 35, 37)) assertEquals(Kind.APNG, FrameSequenceDecoder.kindOf(png("acTL", "IDAT"), sdk))
    }

    @Test
    fun animatedWebpPlaysHereOnlyBelowAndroid10() {
        val animated = webp(0x12)                                     // alpha + animation
        assertEquals(Kind.WEBP, FrameSequenceDecoder.kindOf(animated, 24))
        assertEquals(Kind.WEBP, FrameSequenceDecoder.kindOf(animated, 28))
        assertNull(FrameSequenceDecoder.kindOf(animated, 29))
        assertNull(FrameSequenceDecoder.kindOf(animated, 35))
    }

    @Test
    fun stillPicturesAndGifsGoToTheOtherDecoders() {
        assertNull(FrameSequenceDecoder.kindOf(webp(0x10), 28))       // still WebP with alpha
        assertNull(FrameSequenceDecoder.kindOf(png("IDAT"), 28))
        assertNull(FrameSequenceDecoder.kindOf(png("IDAT", "acTL"), 28))
        assertNull(FrameSequenceDecoder.kindOf(ascii("GIF89a") + ByteArray(20), 28))
        assertNull(FrameSequenceDecoder.kindOf(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()), 28))
        assertNull(FrameSequenceDecoder.kindOf(ByteArray(0), 28))
    }

    @Test
    fun picturesLargerThanTheLimitKeepAndroidsDecoder() {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        fun apng(w: Int, h: Int) = sig + pngChunk("IHDR", be32(w) + be32(h) + ByteArray(5)) + pngChunk("acTL", ByteArray(8)) + pngChunk("IDAT", ByteArray(8))
        assertEquals(Kind.APNG, FrameSequenceDecoder.kindOf(apng(1920, 1080), 30))
        assertEquals(Kind.APNG, FrameSequenceDecoder.kindOf(apng(2000, 1250), 30))   // exactly the limit
        assertNull(FrameSequenceDecoder.kindOf(apng(2001, 1250), 30))
        assertNull(FrameSequenceDecoder.kindOf(apng(3840, 2160), 30))
    }

    @Test
    fun loopLimitCountsPlaysWhereCoilCountsRepeats() {
        assertNull(FrameSequenceDecoder.loopLimit(-2))                // the file's own loop count
        assertEquals(0, FrameSequenceDecoder.loopLimit(-1))           // no limit
        assertEquals(1, FrameSequenceDecoder.loopLimit(0))            // play once
        assertEquals(3, FrameSequenceDecoder.loopLimit(2))
    }
}
