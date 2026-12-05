package com.doppelganger.clone.data

import android.content.Context
import androidx.core.content.edit
import com.doppelganger.clone.model.ThemeMode

interface ThemePreferenceRepository {
    fun loadThemeMode(): ThemeMode
    fun saveThemeMode(mode: ThemeMode)
}

class SharedPrefsThemePreferenceStore(context: Context) : ThemePreferenceRepository {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun loadThemeMode(): ThemeMode =
        ThemeMode.fromStorage(prefs.getString(KEY_THEME_MODE, null))

    override fun saveThemeMode(mode: ThemeMode) {
        prefs.edit { putString(KEY_THEME_MODE, mode.storageValue) }
    }

    private companion object {
        const val PREFS_NAME = "doppelganger_ui_prefs"
        const val KEY_THEME_MODE = "theme_mode"
    }
}
