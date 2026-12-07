package com.qingyue.reader

import com.qingyue.reader.data.model.MirrorEntry
import com.qingyue.reader.data.repository.MirrorRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorRouterTest {

    @Test
    fun orderCandidates_deprioritizesCoolingDownMirrorsAndRecoversAfterCooldown() {
        var now = 1_000_000L
        val router = MirrorRouter(
            initialMirrors = listOf(
                "https://m1.example.com",
                "https://m2.example.com",
                "https://m3.example.com"
            ),
            cooldownMs = 300_000L,
            clock = { now }
        )

        val releaseMirrors = listOf(
            MirrorEntry("https://m1.example.com", "m1.example.com", true),
            MirrorEntry("https://m2.example.com", "m2.example.com", true),
            MirrorEntry("https://m3.example.com", "m3.example.com", true),
            MirrorEntry("https://down.example.com", "down.example.com", false)
        )

        // Initially preserves priority order and excludes current & unavailable mirrors
        assertEquals(
            listOf("https://m2.example.com", "https://m3.example.com"),
            router.orderCandidates(
                currentBase = "https://m1.example.com",
                releaseMirrors = releaseMirrors,
                defaultMirrors = emptyList(),
                deprecatedUrls = emptySet()
            )
        )

        // Marking m2 failed moves it behind healthy m3 during cooldown
        router.markFailed("https://m2.example.com/")
        assertTrue(router.isCoolingDown("https://m2.example.com"))
        assertEquals(
            listOf("https://m3.example.com", "https://m2.example.com"),
            router.orderCandidates(
                currentBase = "https://m1.example.com",
                releaseMirrors = releaseMirrors,
                defaultMirrors = emptyList(),
                deprecatedUrls = emptySet()
            )
        )

        // Advance past 5-minute cooldown -> m2 recovers automatically
        now += 300_001L
        assertFalse(router.isCoolingDown("https://m2.example.com"))
        assertEquals(
            listOf("https://m2.example.com", "https://m3.example.com"),
            router.orderCandidates(
                currentBase = "https://m1.example.com",
                releaseMirrors = releaseMirrors,
                defaultMirrors = emptyList(),
                deprecatedUrls = emptySet()
            )
        )
    }

    @Test
    fun markHealthy_clearsCooldownImmediatelyAndFiltersDeprecated() {
        val router = MirrorRouter(
            initialMirrors = emptyList(),
            cooldownMs = 300_000L,
            clock = { 10_000L }
        )
        router.markFailed("https://a.example.com")
        assertTrue(router.isCoolingDown("https://a.example.com"))

        router.markHealthy("https://a.example.com")
        assertFalse(router.isCoolingDown("https://a.example.com"))

        val candidates = router.orderCandidates(
            currentBase = "https://cur.example.com",
            releaseMirrors = emptyList(),
            defaultMirrors = listOf(
                "https://old.example.com",
                "https://a.example.com",
                "https://b.example.com"
            ),
            deprecatedUrls = setOf("https://old.example.com")
        )
        assertEquals(
            listOf("https://a.example.com", "https://b.example.com"),
            candidates
        )
    }
}
