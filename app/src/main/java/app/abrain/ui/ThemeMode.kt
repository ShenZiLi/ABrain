package app.abrain.ui

import android.content.Context

internal enum class ThemeMode(val label: String) {
    SYSTEM("系统"), LIGHT("亮色"), DARK("暗色");

    companion object {
        fun from(value: String?): ThemeMode = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

internal class ThemeModeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("abrain-theme", Context.MODE_PRIVATE)

    fun load(): ThemeMode = ThemeMode.from(prefs.getString(KEY, null))

    fun save(mode: ThemeMode) {
        prefs.edit().putString(KEY, mode.name).apply()
    }

    private companion object {
        const val KEY = "theme_mode"
    }
}
