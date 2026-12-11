package mihon.desktop.updates

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest

/**
 * Deterministic fingerprint of a packaged `runtime/` tree. The same definition is implemented by
 * desktop-app/build.gradle.kts (written to [IMAGE_INFO] as `runtimeSha256`), scripts/mihondesk-updater.ps1
 * and scripts/runtime-fingerprint.ps1: SHA-256 over the UTF-8 lines `<sha256 of file>  <relative/path>\n`
 * of every regular file, sorted by ordinal path. Null when the tree is missing, empty, or contains a link,
 * so an unverifiable runtime always falls back to the full portable package.
 */
object RuntimeFingerprint {
    const val IMAGE_INFO = "app/mihon-image.properties"
    private val hex = Regex("[a-f0-9]{64}")

    fun compute(runtime: Path): String? {
        if (!Files.isDirectory(runtime, NOFOLLOW_LINKS)) return null
        val entries = Files.walk(runtime).use { paths -> paths.filter { it != runtime }.toList() }
        if (entries.any { Files.isSymbolicLink(it) || isJunction(it) }) return null
        val files = entries.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }
            .map { runtime.relativize(it).joinToString("/") to it }
            .sortedBy { it.first }
        if (files.isEmpty()) return null
        val manifest = StringBuilder()
        files.forEach { (name, file) -> manifest.append(sha256(file)).append("  ").append(name).append('\n') }
        return toHex(MessageDigest.getInstance("SHA-256").digest(manifest.toString().toByteArray(Charsets.UTF_8)))
    }

    /** The `runtimeSha256` an application image declares, or null when it records none. */
    fun declared(applicationDirectory: Path): String? = runCatching {
        val info = applicationDirectory.resolve(IMAGE_INFO)
        if (!Files.isRegularFile(info, NOFOLLOW_LINKS)) return null
        Files.readAllLines(info).firstNotNullOfOrNull { line ->
            line.trim().removePrefix("runtimeSha256=").takeIf { line.trim().startsWith("runtimeSha256=") }
        }?.lowercase()?.takeIf(hex::matches)
    }.getOrNull()

    private fun isJunction(path: Path): Boolean = runCatching {
        Files.readAttributes(path, "dos:attributes", NOFOLLOW_LINKS)["attributes"] as? Int
    }.getOrNull()?.let { it and REPARSE_POINT != 0 } ?: false

    private fun sha256(file: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return toHex(digest.digest())
    }

    private fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private const val REPARSE_POINT = 0x400
}
