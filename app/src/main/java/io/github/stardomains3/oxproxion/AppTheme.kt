package io.github.stardomains3.oxproxion

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** Applies the user's Light / Dark / System choice (SharedPreferencesHelper.THEME_*). */
object AppTheme {

    /** Re-applies the saved choice; call once from Application.onCreate, before any activity exists. */
    fun applySaved(context: Context) = apply(SharedPreferencesHelper(context).getThemeMode())

    /** Started AppCompat activities recreate themselves when the mode actually changes. */
    fun apply(themeMode: Int) {
        val mode = when (themeMode) {
            SharedPreferencesHelper.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            SharedPreferencesHelper.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        if (AppCompatDelegate.getDefaultNightMode() != mode) AppCompatDelegate.setDefaultNightMode(mode)
    }
}
