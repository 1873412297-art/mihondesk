package mihon.desktop.updates

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64

class InstallerUpdateHandoffTest {
    @TempDir
    lateinit var root: Path

    private val self: ProcessHandle = ProcessHandle.current()
    private val selfCommand: Path = Path.of(self.info().command().orElseThrow())

    /** A handoff for an application directory this process does not run from. */
    private fun handoff(started: MutableList<List<String>>, applicationDirectory: Path = root.resolve("app")) =
        InstallerUpdateHandoff(
            applicationDirectory = applicationDirectory,
            stateDirectory = root.resolve("state"),
            caller = self,
            windowsDirectory = root.resolve("Windows"),
            startHelper = { started += it },
        )

    /** A handoff whose launcher is the JVM running this test, so it counts as packaged. */
    private fun packaged(started: MutableList<List<String>>) = InstallerUpdateHandoff(
        applicationDirectory = selfCommand.parent,
        stateDirectory = root.resolve("state"),
        caller = self,
        windowsDirectory = root.resolve("Windows"),
        launcherName = selfCommand.fileName.toString(),
        startHelper = { started += it },
    )

    private fun setup(content: String = "setup program", fileName: String = "mihondesk-9.9.0.msi"): Pair<Path, String> {
        val file = Files.writeString(root.resolve(fileName), content)
        return file to fileSha256(file)
    }

    private fun decode(command: List<String>): String =
        String(Base64.getDecoder().decode(command.last()), Charsets.UTF_16LE)

    @Test
    fun `only the packaged launcher can hand over to the installer`() {
        handoff(mutableListOf()).wizard shouldBe false
        handoff(mutableListOf()).available shouldBe false
        packaged(mutableListOf()).available shouldBe true
        InstallerUpdateHandoff(
            selfCommand.parent,
            root,
            caller = self,
            windowsDirectory = null,
            launcherName = selfCommand.fileName.toString(),
        ).available shouldBe false
    }

    @Test
    fun `the msi helper runs silent in-place msiexec with install dir and relaunches in finally`() {
        val appDir = root.resolve("it's 中文 \$(whoami)")
        val handoff = handoff(mutableListOf(), applicationDirectory = appDir)
        val installer = root.resolve("it's 中文 \$(whoami)").resolve("mihondesk-9.9.0.msi")
        val command = handoff.helperCommand(installer, callerPid = 4242)

        command.first() shouldBe root.resolve("Windows/System32/WindowsPowerShell/v1.0/powershell.exe").toString()
        command[command.size - 2] shouldBe "-EncodedCommand"
        val script = decode(command)
        val escapedInstaller = installer.toString().replace("'", "''")
        val escapedAppDir = appDir.toString().replace("'", "''")
        val escapedMsiLog = root.resolve("state").resolve("installer-msi.log").toString().replace("'", "''")
        val escapedLauncher = appDir.resolve("Mihondesk.exe").toString().replace("'", "''")

        script shouldContain "try { Wait-Process -Id 4242 -Timeout 120 -ErrorAction SilentlyContinue } catch {}"
        script shouldContain
            "\$msiexec = '${root.resolve("Windows/System32/msiexec.exe").toString().replace("'", "''")}'"
        script shouldContain "\$msi = '$escapedInstaller'"
        script shouldContain "\$installDir = '$escapedAppDir'"
        script shouldContain "\$msiLog = '$escapedMsiLog'"
        script shouldContain "\$launcher = '$escapedLauncher'"
        script shouldContain
            """${'$'}msiArgs = '/i "' + ${'$'}msi + '" /passive /norestart INSTALLDIR="' + ${'$'}installDir + '" /L*v "' + ${'$'}msiLog + '"'"""
        script shouldContain
            "Start-Process -FilePath \$msiexec -ArgumentList \$msiArgs -Verb RunAs -PassThru -Wait"
        script shouldContain "} finally {"
        script shouldContain "if (Test-Path -LiteralPath \$launcher)"
        script shouldContain "Start-Process -FilePath \$launcher"
    }

    @Test
    fun `the msi helper escapes a drive-root trailing backslash in INSTALLDIR`() {
        val driveRoot = Path.of("D:\\")
        val handoff = handoff(mutableListOf(), applicationDirectory = driveRoot)
        val script = decode(handoff.helperCommand(root.resolve("mihondesk-9.9.0.msi"), callerPid = 100))

        script shouldContain "\$installDir = 'D:\\\\'"
    }

    @Test
    fun `the exe helper waits for the app, runs the setup wizard and reopens the app`() {
        val handoff = handoff(mutableListOf())
        val installer = root.resolve("it's here").resolve("mihondesk-9.9.0.exe")
        val command = handoff.helperCommand(installer, callerPid = 4242)

        command.first() shouldBe root.resolve("Windows/System32/WindowsPowerShell/v1.0/powershell.exe").toString()
        command[command.size - 2] shouldBe "-EncodedCommand"
        val script = decode(command)
        script shouldContain "try { Wait-Process -Id 4242 -Timeout 120 -ErrorAction SilentlyContinue } catch {}"
        // Single quotes in a path are doubled inside a PowerShell literal, never left to expand.
        script shouldContain "Start-Process -FilePath '${installer.toString().replace("'", "''")}' -PassThru -Wait"
        script shouldContain "if (\$setup.ExitCode -in 0, 3010) { Start-Process -FilePath '"
        script shouldContain root.resolve("app").resolve("Mihondesk.exe").toString()
    }

    @Test
    fun `the installer package is verified again and clears stale logs before handing over`(): Unit = runBlocking {
        val started = mutableListOf<List<String>>()
        val handoff = packaged(started)
        val (file, sha) = setup(fileName = "mihondesk-9.9.0.msi")
        Files.writeString(file, "replaced after download")
        shouldThrow<IllegalStateException> { handoff.prepare(file, sha) }
        shouldThrow<IllegalArgumentException> { handoff.prepare(root.resolve("setup.ps1"), sha) }
        shouldThrow<IllegalArgumentException> { handoff.prepare(root.resolve("portable.zip"), sha) }

        val stateDir = Files.createDirectories(root.resolve("state"))
        val staleResult = Files.writeString(stateDir.resolve("installer-update.log"), "exit=1603")
        val staleMsiLog = Files.writeString(stateDir.resolve("installer-msi.log"), "old msi log")

        val (goodMsi, goodMsiSha) = setup(fileName = "mihondesk-9.9.0.msi")
        val preparedMsi = handoff.prepare(goodMsi, goodMsiSha)
        Files.exists(staleResult) shouldBe false
        Files.exists(staleMsiLog) shouldBe false
        // Nothing starts until the update is committed, right before the app exits.
        started shouldBe emptyList()
        preparedMsi.commit()
        started.size shouldBe 1
        val msiScript = decode(started.single())
        msiScript shouldContain "Wait-Process -Id ${self.pid()}"
        msiScript shouldContain "/passive /norestart"

        val (goodExe, goodExeSha) = setup(content = "exe setup program", fileName = "mihondesk-9.9.0.exe")
        val preparedExe = handoff.prepare(goodExe, goodExeSha)
        preparedExe.commit()
        started.size shouldBe 2
        decode(started.last()) shouldContain "Wait-Process -Id ${self.pid()}"
    }

    @Test
    fun `the last outcome reflects the installer exit code and prefers msi log on failure`() {
        val handoff = handoff(mutableListOf())
        handoff.lastOutcome() shouldBe null
        val stateDir = Files.createDirectories(root.resolve("state"))
        val log = stateDir.resolve("installer-update.log")
        val msiLog = stateDir.resolve("installer-msi.log")

        Files.writeString(log, "exit=0\r\n")
        Files.writeString(msiLog, "verbose msi log")
        handoff.lastOutcome() shouldBe AppUpdateOutcome(true, log, AppUpdateOutcomeKind.Succeeded, 0)

        Files.delete(msiLog)
        Files.writeString(log, "exit=3010")
        handoff.lastOutcome() shouldBe AppUpdateOutcome(true, log, AppUpdateOutcomeKind.RebootRequired, 3010)

        // The user closed or cancelled the Windows Installer progress window.
        Files.writeString(log, "exit=1602")
        handoff.lastOutcome() shouldBe AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Cancelled, 1602)

        // The user declined the UAC prompt, so msiexec never started.
        Files.writeString(log, "cancelled=1223")
        handoff.lastOutcome() shouldBe AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Cancelled, 1223)

        Files.writeString(log, "exit=1618")
        handoff.lastOutcome() shouldBe AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Failed, 1618)

        Files.writeString(log, "error=Access is denied")
        handoff.lastOutcome() shouldBe AppUpdateOutcome(false, log, AppUpdateOutcomeKind.Failed, null)

        Files.writeString(msiLog, "detailed msi failure")
        Files.writeString(log, "exit=1603")
        handoff.lastOutcome() shouldBe AppUpdateOutcome(false, msiLog, AppUpdateOutcomeKind.Failed, 1603)
    }

    @Test
    fun `the msi helper records a declined UAC prompt as a cancellation`() {
        val handoff = handoff(mutableListOf())
        val script = decode(handoff.helperCommand(root.resolve("mihondesk-9.9.0.msi"), callerPid = 7))
        script shouldContain "[System.ComponentModel.Win32Exception]"
        script shouldContain "NativeErrorCode -eq 1223"
        script shouldContain "cancelled=1223"
    }

    @Test
    fun `prepare refuses anything but a verified setup program`(): Unit = runBlocking {
        val handoff = handoff(mutableListOf())
        val (file, sha) = setup()
        // Not the packaged launcher here, so nothing is handed over at all.
        shouldThrow<IllegalStateException> { handoff.prepare(file, sha) }
    }
}
