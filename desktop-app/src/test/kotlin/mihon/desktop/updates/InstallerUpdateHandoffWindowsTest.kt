package mihon.desktop.updates

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Runs the real PowerShell helper against stand-in setup programs from System32. */
@EnabledOnOs(OS.WINDOWS)
class InstallerUpdateHandoffWindowsTest {
    private lateinit var root: Path

    @BeforeEach
    fun createRoot() {
        root = Files.createTempDirectory("installer-handoff")
    }

    /** The relaunched stand-in may still hold its EXE for a moment, so deletion retries. */
    @AfterEach
    fun deleteRoot() {
        repeat(50) {
            val deleted = runCatching {
                Files.walk(root).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
            }.isSuccess
            if (deleted) return
            Thread.sleep(200)
        }
    }

    @ParameterizedTest
    @CsvSource("whoami.exe, exit=0", "where.exe, exit=2")
    fun `the helper waits for the caller, runs the setup program and records its exit code`(
        standIn: String,
        expected: String,
    ) {
        val windows = Path.of(System.getenv("WINDIR"))
        // A quote and non-ASCII characters in the path must survive the hand-over unexpanded.
        val folder = Files.createDirectories(root.resolve("it's 中文 \$(whoami)"))
        val setup = Files.copy(windows.resolve("System32").resolve(standIn), folder.resolve("mihondesk-9.9.0.exe"))
        val app = Files.createDirectories(folder.resolve("app"))
        Files.copy(windows.resolve("System32/whoami.exe"), app.resolve("Mihondesk.exe"))
        // prepare() creates this folder before the helper ever runs.
        val state = Files.createDirectories(folder.resolve("state"))
        val handoff = InstallerUpdateHandoff(app, state, windowsDirectory = windows)
        val caller = ProcessBuilder(windows.resolve("System32/whoami.exe").toString()).start()
        caller.waitFor(30, TimeUnit.SECONDS) shouldBe true

        val helper = ProcessBuilder(handoff.helperCommand(setup, caller.pid())).redirectErrorStream(true).start()
        val output = helper.inputStream.bufferedReader().readText()
        helper.waitFor(120, TimeUnit.SECONDS) shouldBe true

        val log = state.resolve("installer-update.log")
        check(Files.exists(log)) { "Helper wrote no result. Output:\n$output" }
        Files.readString(log).trim() shouldBe expected
        handoff.lastOutcome()?.succeeded shouldBe (expected == "exit=0")
    }

    @Test
    fun `the helper still runs the setup program when the caller exits while waiting`() {
        val windows = Path.of(System.getenv("WINDIR"))
        val folder = Files.createDirectories(root.resolve("race"))
        val setup = Files.copy(windows.resolve("System32/whoami.exe"), folder.resolve("mihondesk-9.9.0.exe"))
        val app = Files.createDirectories(folder.resolve("app"))
        Files.copy(windows.resolve("System32/whoami.exe"), app.resolve("Mihondesk.exe"))
        val state = Files.createDirectories(folder.resolve("state"))
        val handoff = InstallerUpdateHandoff(app, state, windowsDirectory = windows)
        val caller = ProcessBuilder(
            windows.resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString(),
            "-NoProfile",
            "-NonInteractive",
            "-Command",
            "Start-Sleep -Milliseconds 200",
        ).start()

        val helper = ProcessBuilder(handoff.helperCommand(setup, caller.pid())).redirectErrorStream(true).start()
        val output = helper.inputStream.bufferedReader().readText()
        caller.waitFor(30, TimeUnit.SECONDS) shouldBe true
        helper.waitFor(120, TimeUnit.SECONDS) shouldBe true

        val log = state.resolve("installer-update.log")
        check(Files.exists(log)) { "Helper wrote no result. Output:\n$output" }
        Files.readString(log).trim() shouldBe "exit=0"
        handoff.lastOutcome()?.succeeded shouldBe true
    }

    @ParameterizedTest
    @CsvSource("0, true", "3010, true", "1602, false", "1603, false")
    fun `the msi helper passes silent in-place arguments, records exit code, and relaunches`(
        exitCode: Int,
        expectedSucceeded: Boolean,
    ) {
        val windows = Path.of(System.getenv("WINDIR"))
        val folder = Files.createDirectories(root.resolve("it's 中文 \$(whoami)"))
        val msi = Files.writeString(folder.resolve("mihondesk-9.9.0.msi"), "fake msi")
        val app = Files.createDirectories(folder.resolve("app"))
        val state = Files.createDirectories(folder.resolve("state"))
        val argsFile = state.resolve("msi-args.txt")
        val msiLog = state.resolve("installer-msi.log")
        val relaunchedMarker = state.resolve("relaunched.txt")

        val fakeMsiexec = folder.resolve("fake-msiexec.cmd")
        Files.writeString(
            fakeMsiexec,
            "@echo off\r\n" +
                "chcp 65001 >nul\r\n" +
                "echo %*> \"$argsFile\"\r\n" +
                "echo msiexec ran with exit $exitCode> \"$msiLog\"\r\n" +
                "exit /b $exitCode\r\n",
        )
        val launcherName = "Mihondesk.cmd"
        Files.writeString(
            app.resolve(launcherName),
            "@echo off\r\n" +
                "chcp 65001 >nul\r\n" +
                "echo relaunched> \"$relaunchedMarker\"\r\n" +
                "exit /b 0\r\n",
        )

        val handoff = InstallerUpdateHandoff(
            applicationDirectory = app,
            stateDirectory = state,
            windowsDirectory = windows,
            launcherName = launcherName,
            msiexecExecutable = fakeMsiexec,
            elevateMsi = false,
        )
        val caller = ProcessBuilder(windows.resolve("System32/whoami.exe").toString()).start()
        caller.waitFor(30, TimeUnit.SECONDS) shouldBe true

        val helper = ProcessBuilder(handoff.helperCommand(msi, caller.pid())).redirectErrorStream(true).start()
        val output = helper.inputStream.bufferedReader().readText()
        helper.waitFor(120, TimeUnit.SECONDS) shouldBe true

        val log = state.resolve("installer-update.log")
        check(Files.exists(log)) { "Helper wrote no result. Output:\n$output" }
        Files.readString(log).trim() shouldBe "exit=$exitCode"

        val expectedArgs =
            "/i \"$msi\" /passive /norestart INSTALLDIR=\"$app\" /L*v \"$msiLog\""
        Files.readString(argsFile).trim() shouldBe expectedArgs

        val outcome = handoff.lastOutcome()
        outcome?.succeeded shouldBe expectedSucceeded
        outcome?.logFile shouldBe if (expectedSucceeded) log else msiLog

        // The finally block starts the launcher asynchronously; wait briefly for its marker.
        // The launcher is started detached and asynchronously; give a slow host a few seconds.
        val relaunchDeadline = System.nanoTime() + 15_000_000_000L
        while (!Files.exists(relaunchedMarker) && System.nanoTime() < relaunchDeadline) Thread.sleep(100)
        check(Files.exists(relaunchedMarker)) { "Launcher did not relaunch. Helper output:\n$output" }
    }

    @Test
    fun `the msi helper still runs when the caller exits while waiting`() {
        val windows = Path.of(System.getenv("WINDIR"))
        val folder = Files.createDirectories(root.resolve("msi-race"))
        val msi = Files.writeString(folder.resolve("mihondesk-9.9.0.msi"), "fake msi")
        val app = Files.createDirectories(folder.resolve("app"))
        Files.copy(windows.resolve("System32/whoami.exe"), app.resolve("Mihondesk.exe"))
        val state = Files.createDirectories(folder.resolve("state"))
        val fakeMsiexec = folder.resolve("fake-msiexec.cmd")
        Files.writeString(fakeMsiexec, "@echo off\r\nexit /b 0\r\n")

        val handoff = InstallerUpdateHandoff(
            applicationDirectory = app,
            stateDirectory = state,
            windowsDirectory = windows,
            msiexecExecutable = fakeMsiexec,
            elevateMsi = false,
        )
        val caller = ProcessBuilder(
            windows.resolve("System32/WindowsPowerShell/v1.0/powershell.exe").toString(),
            "-NoProfile",
            "-NonInteractive",
            "-Command",
            "Start-Sleep -Milliseconds 200",
        ).start()

        val helper = ProcessBuilder(handoff.helperCommand(msi, caller.pid())).redirectErrorStream(true).start()
        val output = helper.inputStream.bufferedReader().readText()
        caller.waitFor(30, TimeUnit.SECONDS) shouldBe true
        helper.waitFor(120, TimeUnit.SECONDS) shouldBe true

        val log = state.resolve("installer-update.log")
        check(Files.exists(log)) { "Helper wrote no result. Output:\n$output" }
        Files.readString(log).trim() shouldBe "exit=0"
        handoff.lastOutcome()?.succeeded shouldBe true
    }
}
