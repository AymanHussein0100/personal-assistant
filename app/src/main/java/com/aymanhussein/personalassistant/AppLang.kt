package com.aymanhussein.personalassistant

import android.content.Context
import android.content.res.Configuration
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The language the interface is drawn in. "system" follows the phone; "ar" and "en" override it.
 * Commands are understood in Arabic and English whatever this is set to.
 */
object AppLang {
    private const val KEY = "ui_lang"
    private fun prefs(c: Context) = c.getSharedPreferences("offline", Context.MODE_PRIVATE)

    fun setting(c: Context): String = prefs(c).getString(KEY, "system") ?: "system"

    fun set(c: Context, value: String) {
        prefs(c).edit().putString(KEY, value).apply()
    }

    /** True when the app should draw in Arabic right now. */
    fun isArabic(c: Context): Boolean = when (setting(c)) {
        "ar" -> true
        "en" -> false
        else -> c.resources.configuration.locales[0].language == "ar"
    }

    /** Arabic month and day names with Western digits, so dates read the same as the amounts. */
    fun locale(c: Context): Locale =
        if (isArabic(c)) Locale.forLanguageTag("ar-EG-u-nu-latn") else Locale.US

    fun dateFormat(c: Context, pattern: String): SimpleDateFormat = SimpleDateFormat(pattern, locale(c))

    /** A context whose strings come out in the chosen language, for the code outside Compose. */
    fun localized(c: Context): Context {
        val conf = Configuration(c.resources.configuration)
        conf.setLocale(locale(c))
        conf.setLayoutDirection(locale(c))
        return c.createConfigurationContext(conf)
    }
}
