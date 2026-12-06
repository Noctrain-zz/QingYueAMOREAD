package com.qingyue.reader.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.qingyue.reader.data.model.AppThemeMode
import com.qingyue.reader.data.model.ReaderTheme
import com.qingyue.reader.data.model.SiteCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "qingyue_prefs")

data class UserPreferences(
    val baseUrl: String = SiteCatalog.DEFAULT_BASE_URL,
    val readerTheme: ReaderTheme = ReaderTheme.WHITE,
    val fontSizeSp: Float = 19f,
    val lineHeightMultiplier: Float = 1.75f,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val recentSearches: List<String> = emptyList(),
    val hasSeenReaderSwipeGuide: Boolean = false
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val READER_THEME = stringPreferencesKey("reader_theme")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height_multiplier")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        val READER_SWIPE_GUIDE_SEEN = booleanPreferencesKey("reader_swipe_guide_seen")
    }

    val hasSeenReaderSwipeGuideFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.READER_SWIPE_GUIDE_SEEN] ?: false
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val rawBase = normalizeBaseUrl(prefs[Keys.BASE_URL] ?: SiteCatalog.DEFAULT_BASE_URL)
        val effectiveBase = if (rawBase in SiteCatalog.DEPRECATED_URLS) {
            SiteCatalog.DEFAULT_BASE_URL
        } else {
            rawBase
        }
        UserPreferences(
            baseUrl = effectiveBase,
            readerTheme = ReaderTheme.fromId(prefs[Keys.READER_THEME]),
            fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 19f).coerceIn(14f, 30f),
            lineHeightMultiplier = (prefs[Keys.LINE_HEIGHT] ?: 1.75f).coerceIn(1.35f, 2.3f),
            appThemeMode = AppThemeMode.fromId(prefs[Keys.APP_THEME_MODE]),
            recentSearches = decodeSearches(prefs[Keys.RECENT_SEARCHES]),
            hasSeenReaderSwipeGuide = prefs[Keys.READER_SWIPE_GUIDE_SEEN] ?: false
        )
    }

    suspend fun getBaseUrl(): String {
        val current = preferencesFlow.first().baseUrl
        val rawStored = context.dataStore.data.first()[Keys.BASE_URL]
        if (rawStored != null && normalizeBaseUrl(rawStored) in SiteCatalog.DEPRECATED_URLS) {
            setBaseUrl(SiteCatalog.DEFAULT_BASE_URL)
        }
        return current
    }

    suspend fun setBaseUrl(rawUrl: String) {
        val normalized = normalizeBaseUrl(rawUrl)
        context.dataStore.edit { it[Keys.BASE_URL] = normalized }
    }

    suspend fun resetBaseUrl() {
        context.dataStore.edit { it[Keys.BASE_URL] = SiteCatalog.DEFAULT_BASE_URL }
    }

    suspend fun setReaderTheme(theme: ReaderTheme) {
        context.dataStore.edit { it[Keys.READER_THEME] = theme.id }
    }

    suspend fun setFontSizeSp(sizeSp: Float) {
        context.dataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(14f, 30f) }
    }

    suspend fun setLineHeightMultiplier(multiplier: Float) {
        context.dataStore.edit { it[Keys.LINE_HEIGHT] = multiplier.coerceIn(1.35f, 2.3f) }
    }

    suspend fun setAppThemeMode(mode: AppThemeMode) {
        context.dataStore.edit { it[Keys.APP_THEME_MODE] = mode.id }
    }

    suspend fun addRecentSearch(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = decodeSearches(prefs[Keys.RECENT_SEARCHES]).toMutableList()
            current.removeAll { it == trimmed }
            current.add(0, trimmed)
            prefs[Keys.RECENT_SEARCHES] = current.take(12).joinToString("\u001F")
        }
    }

    suspend fun clearRecentSearches() {
        context.dataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
    }

    suspend fun markReaderSwipeGuideSeen() {
        context.dataStore.edit { it[Keys.READER_SWIPE_GUIDE_SEEN] = true }
    }

    private fun decodeSearches(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split("\u001F").filter { it.isNotBlank() }
    }

    companion object {
        fun normalizeBaseUrl(input: String): String {
            var cleaned = input.trim().trimEnd('/')
            if (cleaned.isEmpty()) return SiteCatalog.DEFAULT_BASE_URL
            if (!cleaned.startsWith("http://", ignoreCase = true) &&
                !cleaned.startsWith("https://", ignoreCase = true)
            ) {
                cleaned = "https://$cleaned"
            }
            return cleaned
        }
    }
}
