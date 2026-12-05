package com.example.ui.theme

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppColorPalette(
    val displayName: String,
    val description: String
) {
    NAVY_PLATINUM(
        displayName = "Navy & Platinum",
        description = "Executive navy & crisp platinum"
    ),
    MIDNIGHT_EMERALD(
        displayName = "Midnight Emerald",
        description = "Forest emerald & muted gold"
    )
}

enum class AppThemeMode(val displayName: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

data class ThemePreferencesState(
    val palette: AppColorPalette = AppColorPalette.NAVY_PLATINUM,
    val mode: AppThemeMode = AppThemeMode.SYSTEM
)

/** Minimal key-value abstraction so persistence logic is 100% testable on pure JVM. */
interface ThemeKeyValueStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

private class SharedPrefsThemeStorage(context: Context) : ThemeKeyValueStorage {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    companion object {
        private const val PREFS_NAME = "happy_pharmacy_ui_prefs"
    }
}

/**
 * Persists the user's local Color Palette (Navy & Platinum / Midnight Emerald) and
 * Appearance Mode (System / Light / Dark) synchronously so preferences survive app restarts
 * without visual startup flicker.
 */
class ThemePreferenceStore(
    private val storage: ThemeKeyValueStorage
) {
    constructor(context: Context) : this(SharedPrefsThemeStorage(context))

    private val _state = MutableStateFlow(readStoredState())
    val state: StateFlow<ThemePreferencesState> = _state.asStateFlow()

    private val _themeMode = MutableStateFlow(_state.value.mode)
    val themeMode: StateFlow<AppThemeMode> = _themeMode.asStateFlow()

    private val _colorPalette = MutableStateFlow(_state.value.palette)
    val colorPalette: StateFlow<AppColorPalette> = _colorPalette.asStateFlow()

    fun setColorPalette(palette: AppColorPalette) {
        storage.putString(KEY_COLOR_PALETTE, palette.name)
        _colorPalette.value = palette
        _state.value = _state.value.copy(palette = palette)
    }

    fun setThemeMode(mode: AppThemeMode) {
        storage.putString(KEY_THEME_MODE, mode.name)
        _themeMode.value = mode
        _state.value = _state.value.copy(mode = mode)
    }

    fun toggleLightDark(currentlyDark: Boolean) {
        setThemeMode(if (currentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK)
    }

    private fun readStoredState(): ThemePreferencesState {
        val storedPalette = storage.getString(KEY_COLOR_PALETTE)
            ?.let { runCatching { AppColorPalette.valueOf(it) }.getOrNull() }
            ?: AppColorPalette.NAVY_PLATINUM
        val storedMode = storage.getString(KEY_THEME_MODE)
            ?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
            ?: AppThemeMode.SYSTEM
        return ThemePreferencesState(palette = storedPalette, mode = storedMode)
    }

    companion object {
        internal const val KEY_COLOR_PALETTE = "app_color_palette"
        internal const val KEY_THEME_MODE = "app_theme_mode"
    }
}
