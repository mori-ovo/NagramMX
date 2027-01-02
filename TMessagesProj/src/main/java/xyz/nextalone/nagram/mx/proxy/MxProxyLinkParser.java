package xyz.nextalone.nagram.mx.proxy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Multi-format parser supporting:
 * - Single or multi-line URIs: vless://, vmess://, trojan://, ss://, hysteria2://, hy2://, tuic://, anytls://, socks://, socks5://
 * - Base64-encoded subscription payloads
 * - Clash / Clash Meta YAML subscriptions (delegated to MxClashYamlParser)
 * - sing-box JSON configs (extracting proxy outbounds)
 * - Telegram native proxy links (tg://proxy, tg://socks, https://t.me/proxy, https://t.me/socks)
 */
public final class MxProxyLinkParser {

    private MxProxyLinkParser() {
    }

    public static MxProxyModels.ParseResult parseAny(String rawInput, String subscriptionId) {
        MxProxyModels.ParseResult result = new MxProxyModels.ParseResult();
        if (rawInput == null) {
            return result;
        }
        String trimmed = rawInput.trim();
        if (trimmed.isEmpty()) {
            return result;
        }

        // 1. Check sing-box JSON config format
        if (trimmed.startsWith("{") && trimmed.contains("\"outbounds\"")) {
            if (tryParseSingBoxJson(trimmed, subscriptionId, result)) {
                return result;
            }
        }

        // 2. Check Clash YAML format
        if (looksLikeClashYaml(trimmed)) {
            List<MxProxyModels.MxProxyNode> yamlNodes = MxClashYamlParser.parseYaml(trimmed, subscriptionId);
            if (!yamlNodes.isEmpty()) {
                result.singBoxNodes.addAll(yamlNodes);
                return result;
            }
        }

        // 3. Try direct line-by-line URI parsing
        parseLines(trimmed, subscriptionId, result);
        if (!result.singBoxNodes.isEmpty() || !result.nativeTelegramLinks.isEmpty()) {
            return result;
        }

        // 4. Try Base64 decoding (standard airport subscription format)
        String decoded = tryBase64DecodeToUtf8(trimmed);
        if (decoded != null && !decoded.equals(trimmed)) {
            String decodedTrimmed = decoded.trim();
            if (looksLikeClashYaml(decodedTrimmed)) {
                List<MxProxyModels.MxProxyNode> yamlNodes = MxClashYamlParser.parseYaml(decodedTrimmed, subscriptionId);
                if (!yamlNodes.isEmpty()) {
                    result.singBoxNodes.addAll(yamlNodes);
                    return result;
                }
            }
            parseLines(decodedTrimmed, subscriptionId, result);
        }

        return result;
    }

    private static boolean looksLikeClashYaml(String text) {
        return text.contains("proxies:") && (text.contains("- name:") || text.contains("-\n") || text.contains("server:") || text.contains("type:"));
    }

    private static boolean tryParseSingBoxJson(String json, String subscriptionId, MxProxyModels.ParseResult result) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("outbounds") || !root.get("outbounds").isJsonArray()) {
                return false;
            }
            JsonArray outbounds = root.getAsJsonArray("outbounds");
            int added = 0;
            for (JsonElement elem : outbounds) {
                if (!elem.isJsonObject()) continue;
                JsonObject obj = elem.getAsJsonObject();
                String type = getString(obj, "type");
                if (type == null || !isSupportedSingBoxProxyType(type)) continue;
                String server = getString(obj, "server");
                int port = getInt(obj, "server_port", 0);
                if (isEmpty(server) || port <= 0) continue;

                JsonObject copy = obj.deepCopy();
                String tag = getString(copy, "tag");
                copy.remove("tag");

                MxProxyModels.MxProxyNode node = new MxProxyModels.MxProxyNode();
                node.name = isEmpty(tag) ? (type + " " + server + ":" + port) : tag;
                node.type = type;
                node.server = server;
                node.port = port;
                node.subscriptionId = subscriptionId;
                node.outboundJson = copy.toString();
                result.singBoxNodes.add(node);
                added++;
            }
            return added > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isSupportedSingBoxProxyType(String type) {
        switch (type) {
            case "vless":
            case "vmess":
            case "trojan":
            case "shadowsocks":
            case "hysteria2":
            case "tuic":
            case "anytls":
            case "socks":
            case "http":
                return true;
            default:
                return false;
        }
    }

    private static void parseLines(String text, String subscriptionId, MxProxyModels.ParseResult result) {
        String[] lines = text.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            // Also split space-separated links on the same line if multiple schemes appear
            String lower = line.toLowerCase(Locale.US);
            if (isTelegramNativeLink(lower)) {
                result.nativeTelegramLinks.add(line);
                continue;
            }
            if (isSupportedUriScheme(lower)) {
                MxProxyModels.MxProxyNode node = parseSingleUri(line, subscriptionId);
                if (node != null) {
                    result.singBoxNodes.add(node);
                } else {
                    result.skippedCount++;
                }
            }
        }
    }

    public static boolean isTelegramNativeLink(String lowerLine) {
        return lowerLine.startsWith("tg://proxy")
                || lowerLine.startsWith("tg://socks")
                || lowerLine.startsWith("https://t.me/proxy")
                || lowerLine.startsWith("https://t.me/socks")
                || lowerLine.startsWith("https://t.me/webproxy");
    }

    public static boolean isSupportedUriScheme(String lowerLine) {
        return lowerLine.startsWith("vless://")
                || lowerLine.startsWith("vmess://")
                || lowerLine.startsWith("trojan://")
                || lowerLine.startsWith("ss://")
                || lowerLine.startsWith("hysteria2://")
                || lowerLine.startsWith("hy2://")
                || lowerLine.startsWith("tuic://")
                || lowerLine.startsWith("anytls://")
                || lowerLine.startsWith("socks5://")
                || lowerLine.startsWith("socks://");
    }

    public static MxProxyModels.MxProxyNode parseSingleUri(String uriStr, String subscriptionId) {
        if (uriStr == null) return null;
        String trimmed = uriStr.trim();
        String lower = trimmed.toLowerCase(Locale.US);
        try {
            if (lower.startsWith("vless://")) {
                return parseVless(trimmed, subscriptionId);
            } else if (lower.startsWith("vmess://")) {
                return parseVmess(trimmed, subscriptionId);
            } else if (lower.startsWith("trojan://")) {
                return parseTrojan(trimmed, subscriptionId);
            } else if (lower.startsWith("ss://")) {
                return parseShadowsocks(trimmed, subscriptionId);
            } else if (lower.startsWith("hysteria2://") || lower.startsWith("hy2://")) {
                return parseHysteria2(trimmed, subscriptionId);
            } else if (lower.startsWith("tuic://")) {
                return parseTuic(trimmed, subscriptionId);
            } else if (lower.startsWith("anytls://")) {
                return parseAnyTls(trimmed, subscriptionId);
            } else if (lower.startsWith("socks5://") || lower.startsWith("socks://")) {
                return parseSocks(trimmed, subscriptionId);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static MxProxyModels.MxProxyNode parseVless(String uriStr, String subscriptionId) {
        ParsedUrl u = splitUrl(uriStr);
        if (u == null || isEmpty(u.host) || u.port <= 0 || isEmpty(u.userInfo)) {
            return null;
        }
        Map<String, String> q = parseQuery(u.query);
        String uuid = urlDecode(u.userInfo);
        String name = !isEmpty(u.fragment) ? u.fragment : (u.host + ":" + u.port);

        JsonObject out = new JsonObject();
        out.addProperty("type", "vless");
        out.addProperty("server", u.host);
        out.addProperty("server_port", u.port);
        out.addProperty("uuid", uuid);

        String flow = q.get("flow");
        if (!isEmpty(flow)) {
            out.addProperty("flow", flow);
        }

        String security = lowerOrEmpty(q.get("security"));
        if ("tls".equals(security) || "reality".equals(security)) {
            JsonObject tls = buildTls(
                    firstNonEmpty(q.get("sni"), q.get("peer"), u.host),
                    parseBool(firstNonEmpty(q.get("allowInsecure"), q.get("insecure"))),
                    q.get("alpn"),
                    q.get("fp"),
                    "reality".equals(security),
                    q.get("pbk"),
                    q.get("sid")
            );
            out.add("tls", tls);
        }

        JsonObject transport = buildTransport(
                q.get("type"),
                q.get("host"),
                q.get("path"),
                q.get("serviceName"),
                q.get("headerType")
        );
        if (transport != null) {
            out.add("transport", transport);
        }

        return makeNode("vless", name, u.host, u.port, subscriptionId, uriStr, out);
    }

    private static MxProxyModels.MxProxyNode parseVmess(String uriStr, String subscriptionId) {
        String payload = uriStr.substring("vmess://".length()).trim();
        // V2RayN Base64 JSON format
        String decoded = tryBase64DecodeToUtf8(payload);
        if (decoded != null && decoded.trim().startsWith("{")) {
            JsonObject obj = JsonParser.parseString(decoded.trim()).getAsJsonObject();
            String server = getString(obj, "add");
            int port = getInt(obj, "port", 0);
            String uuid = getString(obj, "id");
            if (isEmpty(server) || port <= 0 || isEmpty(uuid)) {
                return null;
            }
            String ps = getString(obj, "ps");
            String name = !isEmpty(ps) ? ps : (server + ":" + port);
            int aid = getInt(obj, "aid", 0);
            String scy = firstNonEmpty(getString(obj, "scy"), "auto");

            JsonObject out = new JsonObject();
            out.addProperty("type", "vmess");
            out.addProperty("server", server);
            out.addProperty("server_port", port);
            out.addProperty("uuid", uuid);
            out.addProperty("security", scy);
            out.addProperty("alter_id", Math.max(0, aid));

            String tlsStr = lowerOrEmpty(getString(obj, "tls"));
            if ("tls".equals(tlsStr) || "1".equals(tlsStr) || "true".equals(tlsStr)) {
                JsonObject tls = buildTls(
                        firstNonEmpty(getString(obj, "sni"), getString(obj, "host"), server),
                        parseBool(firstNonEmpty(getString(obj, "skip-cert-verify"), getString(obj, "insecure"))),
                        getString(obj, "alpn"),
                        getString(obj, "fp"),
                        false, null, null
                );
                out.add("tls", tls);
            }

            String net = getString(obj, "net");
            String host = getString(obj, "host");
            String path = getString(obj, "path");
            String typeHeader = getString(obj, "type");
            JsonObject transport = buildTransport(net, host, path, path, typeHeader);
            if (transport != null) {
                out.add("transport", transport);
            }
            return makeNode("vmess", name, server, port, subscriptionId, uriStr, out);
        }

        // Standard URI fallback: vmess://uuid@host:port?encryption=...
        ParsedUrl u = splitUrl(uriStr);
        if (u == null || isEmpty(u.host) || u.port <= 0 || isEmpty(u.userInfo)) {
            return null;
        }
        Map<String, String> q = parseQuery(u.query);
        String name = !isEmpty(u.fragment) ? u.fragment : (u.host + ":" + u.port);
        JsonObject out = new JsonObject();
        out.addProperty("type", "vmess");
        out.addProperty("server", u.host);
        out.addProperty("server_port", u.port);
        out.addProperty("uuid", urlDecode(u.userInfo));
        out.addProperty("security", firstNonEmpty(q.get("encryption"), "auto"));
        out.addProperty("alter_id", 0);

        String security = lowerOrEmpty(q.get("security"));
        if ("tls".equals(security)) {
            out.add("tls", buildTls(
                    firstNonEmpty(q.get("sni"), u.host),
                    parseBool(firstNonEmpty(q.get("allowInsecure"), q.get("insecure"))),
                    q.get("alpn"), q.get("fp"), false, null, null
            ));
        }
        JsonObject transport = buildTransport(q.get("type"), q.get("host"), q.get("path"), q.get("serviceName"), q.get("headerType"));
        if (transport != null) {
            out.add("transport", transport);
        }
        return makeNode("vmess", name, u.host, u.port, subscriptionId, uriStr, out);
    }

    private static MxProxyModels.MxProxyNode parseTrojan(String uriStr, String subscriptionId) {
        ParsedUrl u = splitUrl(uriStr);
        if (u == null || isEmpty(u.host) || u.port <= 0 || isEmpty(u.userInfo)) {
            return null;
        }
        Map<String, String> q = parseQuery(u.query);
        String password = urlDecode(u.userInfo);
        String name = !isEmpty(u.fragment) ? u.fragment : (u.host + ":" + u.port);

        JsonObject out = new JsonObject();
        out.addProperty("type", "trojan");
        out.addProperty("server", u.host);
        out.addProperty("server_port", u.port);
        out.addProperty("password", password);

        String security = lowerOrEmpty(q.get("security"));
        if (!"none".equals(security)) {
            out.add("tls", buildTls(
                    firstNonEmpty(q.get("sni"), q.get("peer"), u.host),
                    parseBool(firstNonEmpty(q.get("allowInsecure"), q.get("insecure"))),
                    q.get("alpn"),
                    q.get("fp"),
                    "reality".equals(security),
                    q.get("pbk"),
                    q.get("sid")
            ));
        }

        JsonObject transport = buildTransport(q.get("type"), q.get("host"), q.get("path"), q.get("serviceName"), q.get("headerType"));
        if (transport != null) {
            out.add("transport", transport);
        }
        return makeNode("trojan", name, u.host, u.port, subscriptionId, uriStr, out);
    }

    private static MxProxyModels.MxProxyNode parseShadowsocks(String uriStr, String subscriptionId) {
        String body = uriStr.substring("ss://".length()).trim();
        String fragment = "";
        int hashIdx = body.indexOf('#');
        if (hashIdx >= 0) {
            fragment = urlDecode(body.substring(hashIdx + 1));
            body = body.substring(0, hashIdx);
        }
        String query = "";
        int qIdx = body.indexOf('?');
        if (qIdx >= 0) {
            query = body.substring(qIdx + 1);
            body = body.substring(0, qIdx);
        }

        String method;
        String password;
        String host;
        int port;

        int atIdx = body.lastIndexOf('@');
        if (atIdx >= 0) {
            // SIP002: base64(method:password)@host:port or method:password@host:port
            String userPart = body.substring(0, atIdx);
            String hostPort = body.substring(atIdx + 1);
            if (hostPort.endsWith("/")) {
                hostPort = hostPort.substring(0, hostPort.length() - 1);
            }
            HostPort hp = parseHostPort(hostPort);
            if (hp == null) return null;
            host = hp.host;
            port = hp.port;

            String decodedUser = userPart.contains(":") ? urlDecode(userPart) : tryBase64DecodeToUtf8(userPart);
            if (decodedUser == null || !decodedUser.contains(":")) {
                decodedUser = urlDecode(userPart);
            }
            int colon = decodedUser.indexOf(':');
            if (colon <= 0) return null;
            method = decodedUser.substring(0, colon);
            password = decodedUser.substring(colon + 1);
        } else {
            // Legacy: ss://base64(method:password@host:port)
            String decoded = tryBase64DecodeToUtf8(body);
            if (decoded == null) return null;
            int innerAt = decoded.lastIndexOf('@');
            if (innerAt <= 0) return null;
            String userPart = decoded.substring(0, innerAt);
            HostPort hp = parseHostPort(decoded.substring(innerAt + 1));
            if (hp == null) return null;
            host = hp.host;
            port = hp.port;
            int colon = userPart.indexOf(':');
            if (colon <= 0) return null;
            method = userPart.substring(0, colon);
            password = userPart.substring(colon + 1);
        }

        if (isEmpty(host) || port <= 0 || isEmpty(method)) return null;
        String name = !isEmpty(fragment) ? fragment : (host + ":" + port);

        JsonObject out = new JsonObject();
        out.addProperty("type", "shadowsocks");
        out.addProperty("server", host);
        out.addProperty("server_port", port);
        out.addProperty("method", method);
        out.addProperty("password", password != null ? password : "");

        Map<String, String> q = parseQuery(query);
        String plugin = q.get("plugin");
        if (!isEmpty(plugin)) {
            int semi = plugin.indexOf(';');
            String pluginName = semi > 0 ? plugin.substring(0, semi) : plugin;
            String pluginOpts = semi > 0 ? plugin.substring(semi + 1) : "";
            if ("simple-obfs".equals(pluginName)) {
                pluginName = "obfs-local";
            }
            if ("obfs-local".equals(pluginName) || "v2ray-plugin".equals(pluginName)) {
                out.addProperty("plugin", pluginName);
                if (!isEmpty(pluginOpts)) {
                    out.addProperty("plugin_opts", pluginOpts);
                }
            }
        }

        return makeNode("shadowsocks", name, host, port, subscriptionId, uriStr, out);
    }

    private static MxProxyModels.MxProxyNode parseHysteria2(String uriStr, String subscriptionId) {
        ParsedUrl u = splitUrl(uriStr);
        if (u == null || isEmpty(u.host) || u.port <= 0) {
            return null;
        }
        Map<String, String> q = parseQuery(u.query);
        String password = urlDecode(u.userInfo != null ? u.userInfo : "");
        String name = !isEmpty(u.fragment) ? u.fragment : (u.host + ":" + u.port);

        JsonObject out = new JsonObject();
        out.addProperty("type", "hysteria2");
        out.addProperty("server", u.host);
        out.addProperty("server_port", u.port);
        if (!isEmpty(password)) {
            out.addProperty("password", password);
        }

        String mport = firstNonEmpty(q.get("mport"), q.get("ports"));
        if (!isEmpty(mport)) {
            JsonArray portsArr = new JsonArray();
            for (String part : mport.split(",")) {
                String p = part.trim().replace('-', ':');
                if (!p.isEmpty()) portsArr.add(p);
            }
            if (portsArr.size() > 0) {
                out.add("server_ports", portsArr);
            }
        }

        String obfs = q.get("obfs");
        String obfsPass = q.get("obfs-password");
        if ("salamander".equalsIgnoreCase(obfs) && !isEmpty(obfsPass)) {
            JsonObject obfsObj = new JsonObject();
            obfsObj.addProperty("type", "salamander");
            obfsObj.addProperty("password", obfsPass);
            out.add("obfs", obfsObj);
        }

        out.add("tls", buildTls(
                firstNonEmpty(q.get("sni"), u.host),
                parseBool(firstNonEmpty(q.get("insecure"), q.get("allowInsecure"))),
                q.get("alpn"),
                null,
                false, null, null
        ));

        return makeNode("hysteria2", name, u.host, u.port, subscriptionId, uriStr, out);
    }

    private static MxProxyModels.MxProxyNode parseTuic(String uriStr, String subscriptionId) {
        ParsedUrl u = splitUrl(uriStr);
        if (u == null || isEmpty(u.host) || u.port <= 0 || isEmpty(u.userInfo)) {
            return null;
        }
        Map<String, String> q = parseQuery(u.query);
        String userInfo = urlDecode(u.userInfo);
        String uuid = userInfo;
        String password = "";
        int colon = userInfo.indexOf(':');
        if (colon >= 0) {
            uuid = userInfo.substring(0, colon);
            password = userInfo.substring(colon + 1);
        }
        String name = !isEmpty(u.fragment) ? u.fragment : (u.host + ":" + u.port);

        JsonObject out = new JsonObject();
        out.addProperty("type", "tuic");
        out.addProperty("server", u.host);
        out.addProperty("server_port", u.port);
        out.addProperty("uuid", uuid);
        if (!isEmpty(password)) {
            out.addProperty("password", password);
        }
        String cc = firstNonEmpty(q.get("congestion_control"), "bbr");
        out.addProperty("congestion_control", cc);
        String udpMode = firstNonEmpty(q.get("udp_relay_mode"), "native");
        out.addProperty("udp_relay_mode", udpMode);

        out.add("tls", buildTls(
                firstNonEmpty(q.get("sni"), u.host),
                parseBool(firstNonEmpty(q.get("allow_insecure"), q.get("insecure"))),
                firstNonEmpty(q.get("alpn"), "h3"),
                null,
                false, null, null
        ));

        return makeNode("tuic", name, u.host, u.port, subscriptionId, uriStr, out);
    }

    private static MxProxyModels.MxProxyNode parseAnyTls(String uriStr, String subscriptionId) {
        ParsedUrl u = splitUrl(uriStr);
        if (u == null || isEmpty(u.host) || u.port <= 0 || isEmpty(u.userInfo)) {
            return null;
        }
        Map<String, String> q = parseQuery(u.query);
        String password = urlDecode(u.userInfo);
        String name = !isEmpty(u.fragment) ? u.fragment : (u.host + ":" + u.port);

        JsonObject out = new JsonObject();
        out.addProperty("type", "anytls");
        out.addProperty("server", u.host);
        out.addProperty("server_port", u.port);
        out.addProperty("password", password);
        out.add("tls", buildTls(
                firstNonEmpty(q.get("sni"), u.host),
                parseBool(firstNonEmpty(q.get("insecure"), q.get("allowInsecure"))),
                q.get("alpn"),
                q.get("fp"),
                false, null, null
        ));
        return makeNode("anytls", name, u.host, u.port, subscriptionId, uriStr, out);
    }

    private static MxProxyModels.MxProxyNode parseSocks(String uriStr, String subscriptionId) {
        ParsedUrl u = splitUrl(uriStr);
        if (u == null || isEmpty(u.host) || u.port <= 0) {
            return null;
        }
        String name = !isEmpty(u.fragment) ? u.fragment : (u.host + ":" + u.port);
        JsonObject out = new JsonObject();
        out.addProperty("type", "socks");
        out.addProperty("server", u.host);
        out.addProperty("server_port", u.port);
        out.addProperty("version", "5");

        if (!isEmpty(u.userInfo)) {
            String decoded = u.userInfo.contains(":") ? urlDecode(u.userInfo) : tryBase64DecodeToUtf8(u.userInfo);
            if (decoded == null) decoded = urlDecode(u.userInfo);
            int colon = decoded.indexOf(':');
            if (colon >= 0) {
                out.addProperty("username", decoded.substring(0, colon));
                out.addProperty("password", decoded.substring(colon + 1));
            }
        }
        return makeNode("socks", name, u.host, u.port, subscriptionId, uriStr, out);
    }

    static JsonObject buildTls(
            String serverName,
            boolean insecure,
            String alpnCsv,
            String fingerprint,
            boolean reality,
            String realityPublicKey,
            String realityShortId
    ) {
        JsonObject tls = new JsonObject();
        tls.addProperty("enabled", true);
        if (!isEmpty(serverName)) {
            tls.addProperty("server_name", serverName);
        }
        if (insecure) {
            tls.addProperty("insecure", true);
        }
        if (!isEmpty(alpnCsv)) {
            JsonArray arr = new JsonArray();
            for (String item : alpnCsv.split(",")) {
                String t = item.trim();
                if (!t.isEmpty()) arr.add(t);
            }
            if (arr.size() > 0) {
                tls.add("alpn", arr);
            }
        }
        if (reality) {
            JsonObject utls = new JsonObject();
            utls.addProperty("enabled", true);
            utls.addProperty("fingerprint", firstNonEmpty(fingerprint, "chrome"));
            tls.add("utls", utls);

            JsonObject r = new JsonObject();
            r.addProperty("enabled", true);
            if (!isEmpty(realityPublicKey)) {
                r.addProperty("public_key", realityPublicKey);
            }
            if (!isEmpty(realityShortId)) {
                r.addProperty("short_id", realityShortId);
            }
            tls.add("reality", r);
        } else if (!isEmpty(fingerprint)) {
            JsonObject utls = new JsonObject();
            utls.addProperty("enabled", true);
            utls.addProperty("fingerprint", fingerprint);
            tls.add("utls", utls);
        }
        return tls;
    }

    static JsonObject buildTransport(String net, String host, String path, String serviceName, String headerType) {
        String type = lowerOrEmpty(net);
        if (type.isEmpty() || "tcp".equals(type) || "raw".equals(type) || "none".equals(type)) {
            if ("http".equalsIgnoreCase(headerType)) {
                JsonObject tr = new JsonObject();
                tr.addProperty("type", "http");
                if (!isEmpty(host)) {
                    JsonArray hosts = new JsonArray();
                    for (String h : host.split(",")) {
                        if (!h.trim().isEmpty()) hosts.add(h.trim());
                    }
                    if (hosts.size() > 0) tr.add("host", hosts);
                }
                if (!isEmpty(path)) tr.addProperty("path", path);
                return tr;
            }
            return null;
        }
        if ("ws".equals(type)) {
            JsonObject tr = new JsonObject();
            tr.addProperty("type", "ws");
            if (!isEmpty(path)) {
                tr.addProperty("path", path);
            }
            if (!isEmpty(host)) {
                JsonObject headers = new JsonObject();
                headers.addProperty("Host", host);
                tr.add("headers", headers);
            }
            return tr;
        }
        if ("grpc".equals(type)) {
            JsonObject tr = new JsonObject();
            tr.addProperty("type", "grpc");
            String svc = firstNonEmpty(serviceName, path);
            if (!isEmpty(svc)) {
                tr.addProperty("service_name", svc);
            }
            return tr;
        }
        if ("h2".equals(type) || "http".equals(type)) {
            JsonObject tr = new JsonObject();
            tr.addProperty("type", "http");
            if (!isEmpty(host)) {
                JsonArray hosts = new JsonArray();
                for (String h : host.split(",")) {
                    if (!h.trim().isEmpty()) hosts.add(h.trim());
                }
                if (hosts.size() > 0) tr.add("host", hosts);
            }
            if (!isEmpty(path)) {
                tr.addProperty("path", path);
            }
            return tr;
        }
        if ("httpupgrade".equals(type)) {
            JsonObject tr = new JsonObject();
            tr.addProperty("type", "httpupgrade");
            if (!isEmpty(host)) {
                tr.addProperty("host", host);
            }
            if (!isEmpty(path)) {
                tr.addProperty("path", path);
            }
            return tr;
        }
        return null;
    }

    static MxProxyModels.MxProxyNode makeNode(
            String type, String name, String host, int port,
            String subscriptionId, String rawUri, JsonObject outbound
    ) {
        MxProxyModels.MxProxyNode node = new MxProxyModels.MxProxyNode();
        node.type = type;
        node.name = name != null ? name.trim() : (host + ":" + port);
        node.server = host;
        node.port = port;
        node.subscriptionId = subscriptionId;
        node.rawUri = rawUri;
        node.outboundJson = outbound.toString();
        return node;
    }

    static final class ParsedUrl {
        String userInfo;
        String host;
        int port;
        String query;
        String fragment;
    }

    static final class HostPort {
        String host;
        int port;
    }

    static ParsedUrl splitUrl(String raw) {
        try {
            int schemeIdx = raw.indexOf("://");
            if (schemeIdx <= 0) return null;
            String rest = raw.substring(schemeIdx + 3);

            ParsedUrl out = new ParsedUrl();
            int hashIdx = rest.indexOf('#');
            if (hashIdx >= 0) {
                out.fragment = urlDecode(rest.substring(hashIdx + 1));
                rest = rest.substring(0, hashIdx);
            }
            int qIdx = rest.indexOf('?');
            if (qIdx >= 0) {
                out.query = rest.substring(qIdx + 1);
                rest = rest.substring(0, qIdx);
            }
            int slashIdx = rest.indexOf('/');
            if (slashIdx >= 0) {
                rest = rest.substring(0, slashIdx);
            }
            int atIdx = rest.lastIndexOf('@');
            if (atIdx >= 0) {
                out.userInfo = rest.substring(0, atIdx);
                rest = rest.substring(atIdx + 1);
            }
            HostPort hp = parseHostPort(rest);
            if (hp == null) return null;
            out.host = hp.host;
            out.port = hp.port;
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static HostPort parseHostPort(String authority) {
        if (isEmpty(authority)) return null;
        String host;
        String portStr;
        if (authority.startsWith("[")) {
            int endBracket = authority.indexOf(']');
            if (endBracket <= 1) return null;
            host = authority.substring(1, endBracket);
            if (endBracket + 1 >= authority.length() || authority.charAt(endBracket + 1) != ':') {
                return null;
            }
            portStr = authority.substring(endBracket + 2);
        } else {
            int colon = authority.lastIndexOf(':');
            if (colon <= 0) return null;
            host = authority.substring(0, colon);
            portStr = authority.substring(colon + 1);
        }
        try {
            int port = Integer.parseInt(portStr.trim());
            if (port <= 0 || port > 65535) return null;
            HostPort hp = new HostPort();
            hp.host = host.trim();
            hp.port = port;
            return hp;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new LinkedHashMap<>();
        if (isEmpty(query)) return map;
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = urlDecode(pair.substring(0, eq));
                String v = urlDecode(pair.substring(eq + 1));
                map.put(k, v);
            }
        }
        return map;
    }

    public static String tryBase64DecodeToUtf8(String input) {
        if (input == null) return null;
        String cleaned = input.replaceAll("\\s+", "");
        if (cleaned.isEmpty()) return null;
        byte[] decoded = decodeBase64Flexible(cleaned);
        if (decoded == null) return null;
        return new String(decoded, StandardCharsets.UTF_8);
    }

    private static byte[] decodeBase64Flexible(String s) {
        int len = s.length();
        while (len > 0 && s.charAt(len - 1) == '=') len--;
        if (len % 4 == 1) return null;
        int outLen = (len * 3) / 4;
        byte[] out = new byte[outLen];
        int outPos = 0;
        int acc = 0;
        int bits = 0;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            int v;
            if (c >= 'A' && c <= 'Z') v = c - 'A';
            else if (c >= 'a' && c <= 'z') v = c - 'a' + 26;
            else if (c >= '0' && c <= '9') v = c - '0' + 52;
            else if (c == '+' || c == '-') v = 62;
            else if (c == '/' || c == '_') v = 63;
            else return null;
            acc = (acc << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[outPos++] = (byte) ((acc >> bits) & 0xFF);
            }
        }
        return out;
    }

    static String urlDecode(String s) {
        if (s == null) return "";
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (Throwable ignored) {
            return s;
        }
    }

    static String getString(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return null;
        try {
            return obj.get(key).getAsString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    static int getInt(JsonObject obj, String key, int def) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return def;
        try {
            return obj.get(key).getAsInt();
        } catch (Throwable ignored) {
            try {
                return Integer.parseInt(obj.get(key).getAsString().trim());
            } catch (Throwable ignored2) {
                return def;
            }
        }
    }

    static boolean parseBool(String value) {
        if (value == null) return false;
        String v = value.trim().toLowerCase(Locale.US);
        return "1".equals(v) || "true".equals(v) || "yes".equals(v);
    }

    static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (!isEmpty(v)) return v.trim();
        }
        return null;
    }

    static String lowerOrEmpty(String v) {
        return v == null ? "" : v.trim().toLowerCase(Locale.US);
    }

    static boolean isEmpty(String v) {
        return v == null || v.trim().isEmpty();
    }
}
