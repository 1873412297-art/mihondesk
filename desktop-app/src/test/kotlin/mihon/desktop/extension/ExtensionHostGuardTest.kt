package mihon.desktop.extension

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ExtensionHostGuardTest {

    @Test
    fun `isAllowedScheme accepts only http and https case-insensitively`() {
        ExtensionHostGuard.isAllowedScheme("http") shouldBe true
        ExtensionHostGuard.isAllowedScheme("https") shouldBe true
        ExtensionHostGuard.isAllowedScheme("HTTP") shouldBe true
        ExtensionHostGuard.isAllowedScheme("Https") shouldBe true

        ExtensionHostGuard.isAllowedScheme("file") shouldBe false
        ExtensionHostGuard.isAllowedScheme("ftp") shouldBe false
        ExtensionHostGuard.isAllowedScheme("javascript") shouldBe false
        ExtensionHostGuard.isAllowedScheme("data") shouldBe false
        ExtensionHostGuard.isAllowedScheme("") shouldBe false
    }

    @Test
    fun `detects localhost and local domain suffixes`() {
        val locals = listOf(
            "localhost",
            "LOCALHOST",
            "localhost.",
            "api.localhost",
            "nas.local",
            "metadata.internal",
            "router.home.arpa",
        )
        locals.forEach { host ->
            ExtensionHostGuard.isPrivateOrLocalHost(host) shouldBe true
            ExtensionHostGuard.isPublicHost(host) shouldBe false
        }
    }

    @Test
    fun `detects private IPv4 ranges and allows public IPv4`() {
        val privateIps = listOf(
            "127.0.0.1",
            "127.255.255.254",
            "10.0.0.1",
            "172.16.0.1",
            "172.31.255.254",
            "192.168.0.1",
            "192.168.1.100",
            "169.254.169.254",
            "169.254.0.1",
            "0.0.0.0",
            "0.10.20.30",
            "100.64.0.1",
            "100.127.255.254",
        )
        privateIps.forEach { ip ->
            ExtensionHostGuard.isPrivateOrLocalHost(ip) shouldBe true
            ExtensionHostGuard.isPublicHost(ip) shouldBe false
        }

        val publicIps = listOf(
            "1.1.1.1",
            "8.8.8.8",
            "172.15.255.255",
            "172.32.0.1",
            "192.167.1.1",
            "100.63.255.255",
            "100.128.0.1",
            "93.184.216.34",
        )
        publicIps.forEach { ip ->
            ExtensionHostGuard.isPrivateOrLocalHost(ip) shouldBe false
            ExtensionHostGuard.isPublicHost(ip) shouldBe true
        }
    }

    @Test
    fun `detects private IPv6 and IPv4-mapped IPv6 addresses`() {
        val privateV6 = listOf(
            "::1",
            "[::1]",
            "0:0:0:0:0:0:0:1",
            "::",
            "fc00::1",
            "fd12:3456:789a::1",
            "[fd00::1]",
            "fe80::1",
            "fe80::1%eth0",
            "[fe80::1%lo0]",
            "::ffff:127.0.0.1",
            "[::ffff:127.0.0.1]",
            "::ffff:7f00:1",
            "::ffff:169.254.169.254",
            "::ffff:10.0.0.1",
            "0:0:0:0:0:ffff:192.168.1.1",
        )
        privateV6.forEach { ip ->
            ExtensionHostGuard.isPrivateOrLocalHost(ip) shouldBe true
            ExtensionHostGuard.isPublicHost(ip) shouldBe false
        }

        ExtensionHostGuard.isPrivateOrLocalHost("2606:4700:4700::1111") shouldBe false
        ExtensionHostGuard.isPublicHost("2606:4700:4700::1111") shouldBe true
        ExtensionHostGuard.isPrivateOrLocalHost("::ffff:8.8.8.8") shouldBe false
        ExtensionHostGuard.isPublicHost("::ffff:8.8.8.8") shouldBe true
    }

    @Test
    fun `rejects blank and malformed hosts from isPublicHost`() {
        ExtensionHostGuard.isPublicHost("") shouldBe false
        ExtensionHostGuard.isPublicHost("   ") shouldBe false
        ExtensionHostGuard.isPublicHost("bad host.com") shouldBe false
        ExtensionHostGuard.isPublicHost("example.com/path") shouldBe false
        ExtensionHostGuard.isPublicHost("user@example.com") shouldBe false
        ExtensionHostGuard.isPublicHost("example.com") shouldBe true
    }

    @Test
    fun `evaluateDomainAccess enforces SMART and STRICT policies and SSRF guards`() {
        val registry = ExtensionDomainRegistry()
        val ext = "test.ext"
        registry.registerExtensionDomains(ext, listOf("declared.example", "*"))

        registry.evaluateDomainAccess("127.0.0.1", "https", ext, ExtensionDomainPolicy.SMART) shouldBe
            DomainAccessResult.BlockedPrivateNetwork
        registry.evaluateDomainAccess("169.254.169.254", "http", ext, ExtensionDomainPolicy.SMART) shouldBe
            DomainAccessResult.BlockedPrivateNetwork
        registry.evaluateDomainAccess("declared.example", "file", ext, ExtensionDomainPolicy.SMART) shouldBe
            DomainAccessResult.BlockedScheme

        registry.evaluateDomainAccess("cdn.mirror.org", "https", ext, ExtensionDomainPolicy.SMART) shouldBe
            DomainAccessResult.Allowed
        registry.observedHosts(ext) shouldContainExactlyInAnyOrder setOf("cdn.mirror.org")

        registry.evaluateDomainAccess("cdn.mirror.org", "https", ext, ExtensionDomainPolicy.STRICT) shouldBe
            DomainAccessResult.BlockedByStrictPolicy
        registry.evaluateDomainAccess("declared.example", "https", ext, ExtensionDomainPolicy.STRICT) shouldBe
            DomainAccessResult.Allowed

        registry.registerRedirectHost("cdn.mirror.org", ext)
        registry.evaluateDomainAccess("cdn.mirror.org", "https", ext, ExtensionDomainPolicy.STRICT) shouldBe
            DomainAccessResult.Allowed

        registry.addExtensionDomains(ext, listOf("localhost"))
        registry.evaluateDomainAccess("localhost", "http", ext, ExtensionDomainPolicy.SMART) shouldBe
            DomainAccessResult.Allowed
        registry.evaluateDomainAccess("localhost", "http", ext, ExtensionDomainPolicy.STRICT) shouldBe
            DomainAccessResult.Allowed
    }
}
