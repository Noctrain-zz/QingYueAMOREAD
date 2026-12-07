package com.qingyue.reader

import com.qingyue.reader.data.remote.SiteClient
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class SiteClientSecurityTest {

    @Test
    fun readBoundedBytes_returnsPayloadWithinLimit() {
        val payload = ByteArray(1024) { (it % 127).toByte() }
        val buffer = Buffer().write(payload)

        val actual = SiteClient.readBoundedBytes(buffer, maxBytes = 1024)
        assertArrayEquals(payload, actual)
    }

    @Test
    fun readBoundedBytes_throwsWhenPayloadExceedsLimit() {
        val payload = ByteArray(1025) { 0x41 }
        val buffer = Buffer().write(payload)

        try {
            SiteClient.readBoundedBytes(buffer, maxBytes = 1024)
            fail("Expected IOException when response exceeds maxBytes")
        } catch (expected: IOException) {
            assertEquals("网页响应体积过大", expected.message)
        }
    }

    @Test
    fun userAgentManagement_resolvesFallbackAndRespectsExplicitUpdate() {
        val client = SiteClient(userAgent = SiteClient.DEFAULT_MOBILE_UA, useWebViewCookies = false)
        assertEquals(SiteClient.DEFAULT_MOBILE_UA, client.getEffectiveUserAgent())

        val fallbackUa = "Mozilla/5.0 (Linux; Android 14) Chrome/130.0.0.0 Mobile Safari/537.36"
        assertEquals(fallbackUa, client.ensureUserAgentFromWebView(fallbackUa))
        assertEquals(fallbackUa, client.getEffectiveUserAgent())

        // Once resolved, subsequent fallback calls must not overwrite resolved UA
        assertEquals(fallbackUa, client.ensureUserAgentFromWebView("Other-UA"))

        val updatedUa = "Mozilla/5.0 (Linux; Android 15) Chrome/131.0.0.0 Mobile Safari/537.36"
        client.updateUserAgent(updatedUa)
        assertEquals(updatedUa, client.getEffectiveUserAgent())
    }

    @Test
    fun collectCookieDomainsForHost_returnsHierarchyForMultiLevelDomainsAndSkipsIpOrLocalhost() {
        assertEquals(
            listOf(".m.a.example.com", ".a.example.com", ".example.com"),
            SiteClient.collectCookieDomainsForHost("m.a.example.com")
        )
        assertEquals(
            listOf(".www.example.com", ".example.com"),
            SiteClient.collectCookieDomainsForHost("WWW.Example.COM.")
        )
        assertEquals(
            listOf(".example.com"),
            SiteClient.collectCookieDomainsForHost("example.com")
        )
        assertEquals(emptyList<String>(), SiteClient.collectCookieDomainsForHost("localhost"))
        assertEquals(emptyList<String>(), SiteClient.collectCookieDomainsForHost("192.0.2.10"))
        assertEquals(emptyList<String>(), SiteClient.collectCookieDomainsForHost("2001:db8::1"))
        assertEquals(emptyList<String>(), SiteClient.collectCookieDomainsForHost(""))
    }
}
