package xyz.nextalone.nagram.mx.proxy;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Generates sing-box v1.14+ compliant JSON configuration with:
 * - Explicit UDP DNS servers (required on Android where /etc/resolv.conf does not exist)
 * - Userspace loopback SOCKS5 inbound (no VPN/TUN permission required)
 * - Selector outbound ("proxy") containing all imported nodes for 1ms runtime switching
 * - Clash REST API on loopback for concurrent real-latency testing and instant switching
 */
public final class MxSingBoxConfigBuilder {

    public static final String SELECTOR_TAG = "proxy";
    public static final String DIRECT_TAG = "direct";
    public static final String DNS_DIRECT_TAG = "dns_direct";

    public static final class BuiltConfig {
        public final String json;
        public final Map<String, String> nodeIdToTag = new LinkedHashMap<>();
        public final String defaultTag;

        BuiltConfig(String json, String defaultTag) {
            this.json = json;
            this.defaultTag = defaultTag;
        }
    }

    private MxSingBoxConfigBuilder() {
    }

    public static BuiltConfig build(
            List<MxProxyModels.MxProxyNode> nodes,
            String activeNodeId,
            int socksPort,
            int apiPort,
            String apiSecret
    ) {
        JsonObject root = new JsonObject();

        // 1. Log
        JsonObject log = new JsonObject();
        log.addProperty("level", "warn");
        log.addProperty("timestamp", true);
        root.add("log", log);

        // 2. DNS (sing-box 1.12+/1.14 modern typed format; avoids /etc/resolv.conf on Android)
        JsonObject dns = new JsonObject();
        JsonArray dnsServers = new JsonArray();

        JsonObject dnsAli = new JsonObject();
        dnsAli.addProperty("tag", DNS_DIRECT_TAG);
        dnsAli.addProperty("type", "udp");
        dnsAli.addProperty("server", "223.5.5.5");
        dnsAli.addProperty("server_port", 53);
        dnsServers.add(dnsAli);

        JsonObject dnsDnspod = new JsonObject();
        dnsDnspod.addProperty("tag", "dns_backup");
        dnsDnspod.addProperty("type", "udp");
        dnsDnspod.addProperty("server", "119.29.29.29");
        dnsDnspod.addProperty("server_port", 53);
        dnsServers.add(dnsDnspod);

        dns.add("servers", dnsServers);
        dns.addProperty("final", DNS_DIRECT_TAG);
        dns.addProperty("strategy", "prefer_ipv4");
        root.add("dns", dns);

        // 3. Inbounds (pure userspace loopback SOCKS5)
        JsonArray inbounds = new JsonArray();
        JsonObject socksIn = new JsonObject();
        socksIn.addProperty("type", "socks");
        socksIn.addProperty("tag", "socks-in");
        socksIn.addProperty("listen", "127.0.0.1");
        socksIn.addProperty("listen_port", socksPort);
        inbounds.add(socksIn);
        root.add("inbounds", inbounds);

        // 4. Outbounds: selector + direct + all valid nodes
        JsonArray outbounds = new JsonArray();
        JsonArray selectorMembers = new JsonArray();
        Map<String, String> idToTag = new LinkedHashMap<>();
        JsonArray nodeOutbounds = new JsonArray();

        String defaultTag = null;
        int idx = 0;
        if (nodes != null) {
            for (MxProxyModels.MxProxyNode node : nodes) {
                if (node == null || node.outboundJson == null || node.outboundJson.trim().isEmpty()) {
                    continue;
                }
                try {
                    JsonObject obj = JsonParser.parseString(node.outboundJson).getAsJsonObject();
                    String tag = "node_" + (idx++);
                    obj.addProperty("tag", tag);
                    nodeOutbounds.add(obj);
                    selectorMembers.add(tag);
                    idToTag.put(node.id, tag);
                    if (node.id != null && node.id.equals(activeNodeId)) {
                        defaultTag = tag;
                    }
                    if (defaultTag == null) {
                        defaultTag = tag;
                    }
                } catch (Throwable ignored) {
                }
            }
        }

        if (selectorMembers.size() == 0) {
            selectorMembers.add(DIRECT_TAG);
            defaultTag = DIRECT_TAG;
        }

        JsonObject selector = new JsonObject();
        selector.addProperty("type", "selector");
        selector.addProperty("tag", SELECTOR_TAG);
        selector.add("outbounds", selectorMembers);
        selector.addProperty("default", defaultTag);
        outbounds.add(selector);

        JsonObject direct = new JsonObject();
        direct.addProperty("type", "direct");
        direct.addProperty("tag", DIRECT_TAG);
        outbounds.add(direct);

        for (int i = 0; i < nodeOutbounds.size(); i++) {
            outbounds.add(nodeOutbounds.get(i));
        }
        root.add("outbounds", outbounds);

        // 5. Route (NO auto_detect_interface — avoids Android 11+ netlink SELinux denials!)
        JsonObject route = new JsonObject();
        route.addProperty("default_domain_resolver", DNS_DIRECT_TAG);
        route.addProperty("final", SELECTOR_TAG);
        root.add("route", route);

        // 6. Experimental Clash API on loopback
        if (apiPort > 0) {
            JsonObject experimental = new JsonObject();
            JsonObject clashApi = new JsonObject();
            clashApi.addProperty("external_controller", "127.0.0.1:" + apiPort);
            if (apiSecret != null && !apiSecret.isEmpty()) {
                clashApi.addProperty("secret", apiSecret);
            }
            experimental.add("clash_api", clashApi);
            root.add("experimental", experimental);
        }

        BuiltConfig built = new BuiltConfig(root.toString(), defaultTag);
        built.nodeIdToTag.putAll(idToTag);
        return built;
    }
}
