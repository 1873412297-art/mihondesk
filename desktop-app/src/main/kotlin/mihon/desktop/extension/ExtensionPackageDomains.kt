package mihon.desktop.extension

import mihon.extension.model.ExtensionManifest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.objectweb.asm.ClassReader
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/** Older converted Android packages have no domain metadata. Recover exact URL hosts from their code. */
internal object ExtensionPackageDomains {
    fun resolve(file: File, manifest: ExtensionManifest): List<String> {
        val sourceBaseHosts = manifest.sources.mapNotNull { extractUrlHost(it.baseUrl) }
        if (manifest.declaredDomains.isNotEmpty() ||
            !manifest.id.startsWith("eu.kanade.tachiyomi.extension.")
        ) {
            return withSiteSubdomains(manifest.declaredDomains + sourceBaseHosts)
        }
        val domains = linkedSetOf<String>()
        domains += sourceBaseHosts
        val bareHosts = linkedSetOf<String>()
        if (file.isFile) {
            scanPackageLiterals(file, domains, bareHosts)
        }
        val parents = domains.mapNotNull(::parentDomain).toSet()
        bareHosts.filterTo(domains) { candidate ->
            val parent = parentDomain(candidate)
            parent != null && (parent in parents || isPublicSuffixHost(candidate))
        }
        return withSiteSubdomains(domains)
    }

    internal fun withSiteSubdomains(domains: Collection<String>): List<String> {
        val result = linkedSetOf<String>()
        domains.forEach { domain ->
            val clean = domain.trim().lowercase()
            if (clean.isEmpty()) return@forEach
            result += clean
            if (clean.startsWith("*")) return@forEach
            parentDomain(clean)?.let { result += "*.$it" }
        }
        return result.toList()
    }

    internal fun fromBaseUrls(urls: Collection<String?>): List<String> =
        withSiteSubdomains(urls.mapNotNull(::extractUrlHost))

    internal fun fromPreferenceValue(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val hosts = linkedSetOf<String>()
        URL.findAll(raw).forEach { match ->
            extractUrlHost(match.value)?.let(hosts::add)
        }
        raw.split(',', ';', '\n', '\r', ' ', '\t').forEach { token ->
            val trimmed = token.trim().trimEnd('/')
            if (LOWERCASE_BARE_HOST.matches(trimmed) &&
                !hasNonHostPrefix(trimmed) &&
                isPublicSuffixHost(trimmed)
            ) {
                hosts += trimmed
            }
        }
        return withSiteSubdomains(hosts)
    }

    private fun scanPackageLiterals(
        file: File,
        domains: MutableSet<String>,
        bareHosts: MutableSet<String>,
    ) {
        ZipFile(file).use { zip ->
            zip.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
                when {
                    entry.name.endsWith(".class") ->
                        inspectClass(zip.getInputStream(entry).use { it.readBytes() }, domains, bareHosts)
                    entry.name.endsWith(".jar") -> ZipInputStream(zip.getInputStream(entry)).use { jar ->
                        while (true) {
                            val nested = jar.nextEntry ?: break
                            if (!nested.isDirectory && nested.name.endsWith(".class")) {
                                inspectClass(jar.readBytes(), domains, bareHosts)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun inspectClass(
        bytes: ByteArray,
        domains: MutableSet<String>,
        bareHosts: MutableSet<String>,
    ) {
        val reader = ClassReader(bytes)
        val chars = CharArray(reader.maxStringLength)
        for (index in 1 until reader.itemCount) {
            val offset = reader.getItem(index)
            if (offset == 0 || reader.readByte(offset - 1) != 8) continue
            val literal = reader.readConst(index, chars) as? String ?: continue
            URL.findAll(literal).forEach { match ->
                extractUrlHost(match.value)?.let(domains::add)
            }
            if (LOWERCASE_BARE_HOST.matches(literal) && !hasNonHostPrefix(literal)) {
                bareHosts += literal
            }
        }
    }

    private fun extractUrlHost(url: String?): String? =
        url?.trim()?.takeIf { it.isNotEmpty() }?.toHttpUrlOrNull()?.host?.lowercase()

    private fun isPublicSuffixHost(host: String): Boolean {
        val tld = host.substringAfterLast('.', "")
        if (tld in RESERVED_OR_NON_DOMAIN_TLDS) return false
        return parentDomain(host) != null
    }

    private fun parentDomain(host: String): String? = "https://$host/".toHttpUrlOrNull()?.topPrivateDomain()

    private fun hasNonHostPrefix(candidate: String): Boolean =
        NON_HOST_PREFIXES.any { candidate.startsWith(it) }

    private val URL = Regex("https?://[a-zA-Z0-9.-]+(?::[0-9]+)?")
    private val LOWERCASE_BARE_HOST = Regex("^(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}$")
    private val RESERVED_OR_NON_DOMAIN_TLDS = setOf(
        "example", "invalid", "test", "localhost", "local", "internal",
        "html", "htm", "json", "xml", "txt", "png", "jpg", "jpeg", "gif", "webp", "avif", "svg",
        "css", "js", "ts", "apk", "mext", "wext", "jar", "dex", "class", "kt", "kts", "java",
        "properties", "sqlite", "db", "bin", "dat", "log", "yml", "yaml", "toml", "ini", "cfg",
        "conf", "bak", "tmp", "lock", "pid",
    )
    private val NON_HOST_PREFIXES = listOf(
        "eu.kanade.",
        "java.",
        "javax.",
        "kotlin.",
        "kotlinx.",
        "android.",
        "androidx.",
        "okhttp3.",
        "okio.",
        "org.jsoup.",
        "org.json.",
        "org.w3c.",
        "org.xml.",
        "org.apache.",
        "com.google.",
        "com.squareup.",
        "io.ktor.",
        "rx.",
        "uy.kohesive.",
        "keiyoushi.",
        "mihon.",
        "tachiyomi.",
    )
}
