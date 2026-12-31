package com.example.core

import android.content.Context
import com.example.domain.AssistantMode
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class UserPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _themePreference = MutableStateFlow(readTheme())
    val themePreference: StateFlow<ThemePreference> = _themePreference.asStateFlow()

    private val _defaultMode = MutableStateFlow(readDefaultMode())
    val defaultMode: StateFlow<AssistantMode> = _defaultMode.asStateFlow()

    fun setThemePreference(theme: ThemePreference) {
        prefs.edit().putString(KEY_THEME, theme.name).apply()
        _themePreference.value = theme
    }

    fun setDefaultMode(mode: AssistantMode) {
        prefs.edit().putString(KEY_DEFAULT_MODE, mode.name).apply()
        _defaultMode.value = mode
    }

    private fun readTheme(): ThemePreference {
        val raw = prefs.getString(KEY_THEME, ThemePreference.DARK.name)
        return ThemePreference.entries.firstOrNull { it.name == raw } ?: ThemePreference.DARK
    }

    private fun readDefaultMode(): AssistantMode {
        val raw = prefs.getString(KEY_DEFAULT_MODE, AssistantMode.UNIVERSAL.name)
        return AssistantMode.entries.firstOrNull { it.name == raw } ?: AssistantMode.UNIVERSAL
    }

    companion object {
        private const val PREFS_NAME = "univers_ai_prefs"
        private const val KEY_THEME = "theme_preference"
        private const val KEY_DEFAULT_MODE = "default_mode"
    }
}
