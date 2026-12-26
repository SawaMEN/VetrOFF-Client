package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProxyConfig
import app.vetroff.client.core.ProxyConfig.HOST
import app.vetroff.client.core.ProxyConfig.USER
import app.vetroff.client.core.ServerLatency
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit

internal class SocksProcess private constructor(
    private val directory: Path,
    val port: Int,
    val password: String,
    private val logTag: String,
) : AutoCloseable {
    private var child: Process? = null
    private var logThread: Thread? = null

    val isAlive: Boolean get() = child?.isAlive == true

    private fun launch(context: Context, profile: Profile, configOverride: String?, captureLogs: Boolean): Process {
        val configPath = directory.resolve("client.json")
        val binary = when (profile.protocol) {
            Protocol.NAIVE -> "libnaive.so"
            Protocol.HYSTERIA -> "libhysteria.so"
            Protocol.SUDOKU -> "libvetroff_sudoku_adapter.so"
            Protocol.MIERU -> "libmieru.so"
            Protocol.VETROFF -> error("VetroffProxy uses the Android TUN library")
        }
        val args = when (profile.protocol) {
            Protocol.HYSTERIA -> listOf("client", "--config", configPath.toString())
            Protocol.MIERU -> listOf("run")
            else -> listOf(configPath.toString())
        }

        val configText = configOverride ?: ProxyConfig.create(profile, port, password)
        Files.write(configPath, configText.toByteArray(StandardCharsets.UTF_8))
        val executable = File(context.applicationInfo.nativeLibraryDir, binary).absolutePath
        val builder = ProcessBuilder(listOf(executable) + args).directory(directory.toFile())
            .redirectErrorStream(true)
        if (!captureLogs) builder.redirectOutput(File("/dev/null"))
        builder.environment().apply {
            put("HOME", directory.toString())
            put("TMPDIR", directory.toString())
            put("HYSTERIA_DISABLE_UPDATE_CHECK", "1")
            if (profile.protocol == Protocol.SUDOKU) {
                put("VETROFF_SOCKS_PASSWORD", password)
                put("SUDOKU_LOG_LEVEL", "warn")
            }
            if (profile.protocol == Protocol.MIERU) put("MIERU_CONFIG_JSON_FILE", configPath.toString())
        }
        val proc = builder.start()
        if (captureLogs) startLogDrain(proc)
        return proc
    }

    private fun startLogDrain(proc: Process) {
        logThread = Thread({
            runCatching {
                BufferedReader(InputStreamReader(proc.inputStream, StandardCharsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val clean = line.trim()
                        if (clean.isEmpty()) continue
                        val lower = clean.lowercase()
                        val level = when {
                            "error" in lower || "fatal" in lower || "fail" in lower || "panic" in lower -> TunnelLog.Level.ERROR
                            "warn" in lower -> TunnelLog.Level.WARN
                            "debug" in lower || "trace" in lower -> TunnelLog.Level.DEBUG
                            else -> TunnelLog.Level.INFO
                        }
                        TunnelLog.add("$logTag: $clean", level, TunnelLog.Source.CORE)
                    }
                }
            }
        }, "vetroff-core-log-$logTag").apply {
            isDaemon = true
            start()
        }
    }

    private fun waitForListener(child: Process, port: Int, password: String, cancelled: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
        var delay = 50L
        while (child.isAlive && !cancelled() && System.nanoTime() < deadline) {
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(HOST, port), 250)
                    socket.soTimeout = 350
                    ServerLatency.authenticate(socket, USER, password)
                    return
                }
            } catch (_: IOException) {
                // Wait for the process to publish its authenticated listener.
            }
            val remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
            if (remaining <= 0 || cancelled()) break
            Thread.sleep(minOf(delay, remaining))
            delay = (delay * 2).coerceAtMost(400L)
        }
        throw IOException("Protocol client did not open its local listener")
    }

    override fun close() {
        try {
            child?.let {
                it.destroy()
                try {
                    if (!it.waitFor(1, TimeUnit.SECONDS)) {
                        it.destroyForcibly()
                        if (!it.waitFor(1, TimeUnit.SECONDS)) throw IOException("Protocol client did not stop")
                    }
                } catch (_: InterruptedException) {
                    it.destroyForcibly()
                    Thread.currentThread().interrupt()
                    if (it.isAlive) throw IOException("Interrupted while stopping protocol client")
                }
            }
            logThread?.interrupt()
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    companion object {
        fun start(
            context: Context,
            profile: Profile,
            onStarted: (Process) -> Unit = {},
            captureLogs: Boolean = false,
            configBuilder: ((port: Int, password: String) -> String)? = null,
            cancelled: () -> Boolean,
        ): SocksProcess {
            val port = ServerSocket(0, 1, InetAddress.getByName(HOST)).use { it.localPort }
            val password = UUID.randomUUID().toString()
            val process = SocksProcess(
                Files.createTempDirectory(context.cacheDir.toPath(), "socks-"),
                port,
                password,
                profile.protocol.label,
            )
            try {
                val configOverride = configBuilder?.invoke(port, password)
                val child = process.launch(context, profile, configOverride, captureLogs)
                process.child = child
                onStarted(child)
                child.outputStream.close()
                process.waitForListener(child, port, process.password, cancelled)
                return process
            } catch (failure: Exception) {
                runCatching { process.close() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            } catch (failure: LinkageError) {
                runCatching { process.close() }.exceptionOrNull()?.let(failure::addSuppressed)
                throw failure
            }
        }
    }
}
