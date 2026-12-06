/*
 * QLauncher - an Android TV launcher.
 * Copyright (C) 2026 QLauncher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file for details.
 */
package org.cygnusx1.qlauncher.channels

import android.media.tv.TvInputInfo
import org.cygnusx1.qlauncher.channels.inputs.TvInput
import org.cygnusx1.qlauncher.channels.inputs.TvInputs
import org.junit.Assert.assertEquals
import org.junit.Test

class TvInputSlotsTest {
    private fun input(id: String, label: String, custom: String = label) =
        TvInput(id, custom, TvInputInfo.TYPE_HDMI, isPassthrough = true, packageName = "p", ownLabel = label)

    @Test
    fun fireTvArcInputHasNoSlot() {
        // The Fire TV Stick's only passthrough input.
        val arc = input("com.mediatek.tvinput/.ARCInputService/HW1", "ARC")
        assertEquals(emptyList<TvInput>(), TvInputs.slotted(listOf(arc)))
    }

    @Test
    fun slotsMatchIdOrOwnLabelInSlotOrder() {
        val byLabel = input("com.vendor.tv/.HdmiService/HW7", "HDMI 2")
        val byId = input("com.vendor.tv/.HdmiService/HDMI1/HW5", "Game console")
        val av = input("com.vendor.tv/.AvService/HW9", "av 1")
        assertEquals(listOf(byId, byLabel, av), TvInputs.slotted(listOf(av, byLabel, byId)))
    }

    @Test
    fun customLabelDoesNotPlaceAnInput() {
        val renamed = input("com.vendor.tv/.Service/HW3", "Input 3", custom = "HDMI 3")
        assertEquals(emptyList<TvInput>(), TvInputs.slotted(listOf(renamed)))
    }

    @Test
    fun onlyHardwareInputsAndFirstMatchPerSlot() {
        val tuner = input("com.app/.TunerService", "HDMI 1")
        val first = input("com.vendor.tv/.HdmiService/HW2", "HDMI 1")
        val second = input("com.vendor.tv/.HdmiService/HW3", "HDMI 1")
        assertEquals(listOf(first), TvInputs.slotted(listOf(tuner, first, second)))
    }
}
