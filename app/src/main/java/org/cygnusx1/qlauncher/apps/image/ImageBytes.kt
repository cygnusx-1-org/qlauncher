/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.apps.image

/** What a picture file is, read from its first bytes. */
object ImageBytes {
    /** The file extension for [bytes] (webp, gif, png or jpg), or null when it is none of them. */
    fun extension(bytes: ByteArray): String? = when {
        isWebP(bytes) -> "webp"
        bytes.startsWith(GIF87) || bytes.startsWith(GIF89) -> "gif"
        bytes.startsWith(PNG) -> "png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte() -> "jpg"
        else -> null
    }

    /** The MIME type for [bytes], or null. */
    fun mimeType(bytes: ByteArray): String? = when (extension(bytes)) {
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "png" -> "image/png"
        "jpg" -> "image/jpeg"
        else -> null
    }

    /**
     * Whether [bytes] are an animated picture: a WebP with the animation flag, a GIF with more
     * than one frame, or a PNG with an animation control chunk (APNG).
     */
    fun isAnimated(bytes: ByteArray): Boolean = when (extension(bytes)) {
        "webp" -> hasAnimationFlag(bytes)
        "gif" -> gifFrames(bytes) > 1
        "png" -> hasAnimationControl(bytes)
        else -> false
    }

    /** Whether [bytes], the whole file or at least its first 21 bytes, are an animated WebP. */
    fun isAnimatedWebP(bytes: ByteArray): Boolean = isWebP(bytes) && hasAnimationFlag(bytes)

    /** Whether [bytes], the whole file or as much of its start as reaches the first `IDAT`, are an APNG. */
    fun isApng(bytes: ByteArray): Boolean = bytes.startsWith(PNG) && hasAnimationControl(bytes)

    /**
     * The picture's width and height from the start of its file: a PNG's `IHDR` chunk, or the
     * canvas of a WebP's VP8X chunk (every animated WebP has one). Null for anything else.
     */
    fun dimensions(bytes: ByteArray): Pair<Int, Int>? = when {
        bytes.startsWith(PNG) && bytes.size >= 24 && String(bytes, 12, 4, Charsets.ISO_8859_1) == "IHDR" ->
            be32(bytes, 16) to be32(bytes, 20)
        isWebP(bytes) && bytes.size >= 30 && bytes.copyOfRange(12, 16).contentEquals(VP8X) ->
            1 + le24(bytes, 24) to 1 + le24(bytes, 27)
        else -> null
    }

    private fun be32(b: ByteArray, i: Int) =
        ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)

    private fun le24(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8) or ((b[i + 2].toInt() and 0xFF) shl 16)

    private fun isWebP(b: ByteArray) = b.size >= 12 && b.startsWith(RIFF) && b.copyOfRange(8, 12).contentEquals(WEBP)

    /** The VP8X chunk's flags carry the animation bit (0x02). */
    private fun hasAnimationFlag(b: ByteArray): Boolean =
        b.size >= 21 && b.copyOfRange(12, 16).contentEquals(VP8X) && (b[20].toInt() and 0x02) != 0

    /** An `acTL` chunk before the first `IDAT`. */
    private fun hasAnimationControl(b: ByteArray): Boolean {
        var i = 8
        while (i + 8 <= b.size) {
            val len = ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or
                ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            val type = String(b, i + 4, 4, Charsets.ISO_8859_1)
            if (type == "acTL") return true
            if (type == "IDAT" || len < 0) return false
            i += 12 + len
        }
        return false
    }

    /** Image descriptors in a GIF, counting no further than 2. */
    private fun gifFrames(b: ByteArray): Int {
        if (b.size < 13) return 0
        var i = 13
        val flags = b[10].toInt() and 0xFF
        if (flags and 0x80 != 0) i += 3 * (1 shl ((flags and 0x07) + 1))       // global colour table
        var frames = 0
        while (i < b.size) {
            when (b[i].toInt() and 0xFF) {
                0x21 -> {                                                    // extension: label, then sub-blocks
                    i += 2
                    i = skipSubBlocks(b, i) ?: return frames
                }
                0x2C -> {                                                    // image descriptor
                    frames++
                    if (frames > 1) return frames
                    if (i + 10 > b.size) return frames
                    val f = b[i + 9].toInt() and 0xFF
                    i += 10
                    if (f and 0x80 != 0) i += 3 * (1 shl ((f and 0x07) + 1))  // local colour table
                    i += 1                                                   // LZW minimum code size
                    i = skipSubBlocks(b, i) ?: return frames
                }
                else -> return frames                                        // 0x3B trailer, or junk
            }
        }
        return frames
    }

    private fun skipSubBlocks(b: ByteArray, start: Int): Int? {
        var i = start
        while (i < b.size) {
            val n = b[i].toInt() and 0xFF
            i += 1
            if (n == 0) return i
            i += n
        }
        return null
    }

    private fun ByteArray.startsWith(prefix: ByteArray) = size >= prefix.size && copyOfRange(0, prefix.size).contentEquals(prefix)

    private val RIFF = "RIFF".toByteArray(Charsets.ISO_8859_1)
    private val WEBP = "WEBP".toByteArray(Charsets.ISO_8859_1)
    private val VP8X = "VP8X".toByteArray(Charsets.ISO_8859_1)
    private val GIF87 = "GIF87a".toByteArray(Charsets.ISO_8859_1)
    private val GIF89 = "GIF89a".toByteArray(Charsets.ISO_8859_1)
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
}
