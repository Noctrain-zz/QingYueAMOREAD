package com.qingyue.reader

import com.qingyue.reader.data.remote.WebViewHtmlFetcher
import com.qingyue.reader.data.remote.WebViewNavigationGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class WebViewSecurityAndGateTest {

    @Test
    fun isCloudflareHost_matchesOnlyExactDomainAndSubdomains() {
        assertTrue(WebViewHtmlFetcher.isCloudflareHost("cloudflare.com"))
        assertTrue(WebViewHtmlFetcher.isCloudflareHost("challenges.cloudflare.com"))
        assertTrue(WebViewHtmlFetcher.isCloudflareHost("CF.CLOUDFLARE.COM."))

        assertFalse(WebViewHtmlFetcher.isCloudflareHost("evil-cloudflare.com"))
        assertFalse(WebViewHtmlFetcher.isCloudflareHost("cloudflare.com.evil.example.com"))
        assertFalse(WebViewHtmlFetcher.isCloudflareHost("notcloudflare.example.com"))
        assertFalse(WebViewHtmlFetcher.isCloudflareHost(""))
    }

    @Test
    fun isAllowedNavigationUrl_enforcesSchemeAndAllowedHosts() {
        val targetHost = "novel.example.com"

        assertTrue(WebViewHtmlFetcher.isAllowedNavigationUrl("https://novel.example.com/book/1", targetHost))
        assertTrue(WebViewHtmlFetcher.isAllowedNavigationUrl("https://m.novel.example.com/list", targetHost))
        assertTrue(WebViewHtmlFetcher.isAllowedNavigationUrl("http://novel.example.com/", targetHost))
        assertTrue(WebViewHtmlFetcher.isAllowedNavigationUrl("https://challenges.cloudflare.com/turnstile", targetHost))

        assertFalse(WebViewHtmlFetcher.isAllowedNavigationUrl("javascript:alert(1)", targetHost))
        assertFalse(WebViewHtmlFetcher.isAllowedNavigationUrl("file:///etc/passwd", targetHost))
        assertFalse(WebViewHtmlFetcher.isAllowedNavigationUrl("intent://scan/#Intent;end", targetHost))
        assertFalse(WebViewHtmlFetcher.isAllowedNavigationUrl("https://evil-cloudflare.com/phish", targetHost))
        assertFalse(WebViewHtmlFetcher.isAllowedNavigationUrl("https://other.example.org/", targetHost))
        assertFalse(WebViewHtmlFetcher.isAllowedNavigationUrl(null, targetHost))
        assertFalse(WebViewHtmlFetcher.isAllowedNavigationUrl("", targetHost))
    }

    @Test
    fun isSameOrSubHost_blocksPublicSuffixAndSingleLabelReverseBypass() {
        assertTrue(WebViewHtmlFetcher.isSameOrSubHost("example.com", "www.example.com"))
        assertTrue(WebViewHtmlFetcher.isSameOrSubHost("example.com", "m.example.com"))
        assertTrue(WebViewHtmlFetcher.isSameOrSubHost("m.example.com", "www.example.com"))
        assertTrue(WebViewHtmlFetcher.isSameOrSubHost("www.example.com", "m.example.com"))
        assertTrue(WebViewHtmlFetcher.isSameOrSubHost("cdn.example.com", "www.example.com"))
        assertTrue(WebViewHtmlFetcher.isSameOrSubHost("sub.novel.example.com", "novel.example.com"))

        assertFalse(WebViewHtmlFetcher.isSameOrSubHost("com", "m.example.com"))
        assertFalse(WebViewHtmlFetcher.isSameOrSubHost("co.uk", "m.co.uk"))
        assertFalse(WebViewHtmlFetcher.isSameOrSubHost("evil.co.uk", "m.co.uk"))
        assertFalse(WebViewHtmlFetcher.isSameOrSubHost("pages.dev", "m.pages.dev"))
        assertFalse(WebViewHtmlFetcher.isSameOrSubHost("evil.pages.dev", "m.pages.dev"))
        assertFalse(WebViewHtmlFetcher.isSameOrSubHost("example.com", "sub.example.com"))
    }

    @Test
    fun navigationGate_allowsConcurrentReadsAndSerializesExclusiveNavigation() = runBlocking {
        val gate = WebViewNavigationGate(maxConcurrentFetches = 4)
        val activeReads = AtomicInteger(0)
        val maxObservedReads = AtomicInteger(0)
        val firstReadEntered = CompletableDeferred<Unit>()
        val releaseFirstRead = CompletableDeferred<Unit>()
        val navStarted = CompletableDeferred<Unit>()
        val releaseNav = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val eventsLock = Any()

        fun record(event: String) {
            synchronized(eventsLock) { events.add(event) }
        }

        val read1 = async(Dispatchers.Default) {
            gate.withConcurrentFetch {
                val cur = activeReads.incrementAndGet()
                maxObservedReads.updateAndGet { maxOf(it, cur) }
                record("read1-start")
                firstReadEntered.complete(Unit)
                releaseFirstRead.await()
                activeReads.decrementAndGet()
                record("read1-end")
            }
        }

        val read2 = async(Dispatchers.Default) {
            firstReadEntered.await()
            gate.withConcurrentFetch {
                val cur = activeReads.incrementAndGet()
                maxObservedReads.updateAndGet { maxOf(it, cur) }
                record("read2-start")
                delay(20L)
                activeReads.decrementAndGet()
                record("read2-end")
            }
        }

        firstReadEntered.await()
        // Wait briefly so read2 enters concurrently before exclusive nav starts
        delay(30L)
        assertTrue(maxObservedReads.get() >= 2)

        val exclusiveNav = async(Dispatchers.Default) {
            gate.withExclusiveNavigation {
                assertEquals(0, activeReads.get())
                record("nav-start")
                navStarted.complete(Unit)
                releaseNav.await()
                assertEquals(0, activeReads.get())
                record("nav-end")
            }
        }

        // Give exclusiveNav a moment to acquire navMutex while waiting for read1
        delay(25L)
        val read3 = async(Dispatchers.Default) {
            gate.withConcurrentFetch {
                record("read3-start")
            }
        }

        delay(25L)
        assertFalse(navStarted.isCompleted)
        releaseFirstRead.complete(Unit)
        navStarted.await()

        // read3 must still be blocked while exclusiveNav holds all permits
        delay(25L)
        synchronized(eventsLock) {
            assertFalse(events.contains("read3-start"))
        }

        releaseNav.complete(Unit)
        read1.await()
        read2.await()
        exclusiveNav.await()
        read3.await()

        synchronized(eventsLock) {
            val navStartIdx = events.indexOf("nav-start")
            val navEndIdx = events.indexOf("nav-end")
            assertTrue(events.indexOf("read1-end") < navStartIdx)
            assertTrue(events.indexOf("read2-end") < navStartIdx)
            assertTrue(navEndIdx < events.indexOf("read3-start"))
        }
    }
}
