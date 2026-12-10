package mihon.desktop.extension

import com.sun.jna.Platform
import kotlinx.coroutines.runBlocking
import mihon.extension.host.openIsolatedPipes
import mihon.extension.ipc.IpcCommands
import mihon.extension.ipc.IpcFrameCodec
import mihon.extension.ipc.IpcRequest
import mihon.extension.ipc.IpcResponse
import mihon.extension.ipc.IpcSession
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class IsolatedPipeHandshakeTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `openIsolatedPipes authenticates against single-instance WindowsAuthenticatedPipe`() {
        assumeTrue(Platform.isWindows())
        WindowsAuthenticatedPipe("S-1-15-2-100-200-300-400-500-600-700").use { pipe ->
            pipe.prepare()
            val clientFuture = CompletableFuture.supplyAsync {
                openIsolatedPipes(pipe.readName, pipe.writeName, pipe.nonce)
            }
            val (clientInput, clientOutput) = try {
                pipe.authenticate(ProcessHandle.current().pid())
                clientFuture.get(10, TimeUnit.SECONDS)
            } catch (failure: Throwable) {
                pipe.close()
                if (clientFuture.isDone && !clientFuture.isCompletedExceptionally) {
                    val (openedIn, openedOut) = clientFuture.join()
                    openedIn.close()
                    openedOut.close()
                }
                throw failure
            }
            clientInput.use { input ->
                clientOutput.use { output ->
                    IpcFrameCodec.writeMessage(pipe.output, IpcRequest(1L, IpcCommands.PING))
                    val receivedRequest = IpcFrameCodec.readMessage(input) as IpcRequest
                    assertEquals(1L, receivedRequest.requestId)
                    assertEquals(IpcCommands.PING, receivedRequest.command)

                    IpcFrameCodec.writeMessage(output, IpcResponse(1L, success = true, payloadJson = "pong"))
                    val receivedResponse = IpcFrameCodec.readMessage(pipe.input) as IpcResponse
                    assertEquals(1L, receivedResponse.requestId)
                    assertTrue(receivedResponse.success)
                    assertEquals("pong", receivedResponse.payloadJson)

                    pipe.close()
                    assertEquals(-1, input.read())
                }
            }
        }
    }

    @Test
    fun `extension host child process completes single-instance pipe handshake and ping`(): Unit = runBlocking {
        assumeTrue(Platform.isWindows())
        val stderrFile = tempDir.resolve("extension-host-stderr.log").toFile()
        val baseCommand = WindowsExtensionProcessManager(tempDir.toFile()).use { manager ->
            manager.buildDefaultCommand()
        }.filterNot {
            it == "--stdio" ||
                it.startsWith("--pipe=") ||
                it.startsWith("--pipe-read=") ||
                it.startsWith("--pipe-write=")
        }

        WindowsAuthenticatedPipe("S-1-15-2-100-200-300-400-500-600-700").use { pipe ->
            pipe.prepare()
            val command = baseCommand + listOf(
                "--pipe-read=${pipe.readName}",
                "--pipe-write=${pipe.writeName}",
            )
            val child = ProcessBuilder(command)
                .directory(tempDir.toFile())
                .redirectError(stderrFile)
                .apply {
                    environment()["MIHON_IPC_NONCE"] = pipe.nonce
                }.start()
            var session: IpcSession? = null
            try {
                pipe.authenticate(child.pid())
                session = IpcSession(input = pipe.input, output = pipe.output)
                val response = session.sendRequest(IpcCommands.PING, timeoutMillis = 10_000L)
                assertEquals("pong", response)
                session.close()
                pipe.close()
                assertTrue(child.waitFor(5, TimeUnit.SECONDS), "Extension host did not exit after pipe close")
                assertEquals(0, child.exitValue())
                assertEquals("", stderrFile.takeIf { it.isFile }?.readText().orEmpty().trim())
            } finally {
                session?.close()
                if (child.isAlive) {
                    child.destroyForcibly()
                    child.waitFor(5, TimeUnit.SECONDS)
                }
            }
        }
    }
}
