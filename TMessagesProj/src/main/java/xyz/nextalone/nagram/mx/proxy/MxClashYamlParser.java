package xyz.nextalone.nagram.mx.proxy;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Safe Clash / Clash Meta (mihomo) YAML parser converting `proxies:` entries
 * directly into canonical sing-box v1.14 outbound JSONs.
 */
public final class MxClashYamlParser {

    private MxClashYamlParser() {
    }

    @SuppressWarnings("unchecked")
    public static List<MxProxyModels.MxProxyNode> parseYaml(String yamlText, String subscriptionId) {
        List<MxProxyModels.MxProxyNode> nodes = new ArrayList<>();
        if (yamlText == null || yamlText.trim().isEmpty()) {
            return nodes;
        }
        try {
            LoaderOptions options = new LoaderOptions();
            options.setAllowDuplicateKeys(true);
            options.setMaxAliasesForCollections(200);
            options.setCodePointLimit(10 * 1024 * 1024); // 10 MB cap
            Yaml yaml = new Yaml(new SafeConstructor(options));
            Object loaded = yaml.load(yamlText);
            if (!(loaded instanceof Map)) {
                return nodes;
            }
            Map<String, Object> root = (Map<String, Object>) loaded;
            Object proxiesObj = root.get("proxies");
            if (!(proxiesObj instanceof List)) {
                return nodes;
            }
            List<Object> proxies = (List<Object>) proxiesObj;
            for (Object item : proxies) {
                if (!(item instanceof Map)) continue;
                try {
                    MxProxyModels.MxProxyNode node = convertClashProxy((Map<String, Object>) item, subscriptionId);
                    if (node != null) {
                        nodes.add(node);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return nodes;
    }

    @SuppressWarnings("unchecked")
    private static MxProxyModels.MxProxyNode convertClashProxy(Map<String, Object> p, String subscriptionId) {
        String type = str(p, "type").toLowerCase(Locale.US);
        String name = str(p, "name");
        String server = str(p, "server");
        int port = intVal(p, "port", 0);
        if (type.isEmpty() || server.isEmpty() || port <= 0) {
            return null;
        }
        if (name.isEmpty()) {
            name = server + ":" + port;
        }

        switch (type) {
            case "ss":
                return convertSs(p, name, server, port, subscriptionId);
            case "vmess":
                return convertVmess(p, name, server, port, subscriptionId);
            case "vless":
                return convertVless(p, name, server, port, subscriptionId);
            case "trojan":
                return convertTrojan(p, name, server, port, subscriptionId);
            case "hysteria2":
                return convertHysteria2(p, name, server, port, subscriptionId);
            case "tuic":
                return convertTuic(p, name, server, port, subscriptionId);
            case "anytls":
                return convertAnyTls(p, name, server, port, subscriptionId);
            case "socks5":
                return convertSocks5(p, name, server, port, subscriptionId);
            case "http":
                return convertHttp(p, name, server, port, subscriptionId);
            default:
                return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static MxProxyModels.MxProxyNode convertSs(Map<String, Object> p, String name, String server, int port, String subId) {
        String cipher = str(p, "cipher");
        String password = str(p, "password");
        if (cipher.isEmpty()) return null;

        JsonObject out = new JsonObject();
        out.addProperty("type", "shadowsocks");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        out.addProperty("method", cipher);
        out.addProperty("password", password);

        String plugin = str(p, "plugin");
        Object pluginOptsObj = p.get("plugin-opts");
        if (!plugin.isEmpty() && pluginOptsObj instanceof Map) {
            Map<String, Object> opts = (Map<String, Object>) pluginOptsObj;
            if ("obfs".equalsIgnoreCase(plugin) || "obfs-local".equalsIgnoreCase(plugin)) {
                out.addProperty("plugin", "obfs-local");
                StringBuilder sb = new StringBuilder();
                String mode = str(opts, "mode");
                String host = str(opts, "host");
                if (!mode.isEmpty()) sb.append("obfs=").append(mode);
                if (!host.isEmpty()) {
                    if (sb.length() > 0) sb.append(';');
                    sb.append("obfs-host=").append(host);
                }
                if (sb.length() > 0) out.addProperty("plugin_opts", sb.toString());
            } else if ("v2ray-plugin".equalsIgnoreCase(plugin)) {
                out.addProperty("plugin", "v2ray-plugin");
                StringBuilder sb = new StringBuilder();
                String mode = str(opts, "mode");
                if (!mode.isEmpty()) sb.append("mode=").append(mode);
                if (boolVal(opts, "tls")) {
                    if (sb.length() > 0) sb.append(';');
                    sb.append("tls");
                }
                String host = str(opts, "host");
                if (!host.isEmpty()) {
                    if (sb.length() > 0) sb.append(';');
                    sb.append("host=").append(host);
                }
                String path = str(opts, "path");
                if (!path.isEmpty()) {
                    if (sb.length() > 0) sb.append(';');
                    sb.append("path=").append(path);
                }
                if (sb.length() > 0) out.addProperty("plugin_opts", sb.toString());
            }
        }
        return MxProxyLinkParser.makeNode("shadowsocks", name, server, port, subId, null, out);
    }

    private static MxProxyModels.MxProxyNode convertVmess(Map<String, Object> p, String name, String server, int port, String subId) {
        String uuid = str(p, "uuid");
        if (uuid.isEmpty()) return null;

        JsonObject out = new JsonObject();
        out.addProperty("type", "vmess");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        out.addProperty("uuid", uuid);
        String cipher = str(p, "cipher");
        out.addProperty("security", cipher.isEmpty() ? "auto" : cipher);
        out.addProperty("alter_id", Math.max(0, intVal(p, "alterId", 0)));

        if (boolVal(p, "tls")) {
            String sni = firstNonEmpty(str(p, "servername"), str(p, "sni"), server);
            out.add("tls", MxProxyLinkParser.buildTls(
                    sni, boolVal(p, "skip-cert-verify"), listToCsv(p.get("alpn")),
                    str(p, "client-fingerprint"), false, null, null
            ));
        }

        JsonObject tr = buildClashTransport(p);
        if (tr != null) out.add("transport", tr);
        return MxProxyLinkParser.makeNode("vmess", name, server, port, subId, null, out);
    }

    @SuppressWarnings("unchecked")
    private static MxProxyModels.MxProxyNode convertVless(Map<String, Object> p, String name, String server, int port, String subId) {
        String uuid = str(p, "uuid");
        if (uuid.isEmpty()) return null;

        JsonObject out = new JsonObject();
        out.addProperty("type", "vless");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        out.addProperty("uuid", uuid);

        String flow = str(p, "flow");
        if (!flow.isEmpty()) {
            out.addProperty("flow", flow);
        }

        Map<String, Object> realityOpts = p.get("reality-opts") instanceof Map
                ? (Map<String, Object>) p.get("reality-opts") : null;
        boolean hasReality = realityOpts != null && !str(realityOpts, "public-key").isEmpty();

        if (boolVal(p, "tls") || hasReality) {
            String sni = firstNonEmpty(str(p, "servername"), str(p, "sni"), server);
            out.add("tls", MxProxyLinkParser.buildTls(
                    sni,
                    boolVal(p, "skip-cert-verify"),
                    listToCsv(p.get("alpn")),
                    str(p, "client-fingerprint"),
                    hasReality,
                    hasReality ? str(realityOpts, "public-key") : null,
                    hasReality ? str(realityOpts, "short-id") : null
            ));
        }

        JsonObject tr = buildClashTransport(p);
        if (tr != null) out.add("transport", tr);
        return MxProxyLinkParser.makeNode("vless", name, server, port, subId, null, out);
    }

    @SuppressWarnings("unchecked")
    private static MxProxyModels.MxProxyNode convertTrojan(Map<String, Object> p, String name, String server, int port, String subId) {
        String password = str(p, "password");
        if (password.isEmpty()) return null;

        JsonObject out = new JsonObject();
        out.addProperty("type", "trojan");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        out.addProperty("password", password);

        Map<String, Object> realityOpts = p.get("reality-opts") instanceof Map
                ? (Map<String, Object>) p.get("reality-opts") : null;
        boolean hasReality = realityOpts != null && !str(realityOpts, "public-key").isEmpty();

        String sni = firstNonEmpty(str(p, "sni"), str(p, "servername"), server);
        out.add("tls", MxProxyLinkParser.buildTls(
                sni,
                boolVal(p, "skip-cert-verify"),
                listToCsv(p.get("alpn")),
                str(p, "client-fingerprint"),
                hasReality,
                hasReality ? str(realityOpts, "public-key") : null,
                hasReality ? str(realityOpts, "short-id") : null
        ));

        JsonObject tr = buildClashTransport(p);
        if (tr != null) out.add("transport", tr);
        return MxProxyLinkParser.makeNode("trojan", name, server, port, subId, null, out);
    }

    private static MxProxyModels.MxProxyNode convertHysteria2(Map<String, Object> p, String name, String server, int port, String subId) {
        String password = firstNonEmpty(str(p, "password"), str(p, "auth-str"));
        JsonObject out = new JsonObject();
        out.addProperty("type", "hysteria2");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        if (!password.isEmpty()) {
            out.addProperty("password", password);
        }

        String ports = str(p, "ports");
        if (!ports.isEmpty()) {
            JsonArray arr = new JsonArray();
            for (String part : ports.split(",")) {
                String cleaned = part.trim().replace('-', ':');
                if (!cleaned.isEmpty()) arr.add(cleaned);
            }
            if (arr.size() > 0) out.add("server_ports", arr);
        }

        String obfs = str(p, "obfs");
        String obfsPassword = str(p, "obfs-password");
        if ("salamander".equalsIgnoreCase(obfs) && !obfsPassword.isEmpty()) {
            JsonObject obfsObj = new JsonObject();
            obfsObj.addProperty("type", "salamander");
            obfsObj.addProperty("password", obfsPassword);
            out.add("obfs", obfsObj);
        }

        String sni = firstNonEmpty(str(p, "sni"), str(p, "servername"), server);
        out.add("tls", MxProxyLinkParser.buildTls(
                sni, boolVal(p, "skip-cert-verify"), listToCsv(p.get("alpn")), null, false, null, null
        ));
        return MxProxyLinkParser.makeNode("hysteria2", name, server, port, subId, null, out);
    }

    private static MxProxyModels.MxProxyNode convertTuic(Map<String, Object> p, String name, String server, int port, String subId) {
        String uuid = str(p, "uuid");
        String password = str(p, "password");
        if (uuid.isEmpty()) return null;

        JsonObject out = new JsonObject();
        out.addProperty("type", "tuic");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        out.addProperty("uuid", uuid);
        if (!password.isEmpty()) out.addProperty("password", password);

        String cc = firstNonEmpty(str(p, "congestion-controller"), str(p, "congestion_control"), "bbr");
        out.addProperty("congestion_control", cc);
        String udpMode = firstNonEmpty(str(p, "udp-relay-mode"), str(p, "udp_relay_mode"), "native");
        out.addProperty("udp_relay_mode", udpMode);

        String sni = firstNonEmpty(str(p, "sni"), str(p, "servername"), server);
        String alpn = listToCsv(p.get("alpn"));
        out.add("tls", MxProxyLinkParser.buildTls(
                sni, boolVal(p, "skip-cert-verify"), alpn.isEmpty() ? "h3" : alpn, null, false, null, null
        ));
        return MxProxyLinkParser.makeNode("tuic", name, server, port, subId, null, out);
    }

    private static MxProxyModels.MxProxyNode convertAnyTls(Map<String, Object> p, String name, String server, int port, String subId) {
        String password = str(p, "password");
        if (password.isEmpty()) return null;

        JsonObject out = new JsonObject();
        out.addProperty("type", "anytls");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        out.addProperty("password", password);

        String sni = firstNonEmpty(str(p, "sni"), str(p, "servername"), server);
        out.add("tls", MxProxyLinkParser.buildTls(
                sni, boolVal(p, "skip-cert-verify"), listToCsv(p.get("alpn")),
                str(p, "client-fingerprint"), false, null, null
        ));
        return MxProxyLinkParser.makeNode("anytls", name, server, port, subId, null, out);
    }

    private static MxProxyModels.MxProxyNode convertSocks5(Map<String, Object> p, String name, String server, int port, String subId) {
        JsonObject out = new JsonObject();
        out.addProperty("type", "socks");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        out.addProperty("version", "5");
        String user = str(p, "username");
        String pass = str(p, "password");
        if (!user.isEmpty()) out.addProperty("username", user);
        if (!pass.isEmpty()) out.addProperty("password", pass);
        return MxProxyLinkParser.makeNode("socks", name, server, port, subId, null, out);
    }

    private static MxProxyModels.MxProxyNode convertHttp(Map<String, Object> p, String name, String server, int port, String subId) {
        JsonObject out = new JsonObject();
        out.addProperty("type", "http");
        out.addProperty("server", server);
        out.addProperty("server_port", port);
        String user = str(p, "username");
        String pass = str(p, "password");
        if (!user.isEmpty()) out.addProperty("username", user);
        if (!pass.isEmpty()) out.addProperty("password", pass);
        if (boolVal(p, "tls")) {
            out.add("tls", MxProxyLinkParser.buildTls(
                    firstNonEmpty(str(p, "sni"), server), boolVal(p, "skip-cert-verify"), null, null, false, null, null
            ));
        }
        return MxProxyLinkParser.makeNode("http", name, server, port, subId, null, out);
    }

    @SuppressWarnings("unchecked")
    private static JsonObject buildClashTransport(Map<String, Object> p) {
        String network = str(p, "network").toLowerCase(Locale.US);
        if ("ws".equals(network)) {
            Map<String, Object> ws = p.get("ws-opts") instanceof Map ? (Map<String, Object>) p.get("ws-opts") : null;
            String path = ws != null ? str(ws, "path") : "";
            String host = "";
            if (ws != null && ws.get("headers") instanceof Map) {
                Map<String, Object> headers = (Map<String, Object>) ws.get("headers");
                host = firstNonEmpty(str(headers, "Host"), str(headers, "host"));
            }
            return MxProxyLinkParser.buildTransport("ws", host, path, null, null);
        }
        if ("grpc".equals(network)) {
            Map<String, Object> grpc = p.get("grpc-opts") instanceof Map ? (Map<String, Object>) p.get("grpc-opts") : null;
            String serviceName = grpc != null ? str(grpc, "grpc-service-name") : "";
            return MxProxyLinkParser.buildTransport("grpc", null, null, serviceName, null);
        }
        if ("h2".equals(network) || "http".equals(network)) {
            Map<String, Object> h2 = p.get("h2-opts") instanceof Map
                    ? (Map<String, Object>) p.get("h2-opts")
                    : (p.get("http-opts") instanceof Map ? (Map<String, Object>) p.get("http-opts") : null);
            String host = h2 != null ? listToCsv(h2.get("host")) : "";
            String path = h2 != null ? str(h2, "path") : "";
            return MxProxyLinkParser.buildTransport("http", host, path, null, null);
        }
        return null;
    }

    private static String str(Map<String, Object> map, String key) {
        if (map == null) return "";
        Object val = map.get(key);
        return val == null ? "" : String.valueOf(val).trim();
    }

    private static int intVal(Map<String, Object> map, String key, int def) {
        if (map == null) return def;
        Object val = map.get(key);
        if (val instanceof Number) return ((Number) val).intValue();
        if (val == null) return def;
        try {
            return Integer.parseInt(String.valueOf(val).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean boolVal(Map<String, Object> map, String key) {
        if (map == null) return false;
        Object val = map.get(key);
        if (val instanceof Boolean) return (Boolean) val;
        if (val == null) return false;
        String s = String.valueOf(val).trim().toLowerCase(Locale.US);
        return "true".equals(s) || "1".equals(s) || "yes".equals(s);
    }

    private static String listToCsv(Object val) {
        if (val == null) return "";
        if (val instanceof List) {
            StringBuilder sb = new StringBuilder();
            for (Object item : (List<?>) val) {
                if (item == null) continue;
                String s = String.valueOf(item).trim();
                if (!s.isEmpty()) {
                    if (sb.length() > 0) sb.append(',');
                    sb.append(s);
                }
            }
            return sb.toString();
        }
        return String.valueOf(val).trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }
}
