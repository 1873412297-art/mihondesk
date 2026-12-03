package mihon.desktop.extension

import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.ConcurrentHashMap

internal sealed interface DomainAccessResult {
    data object Allowed : DomainAccessResult
    data object BlockedScheme : DomainAccessResult
    data object BlockedPrivateNetwork : DomainAccessResult
    data object BlockedByStrictPolicy : DomainAccessResult
}

/** Tracks per-extension declared, runtime, redirect-learned, and observed domain allowlists. */
internal class ExtensionDomainRegistry {
    private val packageWhitelists = ConcurrentHashMap<String, Set<String>>()
    private val runtimeHosts = ConcurrentHashMap<String, MutableSet<String>>()
    private val redirectHosts = ConcurrentHashMap<String, MutableSet<String>>()
    private val observedHostsByExtension = ConcurrentHashMap<String, MutableSet<String>>()
    private val sourceOwners = ConcurrentHashMap<Long, String>()

    fun registerExtensionDomains(pkg: String, domains: List<String>) {
        packageWhitelists[pkg] = domains.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    }

    fun addExtensionDomains(pkg: String, domains: Collection<String>) {
        val additions = domains.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (additions.isEmpty()) return
        packageWhitelists.compute(pkg) { _, existing -> existing.orEmpty() + additions }
    }

    fun registerSourceOwner(sourceId: Long, pkg: String) {
        sourceOwners[sourceId] = pkg
    }

    fun ownerFor(sourceId: Long): String? = sourceOwners[sourceId]

    fun unregisterExtensionDomains(pkg: String) {
        packageWhitelists.remove(pkg)
        runtimeHosts.remove(pkg)
        redirectHosts.remove(pkg)
        observedHostsByExtension.remove(pkg)
        sourceOwners.entries.removeIf { it.value == pkg }
    }

    fun registerRuntimePageUrl(url: String, extensionId: String? = null, sourceId: Long? = null) {
        val parsed = runCatching { url.toHttpUrl() }.getOrNull() ?: return
        val owner = extensionId ?: sourceId?.let(sourceOwners::get) ?: LEGACY_OWNER
        runtimeHosts.computeIfAbsent(owner) { ConcurrentHashMap.newKeySet() }.add(parsed.host)
    }

    fun registerRedirectHost(host: String, extensionId: String? = null) {
        val cleanHost = ExtensionHostGuard.normalizeHost(host)
        if (!ExtensionHostGuard.isPublicHost(cleanHost)) return
        val owner = extensionId ?: LEGACY_OWNER
        redirectHosts.computeIfAbsent(owner) { ConcurrentHashMap.newKeySet() }.add(cleanHost)
    }

    fun recordObservedHost(host: String, extensionId: String?) {
        val cleanHost = ExtensionHostGuard.normalizeHost(host)
        if (cleanHost.isEmpty()) return
        val owner = extensionId ?: LEGACY_OWNER
        observedHostsByExtension.computeIfAbsent(owner) { ConcurrentHashMap.newKeySet() }.add(cleanHost)
    }

    fun observedHosts(extensionId: String): Set<String> =
        observedHostsByExtension[extensionId]?.toSet().orEmpty()

    fun isDomainAllowed(host: String, extensionId: String? = null): Boolean {
        val cleanHost = ExtensionHostGuard.normalizeHost(host)
        val domains = declaredDomainsFor(extensionId)
        val dynamic = runtimeHosts[extensionId ?: LEGACY_OWNER].orEmpty()
        return cleanHost in dynamic || domains.any { pattern ->
            pattern == "*" || pattern == "*.*" || matchesHostPattern(pattern, cleanHost)
        }
    }

    fun evaluateDomainAccess(
        host: String,
        scheme: String,
        extensionId: String?,
        policy: ExtensionDomainPolicy,
    ): DomainAccessResult {
        if (!ExtensionHostGuard.isAllowedScheme(scheme)) {
            return DomainAccessResult.BlockedScheme
        }
        val cleanHost = ExtensionHostGuard.normalizeHost(host)
        if (ExtensionHostGuard.isPrivateOrLocalHost(cleanHost)) {
            val explicitlyAllowed = isExplicitlyAllowed(cleanHost, extensionId, includeRedirects = false)
            return if (explicitlyAllowed) DomainAccessResult.Allowed else DomainAccessResult.BlockedPrivateNetwork
        }
        if (!ExtensionHostGuard.isPublicHost(cleanHost)) {
            return DomainAccessResult.BlockedByStrictPolicy
        }
        return when (policy) {
            ExtensionDomainPolicy.SMART -> {
                recordObservedHost(cleanHost, extensionId)
                DomainAccessResult.Allowed
            }
            ExtensionDomainPolicy.STRICT -> {
                if (isExplicitlyAllowed(cleanHost, extensionId, includeRedirects = true)) {
                    DomainAccessResult.Allowed
                } else {
                    DomainAccessResult.BlockedByStrictPolicy
                }
            }
        }
    }

    private fun declaredDomainsFor(extensionId: String?): Iterable<String> = if (extensionId == null) {
        packageWhitelists.values.flatten()
    } else {
        packageWhitelists[extensionId].orEmpty()
    }

    private fun isExplicitlyAllowed(
        cleanHost: String,
        extensionId: String?,
        includeRedirects: Boolean,
    ): Boolean {
        val owner = extensionId ?: LEGACY_OWNER
        if (cleanHost in runtimeHosts[owner].orEmpty()) return true
        if (includeRedirects && cleanHost in redirectHosts[owner].orEmpty()) return true
        return declaredDomainsFor(extensionId).any { pattern -> matchesHostPattern(pattern, cleanHost) }
    }

    private fun matchesHostPattern(pattern: String, cleanHost: String): Boolean {
        if (pattern == "*" || pattern == "*.*") return false
        return pattern == cleanHost ||
            (
                pattern.startsWith("*.") &&
                    (cleanHost == pattern.substring(2) || cleanHost.endsWith(".${pattern.substring(2)}"))
                )
    }

    companion object {
        const val LEGACY_OWNER = "__desktop__"
    }
}
