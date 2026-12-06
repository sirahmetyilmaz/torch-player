package com.recthor.torchplayer.core.settings

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * In-app language choice. [SYSTEM] follows the device language; the others pin the UI to one
 * locale regardless of it. Stored in plain shared preferences so it can be read synchronously
 * while an activity or service attaches its base context, before anything else is set up.
 */
enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    TURKISH("tr"),
    ;

    companion object {
        private const val PREFS = "app_settings"
        private const val KEY = "app_language"

        /** The device locale, captured before the app ever overrides the default. */
        private val systemLocale: Locale = Locale.getDefault()

        fun current(context: Context): AppLanguage {
            val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.name == stored } ?: SYSTEM
        }

        fun save(context: Context, language: AppLanguage) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language.name).apply()
            applyDefaultLocale(context)
        }

        /** Locale the UI should use, or null to keep the system one. */
        fun locale(context: Context): Locale? = current(context).tag?.let(Locale::forLanguageTag)

        /** Keeps [Locale.getDefault] (used by date and number formatting) in step with the choice. */
        fun applyDefaultLocale(context: Context) {
            Locale.setDefault(locale(context) ?: systemLocale)
        }

        /** Configuration override for an activity's [android.view.ContextThemeWrapper.applyOverrideConfiguration]. */
        fun overrideConfiguration(context: Context): Configuration? =
            locale(context)?.let { locale -> Configuration().apply { setLocale(locale) } }

        /** A context whose resources use the chosen language; for services and notifications. */
        fun wrap(context: Context): Context {
            val locale = locale(context) ?: return context
            val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
            return context.createConfigurationContext(configuration)
        }
    }
}
