package com.nuvio.app.features.settings

import com.nuvio.app.features.settings.FrameGenerationMethod.Dlss
import com.nuvio.app.features.settings.FrameGenerationMethod.VfgHigh
import com.nuvio.app.features.settings.FrameGenerationMethod.VfgLow
import com.nuvio.app.features.settings.FrameGenerationMethod.VfgMedium
import kotlin.test.Test
import kotlin.test.assertEquals

class FrameGenerationSettingsTest {
    private val vfg = listOf(VfgLow, VfgMedium, VfgHigh)

    @Test
    fun `never chosen prefers VFG Medium and falls back to DLSS`() {
        assertEquals(VfgMedium, effectiveFrameGenerationMethod(null, vfg + Dlss))
        assertEquals(Dlss, effectiveFrameGenerationMethod(null, listOf(Dlss)))
    }

    @Test
    fun `a choice is kept while its files are installed`() {
        assertEquals(Dlss, effectiveFrameGenerationMethod(Dlss, vfg + Dlss))
        assertEquals(VfgHigh, effectiveFrameGenerationMethod(VfgHigh, vfg))
        assertEquals(VfgMedium, effectiveFrameGenerationMethod(Dlss, vfg))
        assertEquals(Dlss, effectiveFrameGenerationMethod(VfgHigh, listOf(Dlss)))
    }

    @Test
    fun `ids match the native player and controls js`() {
        assertEquals(listOf(0, 1, 2, 3), listOf(Dlss, VfgLow, VfgMedium, VfgHigh).map { it.id })
    }
}
