package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.ThemeKeyValueStorage
import com.example.ui.theme.ThemePreferenceStore
import com.example.ui.theme.resolveColorScheme
import com.example.ui.theme.resolveSemanticColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeDesignSystemUnitTest {

    private class InMemoryThemeStorage : ThemeKeyValueStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    @Test
    fun defaultsToNavyPlatinumAndSystemAppearance() {
        val storage = InMemoryThemeStorage()
        val store = ThemePreferenceStore(storage)

        assertEquals(AppColorPalette.NAVY_PLATINUM, store.state.value.palette)
        assertEquals(AppThemeMode.SYSTEM, store.state.value.mode)
        assertEquals(AppColorPalette.NAVY_PLATINUM, store.colorPalette.value)
        assertEquals(AppThemeMode.SYSTEM, store.themeMode.value)
    }

    @Test
    fun paletteAndAppearancePersistAcrossAppRestart() {
        val backingStorage = InMemoryThemeStorage()
        val firstSession = ThemePreferenceStore(backingStorage)

        firstSession.setColorPalette(AppColorPalette.MIDNIGHT_EMERALD)
        firstSession.setThemeMode(AppThemeMode.DARK)

        assertEquals(AppColorPalette.MIDNIGHT_EMERALD, firstSession.state.value.palette)
        assertEquals(AppThemeMode.DARK, firstSession.state.value.mode)

        // Simulate cold restart by instantiating a new store backed by the same storage
        val restartedSession = ThemePreferenceStore(backingStorage)
        assertEquals(AppColorPalette.MIDNIGHT_EMERALD, restartedSession.state.value.palette)
        assertEquals(AppThemeMode.DARK, restartedSession.state.value.mode)

        restartedSession.setColorPalette(AppColorPalette.NAVY_PLATINUM)
        restartedSession.setThemeMode(AppThemeMode.LIGHT)

        val thirdSession = ThemePreferenceStore(backingStorage)
        assertEquals(AppColorPalette.NAVY_PLATINUM, thirdSession.state.value.palette)
        assertEquals(AppThemeMode.LIGHT, thirdSession.state.value.mode)
    }

    @Test
    fun corruptStoredPreferencesSafelyFallBackToDefaults() {
        val storage = InMemoryThemeStorage().apply {
            putString(ThemePreferenceStore.KEY_COLOR_PALETTE, "UNKNOWN_PALETTE")
            putString(ThemePreferenceStore.KEY_THEME_MODE, "INVALID_MODE")
        }
        val store = ThemePreferenceStore(storage)

        assertEquals(AppColorPalette.NAVY_PLATINUM, store.state.value.palette)
        assertEquals(AppThemeMode.SYSTEM, store.state.value.mode)
    }

    @Test
    fun toggleLightDarkSwitchesExplicitlyAndPersists() {
        val storage = InMemoryThemeStorage()
        val store = ThemePreferenceStore(storage)

        store.toggleLightDark(currentlyDark = false)
        assertEquals(AppThemeMode.DARK, store.themeMode.value)

        store.toggleLightDark(currentlyDark = true)
        assertEquals(AppThemeMode.LIGHT, store.themeMode.value)

        val restarted = ThemePreferenceStore(storage)
        assertEquals(AppThemeMode.LIGHT, restarted.themeMode.value)
    }

    @Test
    fun navyPlatinumLightExactPaletteTokensMatchSpec() {
        val scheme = resolveColorScheme(AppColorPalette.NAVY_PLATINUM, darkTheme = false)
        val semantic = resolveSemanticColors(AppColorPalette.NAVY_PLATINUM, darkTheme = false)

        assertEquals(0xFFF5F7FA.toInt(), scheme.background.toArgb())
        assertEquals(0xFFFFFFFF.toInt(), scheme.surface.toArgb())
        assertEquals(0xFF142B46.toInt(), scheme.primary.toArgb())
        assertEquals(0xFF416A91.toInt(), scheme.secondary.toArgb())
        assertEquals(0xFFAAB7C5.toInt(), scheme.tertiary.toArgb())
        assertEquals(0xFF192638.toInt(), scheme.onBackground.toArgb())
        assertEquals(0xFF192638.toInt(), scheme.onSurface.toArgb())
        assertEquals(0xFF718096.toInt(), scheme.onSurfaceVariant.toArgb())
        assertEquals(0xFFE2E8F0.toInt(), scheme.outline.toArgb())
        assertEquals(0xFF16865D.toInt(), semantic.success.toArgb())
        assertEquals(0xFFD45B5B.toInt(), semantic.danger.toArgb())
        assertEquals(0xFFD45B5B.toInt(), scheme.error.toArgb())
        assertFalse(semantic.isDark)
    }

    @Test
    fun navyPlatinumDarkExactPaletteTokensMatchSpec() {
        val scheme = resolveColorScheme(AppColorPalette.NAVY_PLATINUM, darkTheme = true)
        val semantic = resolveSemanticColors(AppColorPalette.NAVY_PLATINUM, darkTheme = true)

        assertEquals(0xFF101A29.toInt(), scheme.background.toArgb())
        assertEquals(0xFF192638.toInt(), scheme.surface.toArgb())
        assertEquals(0xFF223248.toInt(), semantic.elevatedSurface.toArgb())
        assertEquals(0xFF223248.toInt(), scheme.surfaceContainerHigh.toArgb())
        assertEquals(0xFF54799F.toInt(), scheme.primary.toArgb())
        assertEquals(0xFF8CA9C5.toInt(), scheme.secondary.toArgb())
        assertEquals(0xFFC5CED8.toInt(), scheme.tertiary.toArgb())
        assertEquals(0xFFF1F5F9.toInt(), scheme.onBackground.toArgb())
        assertEquals(0xFFF1F5F9.toInt(), scheme.onSurface.toArgb())
        assertEquals(0xFFAAB7C5.toInt(), scheme.onSurfaceVariant.toArgb())
        assertEquals(0xFF304156.toInt(), scheme.outline.toArgb())
        assertEquals(0xFF40C995.toInt(), semantic.success.toArgb())
        assertEquals(0xFFF07878.toInt(), semantic.danger.toArgb())
        assertEquals(0xFFF07878.toInt(), scheme.error.toArgb())
        assertTrue(semantic.isDark)
    }

    @Test
    fun midnightEmeraldLightExactPaletteTokensMatchSpec() {
        val scheme = resolveColorScheme(AppColorPalette.MIDNIGHT_EMERALD, darkTheme = false)
        val semantic = resolveSemanticColors(AppColorPalette.MIDNIGHT_EMERALD, darkTheme = false)

        assertEquals(0xFFF7F8F5.toInt(), scheme.background.toArgb())
        assertEquals(0xFFFFFFFF.toInt(), scheme.surface.toArgb())
        assertEquals(0xFF087F5B.toInt(), scheme.primary.toArgb())
        assertEquals(0xFFA8C5B5.toInt(), scheme.secondary.toArgb())
        assertEquals(0xFFC6A66B.toInt(), scheme.tertiary.toArgb())
        assertEquals(0xFF202A26.toInt(), scheme.onBackground.toArgb())
        assertEquals(0xFF202A26.toInt(), scheme.onSurface.toArgb())
        assertEquals(0xFF77827C.toInt(), scheme.onSurfaceVariant.toArgb())
        assertEquals(0xFFE6EBE7.toInt(), scheme.outline.toArgb())
        assertEquals(0xFF16865D.toInt(), semantic.success.toArgb())
        assertEquals(0xFFD45B5B.toInt(), semantic.danger.toArgb())
        assertEquals(0xFFD45B5B.toInt(), scheme.error.toArgb())
        assertFalse(semantic.isDark)
    }

    @Test
    fun midnightEmeraldDarkExactPaletteTokensMatchSpec() {
        val scheme = resolveColorScheme(AppColorPalette.MIDNIGHT_EMERALD, darkTheme = true)
        val semantic = resolveSemanticColors(AppColorPalette.MIDNIGHT_EMERALD, darkTheme = true)

        assertEquals(0xFF101714.toInt(), scheme.background.toArgb())
        assertEquals(0xFF18231E.toInt(), scheme.surface.toArgb())
        assertEquals(0xFF202C26.toInt(), semantic.elevatedSurface.toArgb())
        assertEquals(0xFF202C26.toInt(), scheme.surfaceContainerHigh.toArgb())
        assertEquals(0xFF25A879.toInt(), scheme.primary.toArgb())
        assertEquals(0xFF83B6A0.toInt(), scheme.secondary.toArgb())
        assertEquals(0xFFD5B779.toInt(), scheme.tertiary.toArgb())
        assertEquals(0xFFEDF3EF.toInt(), scheme.onBackground.toArgb())
        assertEquals(0xFFEDF3EF.toInt(), scheme.onSurface.toArgb())
        assertEquals(0xFF9BAAA1.toInt(), scheme.onSurfaceVariant.toArgb())
        assertEquals(0xFF2C3932.toInt(), scheme.outline.toArgb())
        assertEquals(0xFF40C995.toInt(), semantic.success.toArgb())
        assertEquals(0xFFF07878.toInt(), semantic.danger.toArgb())
        assertEquals(0xFFF07878.toInt(), scheme.error.toArgb())
        assertTrue(semantic.isDark)
    }

    @Test
    fun allFourThemeModesMaintainAccessibleTextAndButtonContrast() {
        for (palette in AppColorPalette.entries) {
            for (dark in listOf(false, true)) {
                val scheme = resolveColorScheme(palette, dark)
                val semantic = resolveSemanticColors(palette, dark)
                val tag = "${palette.name}_${if (dark) "DARK" else "LIGHT"}"

                assertTrue("$tag main text on background < 7.0", contrastRatio(scheme.onBackground, scheme.background) >= 7.0)
                assertTrue("$tag main text on surface < 7.0", contrastRatio(scheme.onSurface, scheme.surface) >= 7.0)
                assertTrue("$tag main text on elevatedSurface < 7.0", contrastRatio(scheme.onSurface, semantic.elevatedSurface) >= 7.0)
                assertTrue("$tag primary button text < 4.5", contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5)
                assertTrue("$tag success button text < 4.5", contrastRatio(semantic.onSuccess, semantic.success) >= 4.5)
                assertTrue("$tag danger button text < 3.5", contrastRatio(semantic.onDanger, semantic.danger) >= 3.5)
            }
        }
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(c: Color): Double {
        fun channel(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }
}
