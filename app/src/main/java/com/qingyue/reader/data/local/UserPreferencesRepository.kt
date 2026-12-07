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
import com.qingyue.reader.data.model.SiteSourceKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "qingyue_prefs")

data class UserPreferences(
    val activeSourceKind: SiteSourceKind = SiteCatalog.DEFAULT_SOURCE_KIND,
    val primaryBaseUrl: String = SiteCatalog.PRIMARY_BASE_URL,
    val backupBaseUrl: String = SiteCatalog.DEFAULT_BASE_URL,
    val readerTheme: ReaderTheme = ReaderTheme.WHITE,
    val fontSizeSp: Float = 19f,
    val lineHeightMultiplier: Float = 1.75f,
    val appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val recentSearches: List<String> = emptyList(),
    val hasSeenReaderSwipeGuide: Boolean = false,
    val privacyBlurEnabled: Boolean = false
) {
    val baseUrl: String
        get() = if (activeSourceKind == SiteSourceKind.PRIMARY_BRANCH) primaryBaseUrl else backupBaseUrl
}

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ACTIVE_SOURCE_KIND = stringPreferencesKey("active_source_kind")
        val PRIMARY_BASE_URL = stringPreferencesKey("primary_base_url")
        val BASE_URL = stringPreferencesKey("base_url")
        val READER_THEME = stringPreferencesKey("reader_theme")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val LINE_HEIGHT = floatPreferencesKey("line_height_multiplier")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches")
        val READER_SWIPE_GUIDE_SEEN = booleanPreferencesKey("reader_swipe_guide_seen")
        val PRIVACY_BLUR_ENABLED = booleanPreferencesKey("privacy_blur_enabled")
    }

    val hasSeenReaderSwipeGuideFlow: Flow<Boolean> = context.dataStore.data.map { prefs ->
        prefs[Keys.READER_SWIPE_GUIDE_SEEN] ?: false
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val rawKind = prefs[Keys.ACTIVE_SOURCE_KIND]
        val activeKind = SiteSourceKind.fromId(rawKind)

        val storedPrimary = prefs[Keys.PRIMARY_BASE_URL]
        val primaryUrl = if (storedPrimary != null) {
            normalizeBaseUrlOrEmpty(storedPrimary)
        } else {
            normalizeBaseUrlOrEmpty(SiteCatalog.PRIMARY_BASE_URL)
        }

        val storedBackup = prefs[Keys.BASE_URL]
        val rawBackup = if (storedBackup != null) {
            normalizeBaseUrlOrEmpty(storedBackup)
        } else {
            normalizeBaseUrlOrEmpty(SiteCatalog.DEFAULT_BASE_URL)
        }
        val effectiveBackup = if (rawBackup in SiteCatalog.DEPRECATED_URLS) {
            normalizeBaseUrlOrEmpty(SiteCatalog.DEFAULT_BASE_URL)
        } else {
            rawBackup
        }

        UserPreferences(
            activeSourceKind = activeKind,
            primaryBaseUrl = primaryUrl,
            backupBaseUrl = effectiveBackup,
            readerTheme = ReaderTheme.fromId(prefs[Keys.READER_THEME]),
            fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 19f).coerceIn(14f, 30f),
            lineHeightMultiplier = (prefs[Keys.LINE_HEIGHT] ?: 1.75f).coerceIn(1.35f, 2.3f),
            appThemeMode = AppThemeMode.fromId(prefs[Keys.APP_THEME_MODE]),
            recentSearches = decodeSearches(prefs[Keys.RECENT_SEARCHES]),
            hasSeenReaderSwipeGuide = prefs[Keys.READER_SWIPE_GUIDE_SEEN] ?: false,
            privacyBlurEnabled = prefs[Keys.PRIVACY_BLUR_ENABLED] ?: false
        )
    }

    suspend fun getActiveSourceKind(): SiteSourceKind {
        return preferencesFlow.first().activeSourceKind
    }

    suspend fun setActiveSourceKind(kind: SiteSourceKind) {
        context.dataStore.edit { it[Keys.ACTIVE_SOURCE_KIND] = kind.id }
    }

    suspend fun getBaseUrlFor(kind: SiteSourceKind): String {
        val prefs = preferencesFlow.first()
        if (kind == SiteSourceKind.BACKUP_LEGACY) {
            val rawStored = context.dataStore.data.first()[Keys.BASE_URL]
            if (rawStored != null && normalizeBaseUrlOrEmpty(rawStored) in SiteCatalog.DEPRECATED_URLS) {
                setBackupBaseUrl(SiteCatalog.DEFAULT_BASE_URL)
            }
        }
        return if (kind == SiteSourceKind.PRIMARY_BRANCH) prefs.primaryBaseUrl else prefs.backupBaseUrl
    }

    suspend fun setBaseUrlFor(kind: SiteSourceKind, rawUrl: String) {
        if (kind == SiteSourceKind.PRIMARY_BRANCH) {
            setPrimaryBaseUrl(rawUrl)
        } else {
            setBackupBaseUrl(rawUrl)
        }
    }

    suspend fun setPrimaryBaseUrl(rawUrl: String) {
        val normalized = normalizeBaseUrlOrEmpty(rawUrl)
        context.dataStore.edit { it[Keys.PRIMARY_BASE_URL] = normalized }
    }

    suspend fun setBackupBaseUrl(rawUrl: String) {
        val normalized = normalizeBaseUrlOrEmpty(rawUrl)
        context.dataStore.edit { it[Keys.BASE_URL] = normalized }
    }

    suspend fun getBaseUrl(): String {
        val prefs = preferencesFlow.first()
        return getBaseUrlFor(prefs.activeSourceKind)
    }

    suspend fun setBaseUrl(rawUrl: String) {
        val kind = getActiveSourceKind()
        setBaseUrlFor(kind, rawUrl)
    }

    suspend fun resetBaseUrl() {
        val kind = getActiveSourceKind()
        if (kind == SiteSourceKind.PRIMARY_BRANCH) {
            setPrimaryBaseUrl(SiteCatalog.PRIMARY_BASE_URL)
        } else {
            setBackupBaseUrl(SiteCatalog.DEFAULT_BASE_URL)
        }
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

    suspend fun setPrivacyBlurEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PRIVACY_BLUR_ENABLED] = enabled }
    }

    private fun decodeSearches(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split("\u001F").filter { it.isNotBlank() }
    }

    companion object {
        fun normalizeBaseUrlOrEmpty(input: String): String {
            var cleaned = input.trim().trimEnd('/')
            if (cleaned.isEmpty()) return ""
            if (!cleaned.contains("://")) {
                val colonIdx = cleaned.indexOf(':')
                if (colonIdx >= 0) {
                    val hostCandidate = cleaned.substring(0, colonIdx).lowercase()
                    val portAndRest = cleaned.substring(colonIdx + 1).substringBefore('/')
                    val validHostPrefix = hostCandidate.contains('.') || hostCandidate == "localhost"
                    val validPort = portAndRest.isNotEmpty() && portAndRest.all { it.isDigit() }
                    if (!validHostPrefix || !validPort) {
                        return ""
                    }
                }
                cleaned = "https://$cleaned"
            } else if (!cleaned.startsWith("http://", ignoreCase = true) &&
                !cleaned.startsWith("https://", ignoreCase = true)
            ) {
                return ""
            }
            val parsed = cleaned.toHttpUrlOrNull() ?: return ""
            val scheme = parsed.scheme.lowercase()
            if (scheme !in setOf("http", "https")) return ""
            val host = parsed.host.lowercase()
            if (host.isBlank() || (!host.contains('.') && host != "localhost")) return ""
            val portPart = if ((scheme == "https" && parsed.port == 443) ||
                (scheme == "http" && parsed.port == 80)
            ) {
                ""
            } else {
                ":${parsed.port}"
            }
            val pathPart = parsed.encodedPath.trimEnd('/').let { if (it == "/") "" else it }
            return "$scheme://$host$portPart$pathPart"
        }

        fun normalizeBaseUrl(input: String): String {
            val normalized = normalizeBaseUrlOrEmpty(input)
            return normalized.ifEmpty { SiteCatalog.DEFAULT_BASE_URL }
        }
    }
}
