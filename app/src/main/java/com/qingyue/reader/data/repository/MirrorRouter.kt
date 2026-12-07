package com.qingyue.reader.data.repository

import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.model.MirrorEntry
import com.qingyue.reader.data.model.SiteCatalog
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages backup mirror inventory and short-term circuit-breaker cooldowns so unreachable
 * domains are temporarily deprioritized without repeating full connect/read timeouts.
 */
class MirrorRouter(
    initialMirrors: List<String> = SiteCatalog.DEFAULT_MIRRORS,
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    @Volatile
    private var cachedMirrors: List<MirrorEntry> = initialMirrors.map {
        MirrorEntry(url = it, label = it.removePrefix("https://").removePrefix("http://"), isAvailable = true)
    }

    fun getKnownMirrors(): List<MirrorEntry> = cachedMirrors

    fun updateMirrors(mirrors: List<MirrorEntry>) {
        if (mirrors.isNotEmpty()) {
            cachedMirrors = mirrors
        }
    }

    fun markFailed(rawUrl: String) {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isNotEmpty()) {
            cooldownUntilMs[normalized] = clock() + cooldownMs
        }
    }

    fun markHealthy(rawUrl: String) {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isNotEmpty()) {
            cooldownUntilMs.remove(normalized)
        }
    }

    fun isCoolingDown(rawUrl: String): Boolean {
        val normalized = normalizeUrl(rawUrl)
        if (normalized.isEmpty()) return false
        val until = cooldownUntilMs[normalized] ?: return false
        if (clock() >= until) {
            cooldownUntilMs.remove(normalized, until)
            return false
        }
        return true
    }

    fun orderCandidates(
        currentBase: String,
        releaseMirrors: List<MirrorEntry> = cachedMirrors,
        defaultMirrors: List<String> = SiteCatalog.DEFAULT_MIRRORS,
        deprecatedUrls: Set<String> = SiteCatalog.DEPRECATED_URLS
    ): List<String> {
        val cleanCurrent = normalizeUrl(currentBase)
        val cleanDeprecated = deprecatedUrls.map(::normalizeUrl).filter { it.isNotEmpty() }.toSet()

        val rawCandidates = (
            releaseMirrors.filter { it.isAvailable }.map { it.url } +
                defaultMirrors
            )
            .map(::normalizeUrl)
            .distinct()
            .filter { it.isNotEmpty() && it != cleanCurrent && it !in cleanDeprecated }

        val (cooling, healthy) = rawCandidates.partition { isCoolingDown(it) }
        return healthy + cooling
    }

    private fun normalizeUrl(rawUrl: String): String =
        UserPreferencesRepository.normalizeBaseUrlOrEmpty(rawUrl)

    companion object {
        const val DEFAULT_COOLDOWN_MS: Long = 5 * 60 * 1000L
    }
}
