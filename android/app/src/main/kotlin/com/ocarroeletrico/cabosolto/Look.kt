package com.ocarroeletrico.cabosolto

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.edit

/**
 * Light, dark, or whatever the phone is. From Android 12 the system is told, so that even the
 * first frame is right. Before that, [wrap] applies it. Either way isSystemInDarkTheme() follows.
 */
enum class Look(private val mode: Int, private val night: Int) {
    // For one app, "auto" is to follow the phone.
    System(UiModeManager.MODE_NIGHT_AUTO, Configuration.UI_MODE_NIGHT_UNDEFINED),
    Light(UiModeManager.MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_NO),
    Dark(UiModeManager.MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_YES);

    companion object {
        private const val KEY = "look"
        private fun prefs(context: Context) = context.getSharedPreferences("look", Context.MODE_PRIVATE)

        fun get(context: Context): Look = prefs(context).getString(KEY, null).let { name -> entries.firstOrNull { it.name == name } } ?: System

        fun set(context: Context, look: Look) {
            prefs(context).edit(commit = true) { putString(KEY, look.name) }
            tell(context, look)
        }

        /** After an update to Android 12, the system does not know yet. */
        fun handOver(context: Context) = get(context).let { if (it != System) tell(context, it) }

        private fun tell(context: Context, look: Look) {
            if (Build.VERSION.SDK_INT >= 31) context.getSystemService(UiModeManager::class.java).setApplicationNightMode(look.mode)
        }

        fun wrap(base: Context): Context {
            val look = get(base)
            if (Build.VERSION.SDK_INT >= 31 || look == System) return base
            return base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or look.night
            })
        }
    }
}
