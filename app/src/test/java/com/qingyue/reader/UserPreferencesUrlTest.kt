package com.qingyue.reader

import com.qingyue.reader.data.local.UserPreferencesRepository
import org.junit.Assert.assertEquals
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
}
