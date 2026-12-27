package com.sunosave.app

import android.content.Context
import android.content.res.Configuration
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.util.Locale

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AppLanguage(val tag: String?) { SYSTEM(null), RU("ru"), TG("tg"), EN("en") }
enum class AudioFormat { MP3, WAV }
enum class SaveFolder { MUSIC, DOWNLOAD }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val defaultFormat: AudioFormat = AudioFormat.MP3,
    val saveTxt: Boolean = true,
    val folder: SaveFolder = SaveFolder.MUSIC,
)

private val Context.sunoDataStore by preferencesDataStore(name = "sunosave_settings")

class AppPreferences(context: Context) {
    private val appContext = context.applicationContext
    private val store = appContext.sunoDataStore

    private object Keys {
        val theme = stringPreferencesKey("theme")
        val language = stringPreferencesKey("language")
        val format = stringPreferencesKey("default_format")
        val saveTxt = booleanPreferencesKey("save_txt")
        val folder = stringPreferencesKey("folder")
    }

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val flow: Flow<AppSettings> = store.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            AppSettings(
                theme = runCatching { ThemeMode.valueOf(prefs[Keys.theme] ?: ThemeMode.SYSTEM.name) }
                    .getOrDefault(ThemeMode.SYSTEM),
                language = runCatching { AppLanguage.valueOf(prefs[Keys.language] ?: AppLanguage.SYSTEM.name) }
                    .getOrDefault(AppLanguage.SYSTEM),
                defaultFormat = runCatching { AudioFormat.valueOf(prefs[Keys.format] ?: AudioFormat.MP3.name) }
                    .getOrDefault(AudioFormat.MP3),
                saveTxt = prefs[Keys.saveTxt] ?: true,
                folder = runCatching { SaveFolder.valueOf(prefs[Keys.folder] ?: SaveFolder.MUSIC.name) }
                    .getOrDefault(SaveFolder.MUSIC),
            )
        }

    @Volatile
    var cached: AppSettings = AppSettings()
        private set

    fun updateCache(settings: AppSettings) {
        cached = settings
        _settings.value = settings
    }

    suspend fun setTheme(mode: ThemeMode) {
        updateCache(cached.copy(theme = mode))
        store.edit { it[Keys.theme] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        updateCache(cached.copy(language = language))
        store.edit { it[Keys.language] = language.name }
    }

    suspend fun setDefaultFormat(format: AudioFormat) {
        updateCache(cached.copy(defaultFormat = format))
        store.edit { it[Keys.format] = format.name }
    }

    suspend fun setSaveTxt(enabled: Boolean) {
        updateCache(cached.copy(saveTxt = enabled))
        store.edit { it[Keys.saveTxt] = enabled }
    }

    suspend fun setFolder(folder: SaveFolder) {
        updateCache(cached.copy(folder = folder))
        store.edit { it[Keys.folder] = folder.name }
    }
}

fun localizedContext(base: Context, language: AppLanguage): Context {
    val tag = language.tag ?: return base
    val configuration = Configuration(base.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(tag))
    configuration.setLayoutDirection(configuration.locale)
    return base.createConfigurationContext(configuration)
}

fun Context.sunosaveApp(): SunoSaveApp = applicationContext as SunoSaveApp

fun Context.localized(): Context =
    localizedContext(this, sunosaveApp().prefs.cached.language)

fun localizedBaseContext(base: Context): Context {
    val app = base.applicationContext as? SunoSaveApp ?: return base
    return localizedContext(base, app.prefs.cached.language)
}
