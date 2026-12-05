package app.vetroff.client

import android.content.Context
import app.vetroff.client.core.Profile
import app.vetroff.client.core.Protocol
import app.vetroff.client.core.ProxyConfig
import app.vetroff.client.core.ProxyConfig.HOST
import app.vetroff.client.core.ProxyConfig.USER
import app.vetroff.client.core.ServerLatency
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit

internal class SocksProcess private constructor(
    private val directory: Path,
    val port: Int,
    val password: String,
) : AutoCloseable {
    private var child: Process? = null

    val isAlive: Boolean get() = child?.isAlive == true

    private fun launch(context: Context, profile: Profile): Process {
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

        Files.write(configPath, ProxyConfig.create(profile, port, password).toByteArray())
        val executable = File(context.applicationInfo.nativeLibraryDir, binary).absolutePath
        val process = ProcessBuilder(listOf(executable) + args).directory(directory.toFile())
            .redirectOutput(File("/dev/null")).redirectErrorStream(true)
        process.environment().apply {
            put("HOME", directory.toString())
            put("TMPDIR", directory.toString())
            put("HYSTERIA_DISABLE_UPDATE_CHECK", "1")
            if (profile.protocol == Protocol.SUDOKU) {
                put("VETROFF_SOCKS_PASSWORD", password)
                put("SUDOKU_LOG_LEVEL", "error")
            }
            if (profile.protocol == Protocol.MIERU) put("MIERU_CONFIG_JSON_FILE", configPath.toString())
        }
        return process.start()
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
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    companion object {
        fun start(context: Context, profile: Profile, onStarted: (Process) -> Unit = {},
                  cancelled: () -> Boolean): SocksProcess {
            val port = ServerSocket(0, 1, InetAddress.getByName(HOST)).use { it.localPort }
            val process = SocksProcess(Files.createTempDirectory(context.cacheDir.toPath(), "socks-"),
                port, UUID.randomUUID().toString())
            try {
                val child = process.launch(context, profile)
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
