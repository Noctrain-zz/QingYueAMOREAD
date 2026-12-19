package com.qingyue.reader.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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

data class BrowseMemoryState(
    val selectedSegment: Int = 0,
    val categoryId: String = "",
    val order: String = "",
    val finishedOnly: Boolean = false,
    val libraryPage: Int = 1,
    val rankKindIndex: Int = 0,
    val rankPage: Int = 1
)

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
    val privacyBlurEnabled: Boolean = false,
    val keepScreenOn: Boolean = false,
    val readerBrightness: Float = -1f,
    val tapToScrollEnabled: Boolean = true,
    val volumeKeyPagingEnabled: Boolean = false,
    val autoScrollSpeedLevel: Int = 2,
    val lastFavoriteFolderId: Long? = null,
    val browseMemoryBySource: Map<String, BrowseMemoryState> = emptyMap(),
    val searchPageHistory: Map<String, Int> = emptyMap(),
    val lastSearchBySource: Map<String, Pair<String, Int>> = emptyMap()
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
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val READER_BRIGHTNESS = floatPreferencesKey("reader_brightness")
        val TAP_TO_SCROLL_ENABLED = booleanPreferencesKey("tap_to_scroll_enabled")
        val VOLUME_KEY_PAGING_ENABLED = booleanPreferencesKey("volume_key_paging_enabled")
        val AUTO_SCROLL_SPEED_LEVEL = intPreferencesKey("auto_scroll_speed_level")
        val LAST_FAVORITE_FOLDER_ID = longPreferencesKey("last_favorite_folder_id")
        val BROWSE_MEMORY_BY_SOURCE = stringPreferencesKey("browse_memory_by_source")
        val SEARCH_PAGE_HISTORY = stringPreferencesKey("search_page_history")
        val LAST_SEARCH_BY_SOURCE = stringPreferencesKey("last_search_by_source")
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
            fontSizeSp = sanitizeFloat(prefs[Keys.FONT_SIZE_SP] ?: 19f, 19f, 14f, 30f),
            lineHeightMultiplier = sanitizeFloat(prefs[Keys.LINE_HEIGHT] ?: 1.75f, 1.75f, 1.35f, 2.3f),
            appThemeMode = AppThemeMode.fromId(prefs[Keys.APP_THEME_MODE]),
            recentSearches = decodeSearches(prefs[Keys.RECENT_SEARCHES]),
            hasSeenReaderSwipeGuide = prefs[Keys.READER_SWIPE_GUIDE_SEEN] ?: false,
            privacyBlurEnabled = prefs[Keys.PRIVACY_BLUR_ENABLED] ?: false,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: false,
            readerBrightness = prefs[Keys.READER_BRIGHTNESS]?.let(::sanitizeBrightness) ?: -1f,
            tapToScrollEnabled = prefs[Keys.TAP_TO_SCROLL_ENABLED] ?: true,
            volumeKeyPagingEnabled = prefs[Keys.VOLUME_KEY_PAGING_ENABLED] ?: false,
            autoScrollSpeedLevel = (prefs[Keys.AUTO_SCROLL_SPEED_LEVEL] ?: 2).coerceIn(1, 5),
            lastFavoriteFolderId = prefs[Keys.LAST_FAVORITE_FOLDER_ID]?.takeIf { it > 0L },
            browseMemoryBySource = decodeBrowseMemoryMap(prefs[Keys.BROWSE_MEMORY_BY_SOURCE]),
            searchPageHistory = decodeSearchPageHistory(prefs[Keys.SEARCH_PAGE_HISTORY]),
            lastSearchBySource = decodeLastSearchMap(prefs[Keys.LAST_SEARCH_BY_SOURCE])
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
        context.dataStore.edit { it[Keys.FONT_SIZE_SP] = sanitizeFloat(sizeSp, 19f, 14f, 30f) }
    }

    suspend fun setLineHeightMultiplier(multiplier: Float) {
        context.dataStore.edit { it[Keys.LINE_HEIGHT] = sanitizeFloat(multiplier, 1.75f, 1.35f, 2.3f) }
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

    suspend fun removeRecentSearch(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = decodeSearches(prefs[Keys.RECENT_SEARCHES]).toMutableList()
            current.removeAll { it == trimmed }
            if (current.isEmpty()) {
                prefs.remove(Keys.RECENT_SEARCHES)
            } else {
                prefs[Keys.RECENT_SEARCHES] = current.joinToString("\u001F")
            }

            val pageMap = decodeSearchPageHistory(prefs[Keys.SEARCH_PAGE_HISTORY]).toMutableMap()
            val suffix = "|$trimmed"
            val pageRemoved = pageMap.keys.removeAll { it.endsWith(suffix) }
            if (pageRemoved) {
                if (pageMap.isEmpty()) {
                    prefs.remove(Keys.SEARCH_PAGE_HISTORY)
                } else {
                    prefs[Keys.SEARCH_PAGE_HISTORY] = encodeSearchPageHistory(pageMap)
                }
            }

            val lastMap = decodeLastSearchMap(prefs[Keys.LAST_SEARCH_BY_SOURCE]).toMutableMap()
            val lastRemoved = lastMap.entries.removeAll { it.value.first == trimmed }
            if (lastRemoved) {
                if (lastMap.isEmpty()) {
                    prefs.remove(Keys.LAST_SEARCH_BY_SOURCE)
                } else {
                    prefs[Keys.LAST_SEARCH_BY_SOURCE] = encodeLastSearchMap(lastMap)
                }
            }
        }
    }

    suspend fun clearRecentSearches() {
        context.dataStore.edit {
            it.remove(Keys.RECENT_SEARCHES)
            it.remove(Keys.SEARCH_PAGE_HISTORY)
            it.remove(Keys.LAST_SEARCH_BY_SOURCE)
        }
    }

    suspend fun setLastFavoriteFolderId(folderId: Long?) {
        context.dataStore.edit { prefs ->
            if (folderId != null && folderId > 0L) {
                prefs[Keys.LAST_FAVORITE_FOLDER_ID] = folderId
            } else {
                prefs.remove(Keys.LAST_FAVORITE_FOLDER_ID)
            }
        }
    }

    suspend fun clearLastFavoriteFolderIfMatches(folderId: Long) {
        context.dataStore.edit { prefs ->
            if (prefs[Keys.LAST_FAVORITE_FOLDER_ID] == folderId) {
                prefs.remove(Keys.LAST_FAVORITE_FOLDER_ID)
            }
        }
    }

    suspend fun getBrowseMemory(kind: SiteSourceKind): BrowseMemoryState? {
        return preferencesFlow.first().browseMemoryBySource[kind.id]
    }

    suspend fun saveBrowseMemory(kind: SiteSourceKind, state: BrowseMemoryState) {
        context.dataStore.edit { prefs ->
            val current = decodeBrowseMemoryMap(prefs[Keys.BROWSE_MEMORY_BY_SOURCE]).toMutableMap()
            current[kind.id] = state.copy(
                selectedSegment = state.selectedSegment.coerceIn(0, 1),
                libraryPage = state.libraryPage.coerceAtLeast(1),
                rankKindIndex = state.rankKindIndex.coerceAtLeast(0),
                rankPage = state.rankPage.coerceAtLeast(1)
            )
            prefs[Keys.BROWSE_MEMORY_BY_SOURCE] = encodeBrowseMemoryMap(current)
        }
    }

    suspend fun saveSearchPage(kind: SiteSourceKind, keyword: String, page: Int) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        val safePage = page.coerceAtLeast(1)
        val historyKey = searchHistoryKey(kind, trimmed)
        context.dataStore.edit { prefs ->
            val currentHistory = decodeSearchPageHistory(prefs[Keys.SEARCH_PAGE_HISTORY]).toMutableMap()
            currentHistory.remove(historyKey)
            currentHistory[historyKey] = safePage
            val trimmedHistory = trimSearchPageHistory(currentHistory)
            prefs[Keys.SEARCH_PAGE_HISTORY] = encodeSearchPageHistory(trimmedHistory)

            val lastMap = decodeLastSearchMap(prefs[Keys.LAST_SEARCH_BY_SOURCE]).toMutableMap()
            lastMap[kind.id] = trimmed to safePage
            prefs[Keys.LAST_SEARCH_BY_SOURCE] = encodeLastSearchMap(lastMap)
        }
    }

    suspend fun getSavedSearchPage(kind: SiteSourceKind, keyword: String): Int {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return 1
        return preferencesFlow.first().searchPageHistory[searchHistoryKey(kind, trimmed)]
            ?.coerceAtLeast(1) ?: 1
    }

    suspend fun markReaderSwipeGuideSeen() {
        context.dataStore.edit { it[Keys.READER_SWIPE_GUIDE_SEEN] = true }
    }

    suspend fun setPrivacyBlurEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PRIVACY_BLUR_ENABLED] = enabled }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        context.dataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setReaderBrightness(brightness: Float) {
        context.dataStore.edit { it[Keys.READER_BRIGHTNESS] = sanitizeBrightness(brightness) }
    }

    suspend fun setTapToScrollEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.TAP_TO_SCROLL_ENABLED] = enabled }
    }

    suspend fun setVolumeKeyPagingEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VOLUME_KEY_PAGING_ENABLED] = enabled }
    }

    suspend fun setAutoScrollSpeedLevel(level: Int) {
        context.dataStore.edit { it[Keys.AUTO_SCROLL_SPEED_LEVEL] = level.coerceIn(1, 5) }
    }

    suspend fun restoreBackupPreferences(
        readerTheme: ReaderTheme,
        fontSizeSp: Float,
        lineHeightMultiplier: Float,
        appThemeMode: AppThemeMode,
        privacyBlurEnabled: Boolean,
        keepScreenOn: Boolean,
        tapToScrollEnabled: Boolean,
        volumeKeyPagingEnabled: Boolean,
        autoScrollSpeedLevel: Int,
        recentSearches: List<String>
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.READER_THEME] = readerTheme.id
            prefs[Keys.FONT_SIZE_SP] = sanitizeFloat(fontSizeSp, 19f, 14f, 30f)
            prefs[Keys.LINE_HEIGHT] = sanitizeFloat(lineHeightMultiplier, 1.75f, 1.35f, 2.3f)
            prefs[Keys.APP_THEME_MODE] = appThemeMode.id
            prefs[Keys.PRIVACY_BLUR_ENABLED] = privacyBlurEnabled
            prefs[Keys.KEEP_SCREEN_ON] = keepScreenOn
            prefs[Keys.TAP_TO_SCROLL_ENABLED] = tapToScrollEnabled
            prefs[Keys.VOLUME_KEY_PAGING_ENABLED] = volumeKeyPagingEnabled
            prefs[Keys.AUTO_SCROLL_SPEED_LEVEL] = autoScrollSpeedLevel.coerceIn(1, 5)
            val cleaned = recentSearches.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(12)
            if (cleaned.isNotEmpty()) {
                val merged = (cleaned + decodeSearches(prefs[Keys.RECENT_SEARCHES])).distinct().take(12)
                prefs[Keys.RECENT_SEARCHES] = merged.joinToString("\u001F")
            }
        }
    }

    private fun decodeSearches(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split("\u001F").filter { it.isNotBlank() }
    }

    companion object {
        private const val RECORD_SEP = "\u001E"
        private const val FIELD_SEP = "\u001F"
        internal const val MAX_SEARCH_PAGE_HISTORY = 30

        internal fun sanitizeFloat(value: Float, defaultValue: Float, min: Float, max: Float): Float =
            if (value.isFinite()) value.coerceIn(min, max) else defaultValue

        internal fun sanitizeBrightness(value: Float): Float = when {
            !value.isFinite() -> -1f
            value < 0f -> -1f
            else -> value.coerceIn(0.02f, 1f)
        }

        fun searchHistoryKey(kind: SiteSourceKind, keyword: String): String =
            "${kind.id}|${keyword.trim()}"

        private fun sanitizeToken(raw: String): String =
            raw.replace(RECORD_SEP, "").replace(FIELD_SEP, "")

        internal fun trimSearchPageHistory(
            history: Map<String, Int>,
            maxEntries: Int = MAX_SEARCH_PAGE_HISTORY
        ): LinkedHashMap<String, Int> {
            val result = LinkedHashMap<String, Int>()
            val entries = history.entries.toList()
            val start = (entries.size - maxEntries.coerceAtLeast(1)).coerceAtLeast(0)
            for (i in start until entries.size) {
                val (k, v) = entries[i]
                if (k.isNotBlank()) {
                    result[k] = v.coerceAtLeast(1)
                }
            }
            return result
        }

        internal fun encodeBrowseMemoryMap(map: Map<String, BrowseMemoryState>): String {
            return map.entries.joinToString(RECORD_SEP) { (sourceId, state) ->
                listOf(
                    sanitizeToken(sourceId),
                    state.selectedSegment.coerceIn(0, 1).toString(),
                    sanitizeToken(state.categoryId),
                    sanitizeToken(state.order),
                    if (state.finishedOnly) "1" else "0",
                    state.libraryPage.coerceAtLeast(1).toString(),
                    state.rankKindIndex.coerceAtLeast(0).toString(),
                    state.rankPage.coerceAtLeast(1).toString()
                ).joinToString(FIELD_SEP)
            }
        }

        internal fun decodeBrowseMemoryMap(raw: String?): Map<String, BrowseMemoryState> {
            if (raw.isNullOrBlank()) return emptyMap()
            val result = LinkedHashMap<String, BrowseMemoryState>()
            raw.split(RECORD_SEP).forEach { record ->
                if (record.isBlank()) return@forEach
                val parts = record.split(FIELD_SEP)
                if (parts.size < 8) return@forEach
                val sourceId = parts[0]
                if (sourceId.isBlank()) return@forEach
                result[sourceId] = BrowseMemoryState(
                    selectedSegment = parts[1].toIntOrNull()?.coerceIn(0, 1) ?: 0,
                    categoryId = parts[2],
                    order = parts[3],
                    finishedOnly = parts[4] == "1",
                    libraryPage = parts[5].toIntOrNull()?.coerceAtLeast(1) ?: 1,
                    rankKindIndex = parts[6].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                    rankPage = parts[7].toIntOrNull()?.coerceAtLeast(1) ?: 1
                )
            }
            return result
        }

        internal fun encodeSearchPageHistory(map: Map<String, Int>): String {
            val trimmed = trimSearchPageHistory(map)
            return trimmed.entries.joinToString(RECORD_SEP) { (key, page) ->
                "${sanitizeToken(key)}$FIELD_SEP${page.coerceAtLeast(1)}"
            }
        }

        internal fun decodeSearchPageHistory(raw: String?): Map<String, Int> {
            if (raw.isNullOrBlank()) return emptyMap()
            val result = LinkedHashMap<String, Int>()
            raw.split(RECORD_SEP).forEach { record ->
                if (record.isBlank()) return@forEach
                val sepIdx = record.indexOf(FIELD_SEP)
                if (sepIdx <= 0) return@forEach
                val key = record.substring(0, sepIdx)
                val page = record.substring(sepIdx + 1).toIntOrNull()?.coerceAtLeast(1) ?: return@forEach
                if (key.isNotBlank()) {
                    result[key] = page
                }
            }
            return trimSearchPageHistory(result)
        }

        internal fun encodeLastSearchMap(map: Map<String, Pair<String, Int>>): String {
            return map.entries.joinToString(RECORD_SEP) { (sourceId, pair) ->
                listOf(
                    sanitizeToken(sourceId),
                    sanitizeToken(pair.first),
                    pair.second.coerceAtLeast(1).toString()
                ).joinToString(FIELD_SEP)
            }
        }

        internal fun decodeLastSearchMap(raw: String?): Map<String, Pair<String, Int>> {
            if (raw.isNullOrBlank()) return emptyMap()
            val result = LinkedHashMap<String, Pair<String, Int>>()
            raw.split(RECORD_SEP).forEach { record ->
                if (record.isBlank()) return@forEach
                val parts = record.split(FIELD_SEP)
                if (parts.size < 3) return@forEach
                val sourceId = parts[0]
                val keyword = parts[1].trim()
                val page = parts[2].toIntOrNull()?.coerceAtLeast(1) ?: 1
                if (sourceId.isNotBlank() && keyword.isNotEmpty()) {
                    result[sourceId] = keyword to page
                }
            }
            return result
        }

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
