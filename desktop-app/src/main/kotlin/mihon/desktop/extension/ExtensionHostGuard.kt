package mihon.desktop.extension

/**
 * Pure lexical host and scheme classifier for SSRF protection.
 * Never performs DNS resolution so hostnames are classified deterministically without network I/O.
 */
internal object ExtensionHostGuard {
    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val LOCAL_SUFFIXES = listOf(".localhost", ".local", ".internal", ".home.arpa")

    fun isAllowedScheme(scheme: String): Boolean = scheme.trim().lowercase() in ALLOWED_SCHEMES

    fun isPrivateOrLocalHost(host: String): Boolean {
        val bare = normalizeHost(host)
        if (bare.isEmpty()) return false
        if (isLocalHostname(bare)) return true
        parseIpv4(bare)?.let { return isPrivateIpv4(it) }
        parseIpv6(bare)?.let { return isPrivateIpv6(it) }
        return false
    }

    fun isPublicHost(host: String): Boolean {
        val bare = normalizeHost(host)
        if (bare.isEmpty() || !isValidHostSyntax(bare)) return false
        return !isPrivateOrLocalHost(bare)
    }

    internal fun normalizeHost(host: String): String {
        val trimmed = host.trim().lowercase()
        val unbracketed = if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length > 2) {
            trimmed.substring(1, trimmed.length - 1)
        } else {
            trimmed
        }
        val withoutZone = unbracketed.substringBefore('%')
        return withoutZone.trimEnd('.')
    }

    private fun isLocalHostname(bare: String): Boolean =
        bare == "localhost" || LOCAL_SUFFIXES.any { bare.endsWith(it) }

    private fun isValidHostSyntax(bare: String): Boolean {
        if (bare.any { it.isWhitespace() || it in "/\\@?#" }) return false
        if (':' in bare) return parseIpv6(bare) != null
        return true
    }

    private fun parseIpv4(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0..3) {
            val part = parts[i]
            if (part.isEmpty() || (part.length > 1 && part.startsWith('0'))) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }

    private fun isPrivateIpv4(octets: IntArray): Boolean {
        val b0 = octets[0]
        val b1 = octets[1]
        return b0 == 0 || // 0.0.0.0/8 ("this" network)
            b0 == 10 || // 10.0.0.0/8 (RFC1918)
            (b0 == 100 && b1 in 64..127) || // 100.64.0.0/10 (CGNAT)
            b0 == 127 || // 127.0.0.0/8 (loopback)
            (b0 == 169 && b1 == 254) || // 169.254.0.0/16 (link-local / cloud metadata)
            (b0 == 172 && b1 in 16..31) || // 172.16.0.0/12 (RFC1918)
            (b0 == 192 && b1 == 168) // 192.168.0.0/16 (RFC1918)
    }

    private fun parseIpv6(host: String): ByteArray? {
        if (':' !in host) return null
        val doubleColonCount = host.split("::").size - 1
        if (doubleColonCount > 1) return null
        val halves = host.split("::", limit = 2)
        val leftRaw = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
        val rightRaw = if (halves.size == 2 && halves[1].isNotEmpty()) halves[1].split(':') else emptyList()
        val parsed = extractEmbeddedIpv4(leftRaw, rightRaw, halves.size == 2) ?: return null
        val (left, right, embeddedIpv4) = parsed
        val totalGroups = left.size + right.size + if (embeddedIpv4 != null) 2 else 0
        val validCount = if (doubleColonCount == 1) totalGroups < 8 else totalGroups == 8
        if (!validCount) return null
        return assembleIpv6Bytes(left, right, embeddedIpv4)
    }

    private fun extractEmbeddedIpv4(
        left: List<String>,
        right: List<String>,
        hasCompression: Boolean,
    ): Triple<List<String>, List<String>, IntArray?>? {
        if (right.isNotEmpty() && '.' in right.last()) {
            val ipv4 = parseIpv4(right.last()) ?: return null
            return Triple(left, right.dropLast(1), ipv4)
        }
        if (!hasCompression && left.isNotEmpty() && '.' in left.last()) {
            val ipv4 = parseIpv4(left.last()) ?: return null
            return Triple(left.dropLast(1), right, ipv4)
        }
        return Triple(left, right, null)
    }

    private fun assembleIpv6Bytes(
        left: List<String>,
        right: List<String>,
        embeddedIpv4: IntArray?,
    ): ByteArray? {
        val bytes = ByteArray(16)
        val missing = 8 - left.size - right.size - if (embeddedIpv4 != null) 2 else 0
        var idx = 0
        for (group in left) {
            val value = parseHexGroup(group) ?: return null
            bytes[idx++] = (value ushr 8).toByte()
            bytes[idx++] = (value and 0xFF).toByte()
        }
        idx += missing * 2
        for (group in right) {
            val value = parseHexGroup(group) ?: return null
            bytes[idx++] = (value ushr 8).toByte()
            bytes[idx++] = (value and 0xFF).toByte()
        }
        if (embeddedIpv4 != null) {
            for (octet in embeddedIpv4) {
                bytes[idx++] = octet.toByte()
            }
        }
        return bytes
    }

    private fun parseHexGroup(group: String): Int? {
        if (group.isEmpty() || group.length > 4) return null
        val value = group.toIntOrNull(16) ?: return null
        return value.takeIf { it in 0..0xFFFF }
    }

    private fun isPrivateIpv6(bytes: ByteArray): Boolean {
        val isAllZeroExceptLast = (0..14).all { bytes[it].toInt() == 0 }
        val last = bytes[15].toInt() and 0xFF
        if (isAllZeroExceptLast && (last == 0 || last == 1)) return true // :: and ::1
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        if ((b0 and 0xFE) == 0xFC) return true // fc00::/7 (ULA)
        if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true // fe80::/10 (link-local)
        // IPv4-mapped IPv6 ::ffff:0:0/96
        val isIpv4Mapped = (0..9).all { bytes[it].toInt() == 0 } &&
            (bytes[10].toInt() and 0xFF) == 0xFF &&
            (bytes[11].toInt() and 0xFF) == 0xFF
        if (isIpv4Mapped) {
            val ipv4 = intArrayOf(
                bytes[12].toInt() and 0xFF,
                bytes[13].toInt() and 0xFF,
                bytes[14].toInt() and 0xFF,
                bytes[15].toInt() and 0xFF,
            )
            return isPrivateIpv4(ipv4)
        }
        return false
    }
}
