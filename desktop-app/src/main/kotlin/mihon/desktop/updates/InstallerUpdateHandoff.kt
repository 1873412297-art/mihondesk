package mihon.desktop.updates

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.desktop.logging.DesktopLogger
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.Base64

private val INSTALLED_MSI_ASSET = Regex("(?:[Mm]ihondesk|MihonW)-[0-9]+\\.[0-9]+\\.[0-9]+\\.msi")
private val INSTALLED_EXE_ASSET = Regex("(?:[Mm]ihondesk|MihonW)-[0-9]+\\.[0-9]+\\.[0-9]+\\.exe")

internal fun selectInstalledAsset(assets: List<AppReleaseAsset>): AppReleaseAsset? {
    val msiMatches = assets.filter { INSTALLED_MSI_ASSET.matches(it.name) }
    return when (msiMatches.size) {
        1 -> msiMatches.single()
        0 -> assets.singleOrNull { INSTALLED_EXE_ASSET.matches(it.name) }
        else -> null
    }
}

/**
 * One-click update for installed builds: once MihonDesk has exited, a hidden PowerShell helper runs
 * the verified MSI in-place with Windows Installer's progress-only UI (`/passive`) at [applicationDirectory] (elevating via UAC when needed), or
 * falls back to the interactive EXE setup program when a release provides only `.exe`, then
 * reopens MihonDesk. The helper's result and MSI log are written to [stateDirectory] for the next start.
 */
class InstallerUpdateHandoff(
    applicationDirectory: Path,
    stateDirectory: Path,
    private val caller: ProcessHandle = ProcessHandle.current(),
    private val windowsDirectory: Path? = System.getenv("WINDIR")?.let(Path::of),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    launcherName: String = "Mihondesk.exe",
    private val startHelper: (List<String>) -> Unit = { command ->
        ProcessBuilder(command)
            .redirectInput(ProcessBuilder.Redirect.from(nullDevice()))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    },
    private val msiexecExecutable: Path? = null,
    private val elevateMsi: Boolean = true,
) : AppUpdateInstaller {
    private val installDirectory = applicationDirectory.toAbsolutePath().normalize()
    private val launcher = installDirectory.resolve(launcherName)
    private val updatesDirectory = stateDirectory.toAbsolutePath().normalize()
    private val result = updatesDirectory.resolve("installer-update.log")
    private val msiLog = updatesDirectory.resolve("installer-msi.log")
    private val msiexecPath: Path?
        get() = (msiexecExecutable ?: windowsDirectory?.resolve("System32/msiexec.exe"))?.toAbsolutePath()?.normalize()

    override val available: Boolean
        get() = windowsDirectory != null && commandOf(caller) == launcher

    override fun lastOutcome(): AppUpdateOutcome? = runCatching {
        if (!Files.isRegularFile(result, NOFOLLOW_LINKS) || Files.size(result) > 4096) return null
        val (kind, code) = classifyOutcome(Files.readString(result).trim())
        val succeeded = kind == AppUpdateOutcomeKind.Succeeded || kind == AppUpdateOutcomeKind.RebootRequired
        val logFile = if (!succeeded && Files.isRegularFile(msiLog, NOFOLLOW_LINKS)) msiLog else result
        AppUpdateOutcome(succeeded = succeeded, logFile = logFile, kind = kind, exitCode = code)
    }.onFailure { DesktopLogger.warn("AppUpdate", "Could not read installer update outcome", it) }.getOrNull()

    override suspend fun prepare(archive: Path, expectedSha256: String): PreparedAppUpdate {
        check(available) { "Installer updates require the packaged MihonDesk launcher" }
        require(Regex("[a-fA-F0-9]{64}").matches(expectedSha256)) { "A verified checksum is required" }
        val installer = archive.toAbsolutePath().normalize()
        require(isMsi(installer) || isExe(installer)) { "Not a Windows installer package: $installer" }
        listOfNotNull(installer, installDirectory, result, msiLog, msiexecPath).forEach { path ->
            require('"' !in path.toString()) { "Path must not contain quotes: $path" }
        }
        withContext(ioDispatcher) {
            // Checked again right before handing over: the file sat in a user folder since the download.
            check(hasVerifiedFile(installer, size = 0, sha256 = expectedSha256)) {
                "Setup program changed since download"
            }
            Files.createDirectories(result.parent)
            Files.deleteIfExists(result)
            Files.deleteIfExists(msiLog)
        }
        val command = helperCommand(installer, updateCaller().pid())
        return object : PreparedAppUpdate {
            override fun commit() = startHelper(command)

            override fun abort() = Unit
        }
    }

    /** The outermost process running this launcher (jpackage keeps a launcher above the JVM). */
    private fun updateCaller(): ProcessHandle {
        var owner = caller
        while (true) {
            val parent = owner.parent().orElse(null) ?: break
            if (commandOf(parent) != launcher) break
            owner = parent
        }
        return owner
    }

    internal fun helperCommand(installer: Path, callerPid: Long): List<String> {
        val script = when {
            isMsi(installer) -> msiHelperScript(installer, callerPid)
            isExe(installer) -> exeHelperScript(installer, callerPid)
            else -> throw IllegalArgumentException("Not a Windows installer package: $installer")
        }
        return listOf(
            requireNotNull(windowsDirectory).resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString(),
            "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass",
            // Encoded, so no path ever goes through command-line quoting.
            "-EncodedCommand", Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE)),
        )
    }

    private fun msiHelperScript(installer: Path, callerPid: Long): String {
        val msiexec = requireNotNull(msiexecPath) { "Windows msiexec path is missing" }
        val msiNormalized = installer.toAbsolutePath().normalize()
        listOf(msiexec, msiNormalized, installDirectory, result, msiLog).forEach { path ->
            require('"' !in path.toString()) { "Path must not contain quotes: $path" }
        }
        val verbClause = if (elevateMsi) "-Verb RunAs " else ""
        return """
            ${'$'}ErrorActionPreference = 'Stop'
            ${'$'}log = ${quote(result)}
            ${'$'}msiexec = ${quote(msiexec)}
            ${'$'}msi = ${quote(msiNormalized)}
            ${'$'}installDir = '${quoteMsiArgPath(installDirectory).replace("'", "''")}'
            ${'$'}msiLog = ${quote(msiLog)}
            ${'$'}launcher = ${quote(launcher)}
            ${'$'}msiArgs = '/i "' + ${'$'}msi + '" /passive /norestart INSTALLDIR="' + ${'$'}installDir + '" /L*v "' + ${'$'}msiLog + '"'
            try {
                try { Wait-Process -Id $callerPid -Timeout 120 -ErrorAction SilentlyContinue } catch {}
                ${'$'}setup = Start-Process -FilePath ${'$'}msiexec -ArgumentList ${'$'}msiArgs $verbClause-PassThru -Wait
                Set-Content -LiteralPath ${'$'}log -Value "exit=${'$'}(${'$'}setup.ExitCode)" -Encoding ascii
            } catch {
                ${'$'}cancelled = ${'$'}false
                for (${'$'}e = ${'$'}_.Exception; ${'$'}e; ${'$'}e = ${'$'}e.InnerException) {
                    if (${'$'}e -is [System.ComponentModel.Win32Exception] -and ${'$'}e.NativeErrorCode -eq 1223) { ${'$'}cancelled = ${'$'}true }
                }
                if (${'$'}cancelled) {
                    Set-Content -LiteralPath ${'$'}log -Value 'cancelled=1223' -Encoding ascii
                } else {
                    Set-Content -LiteralPath ${'$'}log -Value "error=${'$'}(${'$'}_.Exception.Message)" -Encoding ascii
                }
            } finally {
                if (Test-Path -LiteralPath ${'$'}launcher) {
                    try { Start-Process -FilePath ${'$'}launcher } catch {}
                }
            }
        """.trimIndent()
    }

    private fun exeHelperScript(installer: Path, callerPid: Long): String = """
        ${'$'}ErrorActionPreference = 'Stop'
        ${'$'}log = ${quote(result)}
        try {
            try { Wait-Process -Id $callerPid -Timeout 120 -ErrorAction SilentlyContinue } catch {}
            ${'$'}setup = Start-Process -FilePath ${quote(installer)} -PassThru -Wait
            Set-Content -LiteralPath ${'$'}log -Value "exit=${'$'}(${'$'}setup.ExitCode)" -Encoding ascii
            if (${'$'}setup.ExitCode -in 0, 3010) { Start-Process -FilePath ${quote(launcher)} }
        } catch {
            Set-Content -LiteralPath ${'$'}log -Value "error=${'$'}(${'$'}_.Exception.Message)" -Encoding ascii
        }
    """.trimIndent()

    private companion object {
        /** msiexec and the jpackage setup program return 3010 for success with a reboot pending. */
        fun classifyOutcome(line: String): Pair<AppUpdateOutcomeKind, Int?> {
            if (line == "cancelled=1223") return AppUpdateOutcomeKind.Cancelled to 1223
            val code = Regex("exit=(-?[0-9]{1,10})").matchEntire(line)?.groupValues?.get(1)?.toIntOrNull()
                ?: return AppUpdateOutcomeKind.Failed to null
            val kind = when (code) {
                0 -> AppUpdateOutcomeKind.Succeeded
                3010, 1641 -> AppUpdateOutcomeKind.RebootRequired
                1602, 1223 -> AppUpdateOutcomeKind.Cancelled
                else -> AppUpdateOutcomeKind.Failed
            }
            return kind to code
        }

        fun isMsi(path: Path): Boolean = path.fileName.toString().lowercase().endsWith(".msi")

        fun isExe(path: Path): Boolean = path.fileName.toString().lowercase().endsWith(".exe")

        fun commandOf(process: ProcessHandle): Path? =
            process.info().command().orElse(null)?.let(Path::of)?.toAbsolutePath()?.normalize()

        /** A PowerShell single-quoted literal: nothing inside is expanded, `'` is doubled. */
        fun quote(path: Path): String = "'" + path.toString().replace("'", "''") + "'"

        /** Doubles a trailing backslash (e.g. `D:\`) so it cannot escape the closing `"` in MSI args. */
        fun quoteMsiArgPath(path: Path): String {
            val normalized = path.toAbsolutePath().normalize().toString()
            require('"' !in normalized) { "Path must not contain quotes: $normalized" }
            return if (normalized.endsWith('\\')) "$normalized\\" else normalized
        }

        fun nullDevice(): java.io.File =
            java.io.File(if (System.getProperty("os.name").startsWith("Windows")) "NUL" else "/dev/null")
    }
}
