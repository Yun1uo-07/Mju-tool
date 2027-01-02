package com.mju.design.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppAppearanceTest {

    @Test
    fun resolvesPresetsAndNormalizesBounds() {
        val cfg = AppAppearanceConfig(
            presetId = "non_existent_preset",
            themeMode = AppThemeMode.SYSTEM,
            blobIntensity = 99f,
            cardOpacity = -5f
        ).normalized()

        assertEquals(AppThemePresets.DEFAULT_ID, cfg.presetId)
        assertEquals(1f, cfg.blobIntensity, 0.0001f)
        assertEquals(0.35f, cfg.cardOpacity, 0.0001f)
        assertTrue(cfg.resolveDarkTheme(systemDark = true))
        assertFalse(cfg.resolveDarkTheme(systemDark = false))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromCode("dark"))
    }

    @Test
    fun colorMathAndCustomPresetWork() {
        val parsed = AppColorMath.parseHex("#35AE81")
        assertEquals(0xFF35AE81.toInt(), parsed)
        assertEquals("#35AE81", AppColorMath.formatHex(parsed!!))

        val customCfg = AppAppearanceConfig(
            presetId = AppThemePresets.CUSTOM_ID,
            customBgArgb = 0xFF35AE81.toInt(),
            accentArgb = 0xFF1F7A5A.toInt()
        ).normalized()
        val preset = customCfg.resolvePreset()
        assertEquals(AppThemePresets.CUSTOM_ID, preset.id)
        assertEquals(3, preset.lightBgStops.size)
        assertEquals(3, preset.darkBgStops.size)
    }

    @Test
    fun navBarStyleDefaultsToTranslucentAndPreservesChoice() {
        val defaultCfg = AppAppearanceConfig().normalized()
        assertEquals(NavBarStyle.TRANSLUCENT, defaultCfg.navBarStyle)
        assertEquals(NavBarStyle.MINIMAL, NavBarStyle.fromCode("minimal"))
        assertEquals(NavBarStyle.SOLID_GLASS, NavBarStyle.fromCode("solid_glass"))
        assertEquals(NavBarStyle.TRANSLUCENT, NavBarStyle.fromCode("unknown"))

        val presetCfg = AppThemePresets.warmPaper.toConfig(
            keepThemeMode = AppThemeMode.LIGHT,
            keepNavBarStyle = NavBarStyle.MINIMAL
        )
        assertEquals(NavBarStyle.MINIMAL, presetCfg.navBarStyle)
        assertEquals(AppThemeMode.LIGHT, presetCfg.themeMode)
    }
}
