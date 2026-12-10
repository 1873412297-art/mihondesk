package mihon.extension.host

import kotlinx.coroutines.runBlocking
import mihon.extension.ipc.IpcSession
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    System.setProperty("mihon.extension.host", "true")
    if (System.getProperty("http.agent").isNullOrBlank()) {
        System.setProperty("http.agent", eu.kanade.tachiyomi.network.NetworkHelper.DEFAULT_USER_AGENT)
    }
    // Windows redirects GetTempPath into this AppContainer's private profile. With a
    // relocated LOCALAPPDATA that directory is not provisioned by the OS.
    val temporaryDirectory = File(System.getProperty("java.io.tmpdir"))
    check(temporaryDirectory.isDirectory || temporaryDirectory.mkdirs()) {
        "Cannot create extension temporary directory: $temporaryDirectory"
    }
    var pipeName: String? = null
    var useStdio = false

    for (arg in args) {
        when {
            arg.startsWith("--pipe=") -> pipeName = arg.substringAfter("--pipe=")
            arg == "--stdio" -> useStdio = true
        }
    }

    args.firstOrNull { it.startsWith("--stderr=") }?.substringAfter("=")?.let {
        System.setErr(java.io.PrintStream(FileOutputStream(it, true), true, "UTF-8"))
    }
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        System.err.println("Uncaught extension-host exception on thread ${thread.name}:")
        error.printStackTrace(System.err)
        System.err.flush()
    }
    val isolatedRead = args.firstOrNull { it.startsWith("--pipe-read=") }?.substringAfter("=")
    val isolatedWrite = args.firstOrNull { it.startsWith("--pipe-write=") }?.substringAfter("=")
    val (input, output) = try {
        when {
            isolatedRead != null && isolatedWrite != null -> {
                val token = requireNotNull(System.getenv("MIHON_IPC_NONCE")) { "Missing IPC authentication token" }
                openIsolatedPipes(isolatedRead, isolatedWrite, token)
            }
            pipeName != null -> openPipe(pipeName)
            useStdio -> {
                // Extensions commonly print debug output; it must never interleave with IPC frames.
                val ipcOutput = System.out
                System.setOut(System.err)
                System.`in` to ipcOutput
            }
            else -> {
                System.err.println("Usage: extension-host [--pipe=\\\\.\\pipe\\<name> | --stdio]")
                exitProcess(1)
            }
        }
    } catch (e: Exception) {
        System.err.println("Failed to open communication channel: ${e.message}")
        exitProcess(2)
    }

    var session: IpcSession? = null
    val httpClient = BrokeredHttpClient { session }
    val engine = ExtensionHostEngine(httpClient)

    session = IpcSession(
        input = input,
        output = output,
        onRequest = { request ->
            engine.handleRequest(request)
        },
    )

    runBlocking {
        try {
            session.awaitTermination()
        } finally {
            session.close()
            engine.close()
        }
    }
    // The session ends when the parent closes the pipe (normal shutdown or a crash). Extension
    // code leaves non-daemon threads behind (OkHttp dispatchers, executors), so returning from
    // main would keep this process alive as an orphan; exit explicitly instead.
    System.err.flush()
    exitProcess(0)
}

fun openIsolatedPipes(readPath: String, writePath: String, nonce: String): Pair<InputStream, OutputStream> {
    // Use NIO instead of FileInputStream/FileOutputStream: JBR 21 routes FileOutputStream through
    // IoOverNioFileSystem, whose DosFileAttributeView pre-probe opens and closes single-instance
    // Windows named pipes before the stream writes, breaking the server handshake with EOFException.
    val read = Files.newInputStream(Path.of(readPath), StandardOpenOption.READ)
    var write: OutputStream? = null
    try {
        val openedWrite = Files.newOutputStream(Path.of(writePath), StandardOpenOption.WRITE)
        write = openedWrite
        DataOutputStream(openedWrite).apply {
            writeUTF(nonce)
            flush()
        }
        check(DataInputStream(read).readUTF() == nonce) { "IPC server authentication failed" }
        return read to openedWrite
    } catch (failure: Throwable) {
        try {
            write?.close()
        } catch (closeFailure: Throwable) {
            failure.addSuppressed(closeFailure)
        }
        try {
            read.close()
        } catch (closeFailure: Throwable) {
            failure.addSuppressed(closeFailure)
        }
        throw failure
    }
}

private fun openPipe(pipeName: String): Pair<InputStream, OutputStream> {
    val path = if (pipeName.startsWith("""\\.\pipe\""")) pipeName else """\\.\pipe\$pipeName"""
    val raf = RandomAccessFile(File(path), "rw")
    val inStream = FileInputStream(raf.fd)
    val outStream = FileOutputStream(raf.fd)
    return inStream to outStream
}
