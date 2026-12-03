package app.vetroff.client.standalone;

import android.content.Context;

import hev.htproxy.TProxyService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class SocksTunnel implements AutoCloseable {
    static final String NAIVE_DNS = "198.18.0.2";
    private static final String LOCAL = "127.0.0.1";
    private static final String USER = "vetroff";

    private final Path directory;
    private Process core;
    private TProxyService bridge;

    private SocksTunnel(Context context) throws IOException {
        directory = Files.createTempDirectory(context.getCacheDir().toPath(), "tunnel-");
    }

    static SocksTunnel start(Context context, ProfileStore.Profile profile, int fd, int mtu,
                             BooleanSupplier cancelled) throws Exception {
        SocksTunnel session = new SocksTunnel(context);
        try {
            session.startCore(context, profile, fd, mtu, cancelled);
            return session;
        } catch (Exception | LinkageError e) {
            session.close();
            throw e;
        }
    }

    private void startCore(Context context, ProfileStore.Profile profile, int fd, int mtu,
                           BooleanSupplier cancelled) throws Exception {
        Protocol protocol = profile.protocol();
        int port = availablePort();
        String password = UUID.randomUUID().toString();
        String address = LOCAL + ":" + port;
        JSONObject config;
        Path configPath = directory.resolve("client.json");
        String binary;
        String[] args;
        switch (protocol) {
            case NAIVE -> {
                config = new JSONObject()
                    .put("listen", "socks://" + USER + ":" + password + "@" + address)
                    .put("proxy", protocol.upstreamUrl(profile.link()));
                binary = "libnaive.so";
                args = new String[] {configPath.toString()};
            }
            case HYSTERIA -> {
                JSONObject socks = new JSONObject().put("listen", address)
                    .put("username", USER).put("password", password);
                config = new JSONObject().put("server", protocol.upstreamUrl(profile.link())).put("socks5", socks);
                binary = "libhysteria.so";
                args = new String[] {"client", "--config", configPath.toString()};
            }
            case SUDOKU -> {
                config = new JSONObject().put("share", profile.link()).put("port", port);
                binary = "libvetroff_sudoku_adapter.so";
                args = new String[] {configPath.toString()};
            }
            case MIERU -> {
                JSONObject input = new JSONObject(profile.link());
                JSONObject auth = new JSONObject().put("user", USER).put("password", password);
                config = new JSONObject().put("profiles", input.getJSONArray("profiles"))
                    .put("activeProfile", input.getString("activeProfile"))
                    .put("rpcPort", 0).put("socks5Port", port).put("socks5ListenLAN", false)
                    .put("socks5Authentication", new JSONArray().put(auth));
                binary = "libmieru.so";
                args = new String[] {"run"};
            }
            default -> throw new IllegalArgumentException("Invalid SOCKS protocol");
        }
        write(configPath, config.toString());

        String[] command = new String[1 + args.length];
        command[0] = new File(context.getApplicationInfo().nativeLibraryDir, binary).getAbsolutePath();
        System.arraycopy(args, 0, command, 1, args.length);
        ProcessBuilder process = new ProcessBuilder(command).directory(directory.toFile())
            .redirectOutput(new File("/dev/null")).redirectErrorStream(true);
        process.environment().put("HOME", directory.toString());
        process.environment().put("TMPDIR", directory.toString());
        process.environment().put("HYSTERIA_DISABLE_UPDATE_CHECK", "1");
        if (protocol == Protocol.SUDOKU) {
            process.environment().put("VETROFF_SOCKS_PASSWORD", password);
            process.environment().put("SUDOKU_LOG_LEVEL", "error");
        }
        if (protocol == Protocol.MIERU) {
            process.environment().put("MIERU_CONFIG_JSON_FILE", configPath.toString());
        }
        core = process.start();
        core.getOutputStream().close();
        waitForListener(port, password, cancelled);

        String bridgeConfig = String.format(java.util.Locale.ROOT, """
            tunnel:
              name: vetroff
              mtu: %d
              ipv4: 198.18.0.1
              ipv6: 'fd00:1822::1'
            socks5:
              address: 127.0.0.1
              port: %d
              udp: 'udp'
              username: '%s'
              password: '%s'
            misc:
              log-level: error
            """, mtu, port, USER, password);
        if (protocol == Protocol.NAIVE) {
            bridgeConfig += """
                mapdns:
                  address: 198.18.0.2
                  port: 53
                  network: 198.19.0.0
                  netmask: 255.255.0.0
                  cache-size: 4096
                """;
        }

        Path bridgePath = directory.resolve("bridge.yml");
        write(bridgePath, bridgeConfig);
        bridge = new TProxyService();
        if (!bridge.TProxyStartService(bridgePath.toString(), fd)) {
            throw new IOException("Unable to start TUN bridge");
        }
    }

    private void waitForListener(int port, String password, BooleanSupplier cancelled)
        throws IOException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (core.isAlive() && !cancelled.getAsBoolean() && System.nanoTime() < deadline) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(LOCAL, port), 250);
                socket.setSoTimeout(350);
                var input = socket.getInputStream();
                var output = socket.getOutputStream();
                output.write(new byte[] {5, 1, 2});
                if (input.read() != 5 || input.read() != 2) throw new IOException("SOCKS auth unavailable");
                byte[] userBytes = USER.getBytes(StandardCharsets.US_ASCII);
                byte[] passwordBytes = password.getBytes(StandardCharsets.US_ASCII);
                output.write(new byte[] {1, (byte) userBytes.length});
                output.write(userBytes);
                output.write(passwordBytes.length);
                output.write(passwordBytes);
                if (input.read() == 1 && input.read() == 0) return;
            } catch (IOException ignored) {
                // Retry until the official client has opened its authenticated listener.
            }
            Thread.sleep(100);
        }
        throw new IOException("Official core did not open its local listener");
    }

    boolean running() {
        return core != null && core.isAlive() && bridge != null && bridge.TProxyIsRunning();
    }

    @Override public void close() {
        try {
            if (bridge != null) bridge.TProxyStopService();
        } finally {
            if (core != null) {
                core.destroy();
                try {
                    if (!core.waitFor(1, TimeUnit.SECONDS)) core.destroyForcibly();
                } catch (InterruptedException e) {
                    core.destroyForcibly();
                    Thread.currentThread().interrupt();
                }
            }
            deleteTree(directory.toFile());
        }
    }

    private static int availablePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName(LOCAL))) {
            return socket.getLocalPort();
        }
    }

    private static void write(Path path, String content) throws IOException {
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void deleteTree(File directory) {
        File[] children = directory.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        directory.delete();
    }
}
