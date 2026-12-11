package mihon.desktop.updates

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mihon.desktop.platform.PortableLayout
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID

/** How the last hand-over ended, as far as the next start can tell from the helper's result file. */
enum class AppUpdateOutcomeKind {
    Succeeded,

    /** Installed, but Windows needs a restart to replace files that were in use (msiexec 3010). */
    RebootRequired,

    /** The user declined the UAC prompt (1223) or cancelled Windows Installer (1602); nothing changed. */
    Cancelled,
    Failed,
}

data class AppUpdateOutcome(
    val succeeded: Boolean,
    val logFile: Path,
    val kind: AppUpdateOutcomeKind = if (succeeded) AppUpdateOutcomeKind.Succeeded else AppUpdateOutcomeKind.Failed,
    /** The installer exit code (or 1223 for a declined UAC prompt) when one was recorded. */
    val exitCode: Int? = null,
)

interface PreparedAppUpdate {
    fun commit()
    fun abort()
}

interface AppUpdateInstaller {
    val available: Boolean

    /** Whether the install runs the release's setup wizard (installed builds) rather than in place. */
    val wizard: Boolean get() = false
    fun lastOutcome(): AppUpdateOutcome?
    suspend fun prepare(archive: Path, expectedSha256: String): PreparedAppUpdate

    /** Applies a portable app-layer delta built for [runtimeSha256]; only the portable handoff supports it. */
    suspend fun prepareAppLayer(archive: Path, expectedSha256: String, runtimeSha256: String): PreparedAppUpdate =
        throw UnsupportedOperationException("App-layer updates require the portable updater")
}

/** Uses a trusted embedded helper; a downloaded archive is never executed as a script. */
class PortableUpdateHandoff(
    private val applicationDirectory: Path,
    private val profileDirectory: Path,
    private val caller: ProcessHandle = ProcessHandle.current(),
    private val windowsDirectory: Path? = System.getenv("WINDIR")?.let(Path::of),
) : AppUpdateInstaller {
    private val target = applicationDirectory.toAbsolutePath().normalize()
    private val profile = profileDirectory.toAbsolutePath().normalize()
    private val pointer = profile.resolve(".mihon-update-receipt")

    private fun updateCaller(): ProcessHandle {
        // jpackage may keep a same-executable launcher alive above the JVM child.
        var owner = caller
        while (true) {
            val parent = owner.parent().orElse(null) ?: break
            val command = parent.info().command().orElse(null)?.let(Path::of)?.toAbsolutePath()?.normalize()
            if (command != target.resolve("Mihondesk.exe")) break
            owner = parent
        }
        return owner
    }

    override val available: Boolean
        // The updater script copies only `data/`, so a `portable-data/` profile keeps manual updates.
        get() = windowsDirectory != null &&
            profile == target.resolve(PortableLayout.LEGACY_DATA_DIRECTORY) &&
            listOf(PortableLayout.LEGACY_MARKER, PortableLayout.MARKER)
                .any { Files.isRegularFile(target.resolve(it), NOFOLLOW_LINKS) } &&
            caller.info().command().orElse(null)?.let(Path::of)?.toAbsolutePath()?.normalize() ==
            target.resolve("Mihondesk.exe") &&
            caller.info().startInstant().isPresent

    override fun lastOutcome(): AppUpdateOutcome? = runCatching {
        if (!Files.isRegularFile(pointer, NOFOLLOW_LINKS) || Files.size(pointer) != 32L) return null
        val token = Files.readString(pointer)
        if (!Regex("[a-f0-9]{32}").matches(token)) return null
        val handoff = target.parent.resolve(".mihon-handoff-$token")
        val result = handoff.resolve("result")
        val succeeded =
            Files.isRegularFile(result, NOFOLLOW_LINKS) && Files.size(result) <= 32 &&
                Files.readString(result) == "updated"
        AppUpdateOutcome(succeeded, handoff.resolve("update.log"))
    }.getOrNull()

    override suspend fun prepare(archive: Path, expectedSha256: String): PreparedAppUpdate =
        prepareHandoff(archive, expectedSha256, runtimeSha256 = null)

    /** The helper copies the verified local runtime/ into the staged image, so rollback is unchanged. */
    override suspend fun prepareAppLayer(archive: Path, expectedSha256: String, runtimeSha256: String) =
        prepareHandoff(archive, expectedSha256, runtimeSha256.also { require(RUNTIME_SHA256.matches(it)) })

    private suspend fun prepareHandoff(
        archive: Path,
        expectedSha256: String,
        runtimeSha256: String?,
    ): PreparedAppUpdate {
        check(available) { "Automatic updates require the default packaged portable profile" }
        require(Regex("[a-fA-F0-9]{64}").matches(expectedSha256)) { "A verified checksum is required" }
        val token = UUID.randomUUID().toString().replace("-", "")
        val handoff = target.parent.resolve(".mihon-handoff-$token")
        var created = false
        try {
            return withContext(Dispatchers.IO) {
                Files.createDirectory(handoff)
                created = true
                val script = handoff.resolve("updater.ps1")
                requireNotNull(javaClass.getResourceAsStream("/mihondesk-updater.ps1")).use { Files.copy(it, script) }
                writeReceipt(token)
                val helper = ProcessBuilder(
                    updaterCommand(script, archive, expectedSha256, token, updateCaller()) +
                        (runtimeSha256?.let { listOf("-AppLayerRuntimeSha256", it) } ?: emptyList()),
                ).redirectErrorStream(true).redirectOutput(handoff.resolve("update.log").toFile()).start()
                awaitUpdaterReady(handoff, helper, token)
                PreparedHandoffUpdate(handoff, helper, token)
            }
        } catch (error: Exception) {
            if (created) abortHandoff(handoff, token)
            throw error
        }
    }

    private fun writeReceipt(token: String) {
        val receipt = Files.createTempFile(profile, ".update-receipt-", ".tmp")
        try {
            Files.writeString(receipt, token)
            Files.move(receipt, pointer, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(receipt)
        }
    }

    private suspend fun awaitUpdaterReady(handoff: Path, helper: Process, token: String) {
        withTimeout(180_000) {
            val ready = handoff.resolve("ready")
            while (true) {
                check(helper.isAlive) { "Updater preparation failed; see ${handoff.resolve("update.log")}" }
                if (Files.isRegularFile(ready, NOFOLLOW_LINKS) && Files.size(ready) == 32L &&
                    Files.readString(ready) == token
                ) {
                    return@withTimeout
                }
                delay(100)
            }
        }
    }

    private suspend fun abortHandoff(handoff: Path, token: String) {
        withContext(NonCancellable + Dispatchers.IO) {
            runCatching { Files.writeString(handoff.resolve("abort"), token) }
                .onFailure {
                    mihon.desktop.logging.DesktopLogger.warn(
                        "Update",
                        "Failed to write updater abort token",
                        it,
                    )
                }
        }
    }

    private fun updaterCommand(
        script: Path,
        archive: Path,
        expectedSha256: String,
        token: String,
        updateCaller: ProcessHandle,
    ): List<String> = listOf(
        requireNotNull(windowsDirectory).resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString(),
        "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
        "-ExecutionPolicy", "Bypass", "-File", script.toString(),
        "-ZipPath", archive.toAbsolutePath().toString(), "-TargetDir", target.toString(),
        "-ExpectedSha256", expectedSha256, "-CallerPid", updateCaller.pid().toString(),
        "-CallerStartMillis", updateCaller.info().startInstant().orElseThrow().toEpochMilli().toString(),
        "-HandoffToken", token,
    )
}

private val RUNTIME_SHA256 = Regex("[a-f0-9]{64}")

/** The running updater and its handoff token; commit/abort just write the corresponding marker. */
private class PreparedHandoffUpdate(
    private val handoff: Path,
    private val helper: Process,
    private val token: String,
) : PreparedAppUpdate {
    override fun commit() {
        check(helper.isAlive) { "Prepared updater has exited" }
        Files.writeString(handoff.resolve("commit"), token)
    }

    override fun abort() {
        Files.writeString(handoff.resolve("abort"), token)
    }
}
