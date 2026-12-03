package com.campuslift.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import com.campuslift.app.notify.RideReminders

/**
 * Light or dark theme. Until the student uses the toggle on Home, the app follows the phone's
 * dark mode. After that, their choice is saved and applied at every launch.
 */
object ThemeMode {
    private const val KEY_DARK = "darkTheme"

    private fun prefs(context: Context) =
        context.getSharedPreferences(RideReminders.PREFS, Context.MODE_PRIVATE)

    /** Called once when the app starts (see CampusLiftApp). */
    fun apply(context: Context) {
        val prefs = prefs(context)
        if (prefs.contains(KEY_DARK)) {
            AppCompatDelegate.setDefaultNightMode(
                if (prefs.getBoolean(KEY_DARK, false)) AppCompatDelegate.MODE_NIGHT_YES
                else AppCompatDelegate.MODE_NIGHT_NO)
        }
    }

    /** Whether this screen is currently drawn with the dark theme. */
    fun isDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Switches light ↔ dark and remembers it. Open screens are redrawn by AppCompat. */
    fun toggle(context: Context) {
        val dark = !isDark(context)
        prefs(context).edit().putBoolean(KEY_DARK, dark).apply()
        AppCompatDelegate.setDefaultNightMode(
            if (dark) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
    }
}
