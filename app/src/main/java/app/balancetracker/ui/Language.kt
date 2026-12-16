package app.balancetracker.ui

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import app.balancetracker.R

/** The app's language choice. [tag] "" = follow the phone. */
enum class AppLanguage(val tag: String, @StringRes val label: Int) {
    SYSTEM("", R.string.language_system),
    ENGLISH("en", R.string.language_english),
    VIETNAMESE("vi", R.string.language_vietnamese),
    ;

    companion object {
        /** "vi-VN" → VIETNAMESE; anything unknown or "" → SYSTEM. */
        fun fromTag(tags: String): AppLanguage {
            val first = tags.substringBefore(',').substringBefore('-').lowercase()
            return entries.firstOrNull { it.tag.isNotEmpty() && it.tag == first } ?: SYSTEM
        }
    }
}

/**
 * Per-app language through AppCompat: Android 13+ keeps the choice itself (and also lets the user
 * change it in system settings); older versions get it from AppCompat's own storage
 * (autoStoreLocales in the manifest). Screens follow it through the activity's resources.
 */
object Languages {
    /** The choice now. Call while an activity is open (AppCompat reads its storage then). */
    fun current(): AppLanguage = AppLanguage.fromTag(AppCompatDelegate.getApplicationLocales().toLanguageTags())

    /** Applies [lang]; open screens are recreated in it. */
    fun apply(lang: AppLanguage) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang.tag))
    }

    /**
     * [context] in the app's language, for text made outside a screen (reminder notification,
     * exports). [storedTag] = [app.balancetracker.data.AppSettings.language], used below Android 13.
     */
    fun localized(context: Context, storedTag: String): Context {
        val tag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags().orEmpty()
        } else {
            storedTag
        }
        if (tag.isEmpty()) return context // phone language: the context already has it
        val config = Configuration(context.resources.configuration).apply { setLocales(LocaleList.forLanguageTags(tag)) }
        return context.createConfigurationContext(config)
    }
}
