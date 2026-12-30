package com.ocarroeletrico.cabosolto

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * The language of the app. From Android 13 the system keeps it, so this choice and the one
 * in Android's settings are the same. Before that the app keeps it, and [wrap] applies it.
 */
enum class Lang(val tag: String?) {
    System(null), Portuguese("pt-PT"), English("en-GB");

    companion object {
        private const val KEY = "lang"
        private val _changes = MutableStateFlow(0)
        /** Goes up when the app's own choice changes, for what is already on screen. */
        val changes: StateFlow<Int> = _changes.asStateFlow()

        private fun prefs(context: Context) = context.getSharedPreferences("lang", Context.MODE_PRIVATE)
        private fun of(tag: String?) = entries.firstOrNull { it.tag != null && tag != null && Locale.forLanguageTag(tag).language == Locale.forLanguageTag(it.tag).language } ?: System

        fun get(context: Context): Lang = of(
            if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()
            else prefs(context).getString(KEY, null))

        fun set(context: Context, lang: Lang) {
            if (Build.VERSION.SDK_INT >= 33) {
                context.getSystemService(LocaleManager::class.java).applicationLocales =
                    lang.tag?.let(LocaleList::forLanguageTags) ?: LocaleList.getEmptyLocaleList()
            } else {
                prefs(context).edit(commit = true) { putString(KEY, lang.tag) }
                _changes.value++
            }
        }

        /** After an update to Android 13, hands the choice over to the system. */
        fun handOver(context: Context) {
            if (Build.VERSION.SDK_INT < 33) return
            val kept = prefs(context).getString(KEY, null) ?: return
            prefs(context).edit { remove(KEY) }
            if (get(context) == System) set(context, of(kept))
        }

        fun wrap(base: Context): Context {
            if (Build.VERSION.SDK_INT >= 33) return base
            val tag = get(base).tag ?: return base
            return base.createConfigurationContext(Configuration(base.resources.configuration).apply {
                setLocales(LocaleList.forLanguageTags(tag))
            })
        }
    }
}
