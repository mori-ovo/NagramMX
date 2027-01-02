package xyz.nextalone.nagram.mx.proxy;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Persistent data models for NagramMX's built-in sing-box proxy nodes & subscriptions.
 */
public final class MxProxyModels {

    private MxProxyModels() {
    }

    public static class MxProxyNode {
        public String id;
        public String name;
        public String type; // vless, vmess, trojan, shadowsocks, hysteria2, tuic, anytls, socks, http
        public String server;
        public int port;
        public String subscriptionId; // null for manually imported nodes
        public String rawUri;
        public String outboundJson; // canonical sing-box outbound JSON (without runtime tag)
        public int latencyMs = -1; // -1 untested, 0 failed/timeout, >0 ms
        public long lastTestedAt;

        public MxProxyNode() {
            this.id = UUID.randomUUID().toString();
        }

        public String getDisplayType() {
            if (type == null) return "PROXY";
            switch (type) {
                case "shadowsocks":
                    return "SS";
                case "hysteria2":
                    return "HY2";
                case "vmess":
                    return "VMess";
                case "vless":
                    return "VLESS";
                case "trojan":
                    return "Trojan";
                case "tuic":
                    return "TUIC";
                case "anytls":
                    return "AnyTLS";
                case "socks":
                    return "SOCKS5";
                case "http":
                    return "HTTP";
                default:
                    return type.toUpperCase();
            }
        }
    }

    public static class MxProxySubscription {
        public String id;
        public String name;
        public String url;
        public long lastUpdatedAt;
        public int nodeCount;
        public long uploadBytes = -1;
        public long downloadBytes = -1;
        public long totalBytes = -1;
        public long expireTimestamp = -1;
        public boolean autoUpdateEnabled = true;

        public MxProxySubscription() {
            this.id = UUID.randomUUID().toString();
        }

        public boolean hasTrafficInfo() {
            return totalBytes > 0;
        }
    }

    public static class MxProxyState {
        public boolean enabled;
        public String activeNodeId;
        public boolean autoSelectFastest;
        public List<MxProxySubscription> subscriptions = new ArrayList<>();
        public List<MxProxyNode> nodes = new ArrayList<>();
    }

    public static class ParseResult {
        public final List<MxProxyNode> singBoxNodes = new ArrayList<>();
        public final List<String> nativeTelegramLinks = new ArrayList<>();
        public int skippedCount;
    }

    public static class SubscriptionUserInfo {
        public long uploadBytes = -1;
        public long downloadBytes = -1;
        public long totalBytes = -1;
        public long expireTimestamp = -1;
    }
}
