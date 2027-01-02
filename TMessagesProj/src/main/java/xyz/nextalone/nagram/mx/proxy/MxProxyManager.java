package xyz.nextalone.nagram.mx.proxy;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.google.gson.Gson;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.utils.proxy.ProxySettings;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Central manager for NagramMX's built-in sing-box nodes, subscriptions, latency testing,
 * and thin-hook integration with Telegram's ConnectionsManager.
 */
public final class MxProxyManager {

    public interface Listener {
        void onMxProxyStateChanged();
    }

    public interface ImportCallback {
        void onComplete(int singBoxCount, int nativeCount, String errorMessage);
    }

    public interface SpeedTestCallback {
        void onNodeTested(String nodeId, int latencyMs, int doneCount, int totalCount);
        void onAllFinished(MxProxyModels.MxProxyNode fastestNode);
    }

    private static final String STATE_FILE = "mx_proxies_v1.json";
    private static final Gson GSON = new Gson();
    private static final MxProxyManager INSTANCE = new MxProxyManager();

    private final Object stateLock = new Object();
    private final MxProxyEngine engine = new MxProxyEngine();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final ExecutorService testExecutor = Executors.newFixedThreadPool(8);

    private volatile boolean loaded;
    private MxProxyModels.MxProxyState state = new MxProxyModels.MxProxyState();
    private volatile boolean testingInProgress;

    private MxProxyManager() {
    }

    public static MxProxyManager getInstance() {
        return INSTANCE;
    }

    public void addListener(Listener listener) {
        if (listener != null) listeners.addIfAbsent(listener);
    }

    public void removeListener(Listener listener) {
        if (listener != null) listeners.remove(listener);
    }

    private void notifyListeners() {
        AndroidUtilities.runOnUIThread(() -> {
            for (Listener l : listeners) {
                try {
                    l.onMxProxyStateChanged();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void ensureLoaded() {
        if (loaded) return;
        synchronized (stateLock) {
            if (loaded) return;
            loaded = true;
            Context ctx = ApplicationLoader.applicationContext;
            if (ctx == null) return;
            File file = new File(ctx.getFilesDir(), STATE_FILE);
            if (!file.exists()) return;
            try (FileInputStream fis = new FileInputStream(file)) {
                byte[] bytes = new byte[(int) file.length()];
                int read = fis.read(bytes);
                if (read > 0) {
                    MxProxyModels.MxProxyState parsed = GSON.fromJson(new String(bytes, 0, read, StandardCharsets.UTF_8), MxProxyModels.MxProxyState.class);
                    if (parsed != null) {
                        if (parsed.subscriptions == null) parsed.subscriptions = new ArrayList<>();
                        if (parsed.nodes == null) parsed.nodes = new ArrayList<>();
                        this.state = parsed;
                    }
                }
            } catch (Throwable t) {
                FileLog.e("MxProxyManager load failed", t);
            }
        }
    }

    private void saveStateLocked() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) return;
        try {
            String json = GSON.toJson(state);
            File file = new File(ctx.getFilesDir(), STATE_FILE);
            File tmp = new File(ctx.getFilesDir(), STATE_FILE + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(json.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            }
            if (!tmp.renameTo(file)) {
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(json.getBytes(StandardCharsets.UTF_8));
                    fos.flush();
                }
                tmp.delete();
            }
        } catch (Throwable t) {
            FileLog.e("MxProxyManager save failed", t);
        }
    }

    public boolean isEnabled() {
        ensureLoaded();
        synchronized (stateLock) {
            return state.enabled && !state.nodes.isEmpty();
        }
    }

    public boolean isRunning() {
        return engine.isRunning();
    }

    public int getRunningSocksPort() {
        return engine.getSocksPort();
    }

    public boolean isTesting() {
        return testingInProgress;
    }

    public String getLastEngineError() {
        return engine.getLastError();
    }

    public List<MxProxyModels.MxProxySubscription> getSubscriptions() {
        ensureLoaded();
        synchronized (stateLock) {
            return new ArrayList<>(state.subscriptions);
        }
    }

    public List<MxProxyModels.MxProxyNode> getAllNodes() {
        ensureLoaded();
        synchronized (stateLock) {
            return new ArrayList<>(state.nodes);
        }
    }

    public List<MxProxyModels.MxProxyNode> getNodesForSubscription(String subscriptionId) {
        ensureLoaded();
        synchronized (stateLock) {
            List<MxProxyModels.MxProxyNode> out = new ArrayList<>();
            for (MxProxyModels.MxProxyNode n : state.nodes) {
                if (subscriptionId == null) {
                    if (n.subscriptionId == null) out.add(n);
                } else if (subscriptionId.equals(n.subscriptionId)) {
                    out.add(n);
                }
            }
            return out;
        }
    }

    public MxProxyModels.MxProxyNode getActiveNode() {
        ensureLoaded();
        synchronized (stateLock) {
            if (state.activeNodeId != null) {
                for (MxProxyModels.MxProxyNode n : state.nodes) {
                    if (state.activeNodeId.equals(n.id)) return n;
                }
            }
            return state.nodes.isEmpty() ? null : state.nodes.get(0);
        }
    }

    /**
     * Called from ConnectionsManager.init() on cold start (including NotificationsService wakeups).
     * Returns local loopback SOCKS5 port if sing-box built-in proxy is active, or 0 otherwise.
     */
    public int ensureStartedForTelegram() {
        ensureLoaded();
        List<MxProxyModels.MxProxyNode> snapshot;
        String activeId;
        synchronized (stateLock) {
            if (!state.enabled || state.nodes.isEmpty()) {
                return 0;
            }
            if (TextUtils.isEmpty(state.activeNodeId)) {
                state.activeNodeId = state.nodes.get(0).id;
                saveStateLocked();
            }
            snapshot = new ArrayList<>(state.nodes);
            activeId = state.activeNodeId;
        }
        return engine.startOrReload(ApplicationLoader.applicationContext, snapshot, activeId);
    }

    /**
     * Deactivates sing-box when user explicitly switches to a native Telegram SOCKS5/MTProto proxy.
     */
    public void deactivateForNativeProxy() {
        ensureLoaded();
        boolean changed;
        synchronized (stateLock) {
            changed = state.enabled;
            state.enabled = false;
            if (changed) saveStateLocked();
        }
        engine.stop();
        if (changed) {
            notifyListeners();
        }
    }

    public void setEnabled(boolean enable, Runnable onDone) {
        ensureLoaded();
        Utilities.globalQueue.postRunnable(() -> {
            List<MxProxyModels.MxProxyNode> snapshot;
            String activeId;
            synchronized (stateLock) {
                if (enable && state.nodes.isEmpty()) {
                    state.enabled = false;
                    saveStateLocked();
                    notifyListeners();
                    if (onDone != null) AndroidUtilities.runOnUIThread(onDone);
                    return;
                }
                state.enabled = enable;
                if (enable && TextUtils.isEmpty(state.activeNodeId) && !state.nodes.isEmpty()) {
                    state.activeNodeId = state.nodes.get(0).id;
                }
                saveStateLocked();
                snapshot = new ArrayList<>(state.nodes);
                activeId = state.activeNodeId;
            }

            if (enable) {
                // Disable native Telegram proxy so sing-box owns the connection cleanly
                SharedPreferences prefs = MessagesController.getGlobalMainSettings();
                prefs.edit().putBoolean("proxy_enabled", false).apply();

                int port = engine.startOrReload(ApplicationLoader.applicationContext, snapshot, activeId);
                if (port > 0) {
                    applyLoopbackProxyToTelegram(port);
                } else {
                    synchronized (stateLock) {
                        state.enabled = false;
                        saveStateLocked();
                    }
                    applyLoopbackProxyToTelegram(0);
                }
            } else {
                engine.stop();
                applyLoopbackProxyToTelegram(0);
            }

            notifyListeners();
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
                if (onDone != null) onDone.run();
            });
        });
    }

    public void selectNode(String nodeId, boolean autoEnable, Runnable onDone) {
        ensureLoaded();
        Utilities.globalQueue.postRunnable(() -> {
            List<MxProxyModels.MxProxyNode> snapshot;
            boolean shouldRun;
            synchronized (stateLock) {
                boolean exists = false;
                for (MxProxyModels.MxProxyNode n : state.nodes) {
                    if (nodeId != null && nodeId.equals(n.id)) {
                        exists = true;
                        break;
                    }
                }
                if (!exists) {
                    if (onDone != null) AndroidUtilities.runOnUIThread(onDone);
                    return;
                }
                state.activeNodeId = nodeId;
                if (autoEnable) {
                    state.enabled = true;
                }
                shouldRun = state.enabled;
                saveStateLocked();
                snapshot = new ArrayList<>(state.nodes);
            }

            if (shouldRun) {
                SharedPreferences prefs = MessagesController.getGlobalMainSettings();
                prefs.edit().putBoolean("proxy_enabled", false).apply();
                int port = engine.startOrReload(ApplicationLoader.applicationContext, snapshot, nodeId);
                if (port > 0) {
                    applyLoopbackProxyToTelegram(port);
                } else {
                    synchronized (stateLock) {
                        state.enabled = false;
                        saveStateLocked();
                    }
                    applyLoopbackProxyToTelegram(0);
                }
            }

            notifyListeners();
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
                if (onDone != null) onDone.run();
            });
        });
    }

    private void applyLoopbackProxyToTelegram(int socksPort) {
        if (socksPort > 0) {
            ProxySettings loopback = ProxySettings.builder()
                    .setType(ProxySettings.Type.SOCKS5)
                    .setAddress("127.0.0.1")
                    .setPort(socksPort)
                    .build();
            ConnectionsManager.setProxySettings(true, loopback);
        } else {
            ConnectionsManager.setProxySettings(false, null);
        }
    }

    public void importRawText(String text, ImportCallback callback) {
        ensureLoaded();
        Utilities.globalQueue.postRunnable(() -> {
            try {
                MxProxyModels.ParseResult parsed = MxProxyLinkParser.parseAny(text, null);
                int nativeCount = importNativeTelegramLinks(parsed.nativeTelegramLinks);
                int singBoxCount = 0;

                if (!parsed.singBoxNodes.isEmpty()) {
                    synchronized (stateLock) {
                        for (MxProxyModels.MxProxyNode node : parsed.singBoxNodes) {
                            state.nodes.add(0, node);
                            singBoxCount++;
                        }
                        if (TextUtils.isEmpty(state.activeNodeId) && !state.nodes.isEmpty()) {
                            state.activeNodeId = state.nodes.get(0).id;
                        }
                        saveStateLocked();
                    }
                    if (isEnabled()) {
                        reloadEngineIfRunning();
                    }
                    notifyListeners();
                }
                if (nativeCount > 0) {
                    AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged));
                }
                int finalSb = singBoxCount;
                int finalNative = nativeCount;
                if (callback != null) {
                    AndroidUtilities.runOnUIThread(() -> callback.onComplete(finalSb, finalNative, null));
                }
            } catch (Throwable t) {
                FileLog.e("MxProxyManager importRawText failed", t);
                if (callback != null) {
                    AndroidUtilities.runOnUIThread(() -> callback.onComplete(0, 0, t.getMessage()));
                }
            }
        });
    }

    public void addSubscriptionAndUpdate(String name, String url, ImportCallback callback) {
        ensureLoaded();
        MxProxyModels.MxProxySubscription sub = new MxProxyModels.MxProxySubscription();
        sub.name = !TextUtils.isEmpty(name) ? name.trim() : deriveSubscriptionName(url);
        sub.url = url != null ? url.trim() : "";
        synchronized (stateLock) {
            state.subscriptions.add(0, sub);
            saveStateLocked();
        }
        notifyListeners();
        updateSubscription(sub.id, callback);
    }

    public void editSubscriptionAndUpdate(String subscriptionId, String newName, String newUrl, ImportCallback callback) {
        ensureLoaded();
        synchronized (stateLock) {
            for (MxProxyModels.MxProxySubscription s : state.subscriptions) {
                if (subscriptionId != null && subscriptionId.equals(s.id)) {
                    if (!TextUtils.isEmpty(newName)) s.name = newName.trim();
                    if (!TextUtils.isEmpty(newUrl)) s.url = newUrl.trim();
                    saveStateLocked();
                    break;
                }
            }
        }
        notifyListeners();
        updateSubscription(subscriptionId, callback);
    }

    public void updateSubscription(String subscriptionId, ImportCallback callback) {
        ensureLoaded();
        Utilities.globalQueue.postRunnable(() -> {
            MxProxyModels.MxProxySubscription target = null;
            synchronized (stateLock) {
                for (MxProxyModels.MxProxySubscription s : state.subscriptions) {
                    if (subscriptionId != null && subscriptionId.equals(s.id)) {
                        target = s;
                        break;
                    }
                }
            }
            if (target == null || TextUtils.isEmpty(target.url)) {
                if (callback != null) {
                    AndroidUtilities.runOnUIThread(() -> callback.onComplete(0, 0, "Subscription not found"));
                }
                return;
            }
            try {
                MxSubscriptionFetcher.FetchResult res = MxSubscriptionFetcher.fetch(
                        target.url, target.id, engine.getSocksPort()
                );
                int nativeCount = importNativeTelegramLinks(res.parsed.nativeTelegramLinks);
                int singBoxCount = res.parsed.singBoxNodes.size();

                synchronized (stateLock) {
                    // Replace old nodes of this subscription, preserving active selection by name if possible
                    String oldActiveName = null;
                    for (MxProxyModels.MxProxyNode n : state.nodes) {
                        if (n.id != null && n.id.equals(state.activeNodeId) && target.id.equals(n.subscriptionId)) {
                            oldActiveName = n.name;
                            break;
                        }
                    }
                    Iterator<MxProxyModels.MxProxyNode> it = state.nodes.iterator();
                    while (it.hasNext()) {
                        MxProxyModels.MxProxyNode n = it.next();
                        if (target.id.equals(n.subscriptionId)) {
                            it.remove();
                        }
                    }
                    state.nodes.addAll(res.parsed.singBoxNodes);

                    if (oldActiveName != null) {
                        boolean matched = false;
                        for (MxProxyModels.MxProxyNode n : res.parsed.singBoxNodes) {
                            if (oldActiveName.equals(n.name)) {
                                state.activeNodeId = n.id;
                                matched = true;
                                break;
                            }
                        }
                        if (!matched && !res.parsed.singBoxNodes.isEmpty()) {
                            state.activeNodeId = res.parsed.singBoxNodes.get(0).id;
                        }
                    } else if (TextUtils.isEmpty(state.activeNodeId) && !state.nodes.isEmpty()) {
                        state.activeNodeId = state.nodes.get(0).id;
                    }

                    target.lastUpdatedAt = System.currentTimeMillis();
                    target.nodeCount = singBoxCount;
                    if (res.userInfo != null) {
                        target.uploadBytes = res.userInfo.uploadBytes;
                        target.downloadBytes = res.userInfo.downloadBytes;
                        target.totalBytes = res.userInfo.totalBytes;
                        target.expireTimestamp = res.userInfo.expireTimestamp;
                    }
                    if (!TextUtils.isEmpty(res.suggestedName) && isGenericName(target.name)) {
                        target.name = res.suggestedName;
                    }
                    saveStateLocked();
                }

                if (isEnabled()) {
                    reloadEngineIfRunning();
                }
                notifyListeners();
                if (nativeCount > 0) {
                    AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged));
                }
                if (callback != null) {
                    AndroidUtilities.runOnUIThread(() -> callback.onComplete(singBoxCount, nativeCount, null));
                }
            } catch (Throwable t) {
                FileLog.e("MxProxyManager updateSubscription failed", t);
                if (callback != null) {
                    AndroidUtilities.runOnUIThread(() -> callback.onComplete(0, 0, t.getMessage()));
                }
            }
        });
    }

    public void deleteSubscription(String subscriptionId) {
        ensureLoaded();
        Utilities.globalQueue.postRunnable(() -> {
            boolean needReload = false;
            boolean needStop = false;
            synchronized (stateLock) {
                Iterator<MxProxyModels.MxProxySubscription> sit = state.subscriptions.iterator();
                while (sit.hasNext()) {
                    if (subscriptionId.equals(sit.next().id)) sit.remove();
                }
                Iterator<MxProxyModels.MxProxyNode> nit = state.nodes.iterator();
                while (nit.hasNext()) {
                    MxProxyModels.MxProxyNode n = nit.next();
                    if (subscriptionId.equals(n.subscriptionId)) {
                        if (n.id.equals(state.activeNodeId)) {
                            state.activeNodeId = null;
                        }
                        nit.remove();
                    }
                }
                if (state.nodes.isEmpty()) {
                    state.enabled = false;
                    needStop = true;
                } else {
                    if (state.activeNodeId == null) {
                        state.activeNodeId = state.nodes.get(0).id;
                    }
                    needReload = state.enabled;
                }
                saveStateLocked();
            }
            if (needStop) {
                engine.stop();
                applyLoopbackProxyToTelegram(0);
            } else if (needReload) {
                reloadEngineIfRunning();
            }
            notifyListeners();
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged));
        });
    }

    public void deleteNode(String nodeId) {
        ensureLoaded();
        Utilities.globalQueue.postRunnable(() -> {
            boolean needReload = false;
            boolean needStop = false;
            synchronized (stateLock) {
                Iterator<MxProxyModels.MxProxyNode> it = state.nodes.iterator();
                while (it.hasNext()) {
                    MxProxyModels.MxProxyNode n = it.next();
                    if (nodeId.equals(n.id)) {
                        it.remove();
                        if (nodeId.equals(state.activeNodeId)) {
                            state.activeNodeId = null;
                        }
                        break;
                    }
                }
                if (state.nodes.isEmpty()) {
                    state.enabled = false;
                    needStop = true;
                } else {
                    if (state.activeNodeId == null) {
                        state.activeNodeId = state.nodes.get(0).id;
                    }
                    needReload = state.enabled;
                }
                saveStateLocked();
            }
            if (needStop) {
                engine.stop();
                applyLoopbackProxyToTelegram(0);
            } else if (needReload) {
                reloadEngineIfRunning();
            }
            notifyListeners();
        });
    }

    /**
     * Batch tests real HTTP 204 latency for target nodes via sing-box Clash API.
     * If sing-box isn't running yet, starts it temporarily for testing and stops afterward if disabled.
     */
    public void testNodes(List<MxProxyModels.MxProxyNode> targetNodes, boolean autoSelectBest, SpeedTestCallback callback) {
        ensureLoaded();
        if (targetNodes == null || targetNodes.isEmpty()) {
            if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onAllFinished(null));
            return;
        }
        testingInProgress = true;
        notifyListeners();

        Utilities.globalQueue.postRunnable(() -> {
            List<MxProxyModels.MxProxyNode> allNodes;
            String activeId;
            boolean wasEnabled;
            synchronized (stateLock) {
                allNodes = new ArrayList<>(state.nodes);
                activeId = state.activeNodeId;
                wasEnabled = state.enabled;
            }

            boolean startedTemporarily = false;
            if (!engine.isRunning()) {
                int port = engine.startOrReload(ApplicationLoader.applicationContext, allNodes, activeId);
                if (port <= 0) {
                    testingInProgress = false;
                    notifyListeners();
                    if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onAllFinished(null));
                    return;
                }
                startedTemporarily = !wasEnabled;
            } else {
                // Ensure newly added nodes are loaded in the running engine
                engine.startOrReload(ApplicationLoader.applicationContext, allNodes, activeId);
            }

            final int total = targetNodes.size();
            final AtomicInteger done = new AtomicInteger(0);
            final List<MxProxyModels.MxProxyNode> tested = Collections.synchronizedList(new ArrayList<>());
            final boolean finalStartedTemp = startedTemporarily;

            for (MxProxyModels.MxProxyNode node : targetNodes) {
                testExecutor.execute(() -> {
                    int ms = engine.testNodeDelay(node.id);
                    long now = System.currentTimeMillis();
                    synchronized (stateLock) {
                        for (MxProxyModels.MxProxyNode stored : state.nodes) {
                            if (stored.id.equals(node.id)) {
                                stored.latencyMs = ms;
                                stored.lastTestedAt = now;
                                if (ms > 0) tested.add(stored);
                                break;
                            }
                        }
                    }
                    int count = done.incrementAndGet();
                    if (callback != null) {
                        AndroidUtilities.runOnUIThread(() -> callback.onNodeTested(node.id, ms, count, total));
                    }
                    if (count == total) {
                        MxProxyModels.MxProxyNode fastest = null;
                        synchronized (tested) {
                            for (MxProxyModels.MxProxyNode n : tested) {
                                if (n.latencyMs > 0 && (fastest == null || n.latencyMs < fastest.latencyMs)) {
                                    fastest = n;
                                }
                            }
                        }
                        synchronized (stateLock) {
                            saveStateLocked();
                        }
                        if (autoSelectBest && fastest != null) {
                            final MxProxyModels.MxProxyNode best = fastest;
                            selectNode(best.id, true, () -> {
                                testingInProgress = false;
                                notifyListeners();
                                if (callback != null) callback.onAllFinished(best);
                            });
                        } else {
                            if (finalStartedTemp && !isEnabled()) {
                                engine.stop();
                            }
                            testingInProgress = false;
                            notifyListeners();
                            final MxProxyModels.MxProxyNode best = fastest;
                            if (callback != null) {
                                AndroidUtilities.runOnUIThread(() -> callback.onAllFinished(best));
                            }
                        }
                    }
                });
            }
        });
    }

    private void reloadEngineIfRunning() {
        List<MxProxyModels.MxProxyNode> snapshot;
        String activeId;
        synchronized (stateLock) {
            if (!state.enabled || state.nodes.isEmpty()) return;
            snapshot = new ArrayList<>(state.nodes);
            activeId = state.activeNodeId;
        }
        int port = engine.startOrReload(ApplicationLoader.applicationContext, snapshot, activeId);
        if (port > 0) {
            applyLoopbackProxyToTelegram(port);
        }
    }

    private int importNativeTelegramLinks(List<String> links) {
        if (links == null || links.isEmpty()) return 0;
        int count = 0;
        for (String link : links) {
            try {
                SharedConfig.ProxyInfo info = SharedConfig.ProxyInfo.fromUrl(link);
                if (info != null) {
                    SharedConfig.addProxy(info);
                    count++;
                }
            } catch (Throwable ignored) {
            }
        }
        return count;
    }

    private static String deriveSubscriptionName(String url) {
        try {
            java.net.URI uri = java.net.URI.create(url.trim());
            if (uri.getHost() != null && !uri.getHost().isEmpty()) {
                return uri.getHost();
            }
        } catch (Throwable ignored) {
        }
        return "Subscription";
    }

    private static boolean isGenericName(String name) {
        return name == null || name.isEmpty() || "Subscription".equals(name) || name.contains(".");
    }
}
