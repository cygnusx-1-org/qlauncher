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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppPictureResourceTest {
    @Test
    fun aBannerCardReadsTheBanner() {
        assertEquals(0x7f0d0000, appPictureResource(AppImage.Kind.Banner, bannerResource = 0x7f0d0000, iconResource = 0x7f0d0001))
    }

    @Test
    fun aBannerCardWithoutABannerReadsTheIcon() {
        assertEquals(0x7f0d0001, appPictureResource(AppImage.Kind.Banner, bannerResource = 0, iconResource = 0x7f0d0001))
    }

    @Test
    fun anIconCardReadsTheIconEvenWithABanner() {
        assertEquals(0x7f0d0001, appPictureResource(AppImage.Kind.Icon, bannerResource = 0x7f0d0000, iconResource = 0x7f0d0001))
    }

    @Test
    fun noPictureIsZero() {
        assertEquals(0, appPictureResource(AppImage.Kind.Banner, bannerResource = 0, iconResource = 0))
    }

    @Test
    fun theUriNamesThePackageAndTheResourceId() {
        // As Projectivy builds it, so both read the same file.
        assertEquals("android.resource://com.netflix.ninja/2131558400", resourceUri("com.netflix.ninja", 0x7f0d0000).toString())
    }
}
