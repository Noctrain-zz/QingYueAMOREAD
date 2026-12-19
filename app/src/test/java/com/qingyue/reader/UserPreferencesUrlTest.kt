package com.qingyue.reader

import com.qingyue.reader.data.local.BrowseMemoryState
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.model.SiteSourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserPreferencesUrlTest {

    @Test
    fun normalizeBaseUrlOrEmpty_normalizesValidHttpAndHttpsUrls() {
        assertEquals(
            "https://source.example.com",
            UserPreferencesRepository.normalizeBaseUrlOrEmpty("  source.example.com/  ")
        )
        assertEquals(
            "https://sub.example.com",
            UserPreferencesRepository.normalizeBaseUrlOrEmpty("https://SUB.Example.COM:443/")
        )
        assertEquals(
            "http://mirror.example.com",
            UserPreferencesRepository.normalizeBaseUrlOrEmpty("http://mirror.example.com:80/")
        )
        assertEquals(
            "http://mirror.example.com:8080/novel",
            UserPreferencesRepository.normalizeBaseUrlOrEmpty("http://mirror.example.com:8080/novel/")
        )
        assertEquals(
            "https://localhost:8443",
            UserPreferencesRepository.normalizeBaseUrlOrEmpty("localhost:8443")
        )
    }

    @Test
    fun normalizeBaseUrlOrEmpty_rejectsInvalidSchemesHostsAndPorts() {
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty(""))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("   "))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("javascript:alert(1)"))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("file:///etc/passwd"))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("ftp://files.example.com"))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("https://source.example.com:99999"))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("https://bad host.example.com"))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("notahost"))
        assertEquals("", UserPreferencesRepository.normalizeBaseUrlOrEmpty("https://notahost"))
    }

    @Test
    fun browseMemoryMap_roundTripsMultipleSourcesAndSanitizesBounds() {
        val input = mapOf(
            SiteSourceKind.PRIMARY_BRANCH.id to BrowseMemoryState(
                selectedSegment = 0,
                categoryId = "2",
                order = "monthvisit",
                finishedOnly = true,
                libraryPage = 7,
                rankKindIndex = 1,
                rankPage = 3
            ),
            SiteSourceKind.BACKUP_LEGACY.id to BrowseMemoryState(
                selectedSegment = 9, // clamped to 1
                categoryId = "",
                order = "1",
                finishedOnly = false,
                libraryPage = 0, // clamped to 1
                rankKindIndex = -2, // clamped to 0
                rankPage = -5 // clamped to 1
            )
        )
        val encoded = UserPreferencesRepository.encodeBrowseMemoryMap(input)
        val decoded = UserPreferencesRepository.decodeBrowseMemoryMap(encoded)

        assertEquals(
            BrowseMemoryState(
                selectedSegment = 0,
                categoryId = "2",
                order = "monthvisit",
                finishedOnly = true,
                libraryPage = 7,
                rankKindIndex = 1,
                rankPage = 3
            ),
            decoded[SiteSourceKind.PRIMARY_BRANCH.id]
        )
        assertEquals(
            BrowseMemoryState(
                selectedSegment = 1,
                categoryId = "",
                order = "1",
                finishedOnly = false,
                libraryPage = 1,
                rankKindIndex = 0,
                rankPage = 1
            ),
            decoded[SiteSourceKind.BACKUP_LEGACY.id]
        )
    }

    @Test
    fun searchPageHistoryAndLastSearch_roundTripAndTrimToMaxEntries() {
        val map = LinkedHashMap<String, Int>()
        for (i in 1..35) {
            val key = UserPreferencesRepository.searchHistoryKey(SiteSourceKind.PRIMARY_BRANCH, "关键词$i")
            map[key] = i
        }
        val encoded = UserPreferencesRepository.encodeSearchPageHistory(map)
        val decoded = UserPreferencesRepository.decodeSearchPageHistory(encoded)

        assertEquals(UserPreferencesRepository.MAX_SEARCH_PAGE_HISTORY, decoded.size)
        val oldestKey = UserPreferencesRepository.searchHistoryKey(SiteSourceKind.PRIMARY_BRANCH, "关键词1")
        val newestKey = UserPreferencesRepository.searchHistoryKey(SiteSourceKind.PRIMARY_BRANCH, "关键词35")
        assertFalse(decoded.containsKey(oldestKey))
        assertTrue(decoded.containsKey(newestKey))
        assertEquals(35, decoded[newestKey])

        val lastInput = mapOf(
            SiteSourceKind.PRIMARY_BRANCH.id to ("系统" to 5),
            SiteSourceKind.BACKUP_LEGACY.id to ("都市 | 异能" to 3)
        )
        val encodedLast = UserPreferencesRepository.encodeLastSearchMap(lastInput)
        val decodedLast = UserPreferencesRepository.decodeLastSearchMap(encodedLast)
        assertEquals("系统" to 5, decodedLast[SiteSourceKind.PRIMARY_BRANCH.id])
        assertEquals("都市 | 异能" to 3, decodedLast[SiteSourceKind.BACKUP_LEGACY.id])
    }

    @Test
    fun sanitizeFloatAndBrightness_guardAgainstNaNInfinityAndOutOfBounds() {
        assertEquals(19f, UserPreferencesRepository.sanitizeFloat(Float.NaN, 19f, 14f, 30f), 0.0001f)
        assertEquals(19f, UserPreferencesRepository.sanitizeFloat(Float.POSITIVE_INFINITY, 19f, 14f, 30f), 0.0001f)
        assertEquals(19f, UserPreferencesRepository.sanitizeFloat(Float.NEGATIVE_INFINITY, 19f, 14f, 30f), 0.0001f)
        assertEquals(14f, UserPreferencesRepository.sanitizeFloat(5f, 19f, 14f, 30f), 0.0001f)
        assertEquals(30f, UserPreferencesRepository.sanitizeFloat(99f, 19f, 14f, 30f), 0.0001f)
        assertEquals(22f, UserPreferencesRepository.sanitizeFloat(22f, 19f, 14f, 30f), 0.0001f)

        assertEquals(-1f, UserPreferencesRepository.sanitizeBrightness(Float.NaN), 0.0001f)
        assertEquals(-1f, UserPreferencesRepository.sanitizeBrightness(Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(-1f, UserPreferencesRepository.sanitizeBrightness(-0.5f), 0.0001f)
        assertEquals(0.02f, UserPreferencesRepository.sanitizeBrightness(0.0f), 0.0001f)
        assertEquals(1.0f, UserPreferencesRepository.sanitizeBrightness(1.5f), 0.0001f)
        assertEquals(0.6f, UserPreferencesRepository.sanitizeBrightness(0.6f), 0.0001f)
    }
}
