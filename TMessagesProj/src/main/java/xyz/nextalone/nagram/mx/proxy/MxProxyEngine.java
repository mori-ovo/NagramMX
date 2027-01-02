package xyz.nextalone.nagram.mx.proxy;

import android.content.Context;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.telegram.messenger.FileLog;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Supervises the bundled sing-box executable (nativeLibraryDir/libsingbox.so) as an
 * isolated userspace loopback SOCKS5 proxy + Clash API controller (zero VPN permission needed).
 */
public final class MxProxyEngine {

    private static final String DELAY_TEST_URL = "https://www.gstatic.com/generate_204";
    private static final int DELAY_TIMEOUT_MS = 5000;

    private final Object lock = new Object();
    private Process process;
    private volatile int socksPort;
    private volatile int apiPort;
    private volatile String apiSecret;
    private volatile Map<String, String> nodeIdToTag = Collections.emptyMap();
    private volatile String lastConfigHash;
    private volatile String lastError;

    public boolean isRunning() {
        synchronized (lock) {
            return process != null && isProcessAlive(process) && socksPort > 0;
        }
    }

    public int getSocksPort() {
        return isRunning() ? socksPort : 0;
    }

    public int getApiPort() {
        return isRunning() ? apiPort : 0;
    }

    public String getLastError() {
        return lastError;
    }

    public String getTagForNode(String nodeId) {
        if (nodeId == null) return null;
        return nodeIdToTag.get(nodeId);
    }

    public boolean hasBinary(Context context) {
        File bin = resolveBinary(context);
        return bin != null && bin.exists() && bin.length() > 0;
    }

    private File resolveBinary(Context context) {
        if (context == null || context.getApplicationInfo() == null) return null;
        String nativeDir = context.getApplicationInfo().nativeLibraryDir;
        if (nativeDir == null || nativeDir.isEmpty()) return null;
        return new File(nativeDir, "libsingbox.so");
    }

    /**
     * Starts or reloads sing-box with the supplied node list and active node.
     * If sing-box is already running with the exact same node set, switches outbound in ~1ms via Clash API.
     *
     * @return local loopback SOCKS5 port (>0 on success, 0 on failure)
     */
    public int startOrReload(Context context, List<MxProxyModels.MxProxyNode> nodes, String activeNodeId) {
        synchronized (lock) {
            File bin = resolveBinary(context);
            if (bin == null || !bin.exists()) {
                lastError = "libsingbox.so not found in nativeLibraryDir";
                FileLog.e("MxProxyEngine: " + lastError);
                return 0;
            }

            String nodesFingerprint = computeNodesFingerprint(nodes);
            if (isRunning() && nodesFingerprint.equals(lastConfigHash)) {
                String tag = nodeIdToTag.get(activeNodeId);
                if (tag != null && switchSelectorLocked(tag)) {
                    lastError = null;
                    return socksPort;
                }
            }

            stopLocked();

            int newSocksPort = findFreePort();
            int newApiPort = findFreePort();
            if (newSocksPort <= 0 || newApiPort <= 0) {
                lastError = "Unable to allocate local loopback ports";
                FileLog.e("MxProxyEngine: " + lastError);
                return 0;
            }
            String newSecret = UUID.randomUUID().toString().replace("-", "");

            MxSingBoxConfigBuilder.BuiltConfig built = MxSingBoxConfigBuilder.build(
                    nodes, activeNodeId, newSocksPort, newApiPort, newSecret
            );

            try {
                File workDir = new File(context.getFilesDir(), "singbox");
                if (!workDir.exists()) {
                    workDir.mkdirs();
                }
                File configFile = new File(workDir, "config.json");
                try (FileOutputStream fos = new FileOutputStream(configFile)) {
                    fos.write(built.json.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }

                ProcessBuilder pb = new ProcessBuilder(
                        bin.getAbsolutePath(),
                        "run",
                        "-c", configFile.getAbsolutePath(),
                        "-D", workDir.getAbsolutePath()
                );
                pb.directory(workDir);
                pb.redirectErrorStream(true);
                Process proc = pb.start();

                this.process = proc;
                this.socksPort = newSocksPort;
                this.apiPort = newApiPort;
                this.apiSecret = newSecret;
                this.nodeIdToTag = built.nodeIdToTag;
                this.lastConfigHash = nodesFingerprint;
                this.lastError = null;

                // Always drain process output so pipe never blocks
                Thread logThread = new Thread(() -> drainProcessOutput(proc), "mx-singbox-log");
                logThread.setDaemon(true);
                logThread.start();

                if (waitForPortReady(newSocksPort, proc, 3000)) {
                    FileLog.d("MxProxyEngine: sing-box started on socks=127.0.0.1:" + newSocksPort + " api=127.0.0.1:" + newApiPort);
                    return newSocksPort;
                } else {
                    lastError = "sing-box failed to open SOCKS5 port";
                    FileLog.e("MxProxyEngine: " + lastError);
                    stopLocked();
                    return 0;
                }
            } catch (Throwable t) {
                lastError = t.getMessage();
                FileLog.e("MxProxyEngine start failed", t);
                stopLocked();
                return 0;
            }
        }
    }

    public boolean switchNode(String nodeId) {
        synchronized (lock) {
            if (!isRunning()) return false;
            String tag = nodeIdToTag.get(nodeId);
            if (tag == null) return false;
            return switchSelectorLocked(tag);
        }
    }

    private boolean switchSelectorLocked(String targetTag) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("http://127.0.0.1:" + apiPort + "/proxies/" + URLEncoder.encode(MxSingBoxConfigBuilder.SELECTOR_TAG, "UTF-8"));
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("PUT");
            conn.setConnectTimeout(2000);
            conn.setReadTimeout(2000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            if (apiSecret != null && !apiSecret.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + apiSecret);
            }
            JsonObject body = new JsonObject();
            body.addProperty("name", targetTag);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } catch (Throwable t) {
            FileLog.e("MxProxyEngine switchSelector failed", t);
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Measures real end-to-end HTTP 204 latency through sing-box Clash API for a node.
     *
     * @return latency in ms (>0), or 0 on timeout/failure
     */
    public int testNodeDelay(String nodeId) {
        int currentApiPort;
        String currentSecret;
        String tag;
        synchronized (lock) {
            if (!isRunning()) return 0;
            currentApiPort = this.apiPort;
            currentSecret = this.apiSecret;
            tag = this.nodeIdToTag.get(nodeId);
        }
        if (tag == null || currentApiPort <= 0) return 0;

        HttpURLConnection conn = null;
        try {
            String urlStr = "http://127.0.0.1:" + currentApiPort
                    + "/proxies/" + URLEncoder.encode(tag, "UTF-8")
                    + "/delay?url=" + URLEncoder.encode(DELAY_TEST_URL, "UTF-8")
                    + "&timeout=" + DELAY_TIMEOUT_MS;
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(DELAY_TIMEOUT_MS + 1500);
            conn.setReadTimeout(DELAY_TIMEOUT_MS + 1500);
            if (currentSecret != null && !currentSecret.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + currentSecret);
            }
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                try (InputStream is = conn.getInputStream();
                     BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    JsonObject obj = JsonParser.parseString(sb.toString()).getAsJsonObject();
                    if (obj.has("delay")) {
                        int delay = obj.get("delay").getAsInt();
                        return Math.max(1, delay);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return 0;
    }

    public void stop() {
        synchronized (lock) {
            stopLocked();
        }
    }

    private void stopLocked() {
        if (process != null) {
            try {
                process.destroy();
            } catch (Throwable ignored) {
            }
            try {
                process.destroyForcibly();
            } catch (Throwable ignored) {
            }
            process = null;
        }
        socksPort = 0;
        apiPort = 0;
        apiSecret = null;
        nodeIdToTag = Collections.emptyMap();
        lastConfigHash = null;
    }

    private void drainProcessOutput(Process proc) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains("FATAL") || line.contains("ERROR") || line.contains("error")) {
                    lastError = line;
                }
                FileLog.d("[sing-box] " + line);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean waitForPortReady(int port, Process proc, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (!isProcessAlive(proc)) {
                return false;
            }
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 150);
                return true;
            } catch (Throwable ignored) {
                try {
                    Thread.sleep(60);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    private static boolean isProcessAlive(Process proc) {
        try {
            proc.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    private static int findFreePort() {
        try (ServerSocket socket = new ServerSocket(0, 0, java.net.InetAddress.getByName("127.0.0.1"))) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String computeNodesFingerprint(List<MxProxyModels.MxProxyNode> nodes) {
        if (nodes == null || nodes.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (MxProxyModels.MxProxyNode n : nodes) {
            if (n == null) continue;
            sb.append(n.id).append(':').append(n.outboundJson != null ? n.outboundJson.hashCode() : 0).append(';');
        }
        return sb.toString();
    }
}
