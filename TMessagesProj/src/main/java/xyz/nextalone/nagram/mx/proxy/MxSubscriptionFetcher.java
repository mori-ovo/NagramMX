package xyz.nextalone.nagram.mx.proxy;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Fetches airport/proxy subscription URLs with Clash Meta compatible User-Agent,
 * parses Subscription-Userinfo traffic/expiry headers, and falls back through the
 * active local sing-box SOCKS5 port when direct access is blocked.
 */
public final class MxSubscriptionFetcher {

    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 20_000;
    private static final int MAX_BODY_BYTES = 10 * 1024 * 1024; // 10 MB

    public static final class FetchResult {
        public final MxProxyModels.ParseResult parsed;
        public final MxProxyModels.SubscriptionUserInfo userInfo;
        public final String suggestedName;

        FetchResult(MxProxyModels.ParseResult parsed, MxProxyModels.SubscriptionUserInfo userInfo, String suggestedName) {
            this.parsed = parsed;
            this.userInfo = userInfo;
            this.suggestedName = suggestedName;
        }
    }

    private MxSubscriptionFetcher() {
    }

    public static FetchResult fetch(String subscriptionUrl, String subscriptionId, int activeSocksPort) throws Exception {
        if (subscriptionUrl == null || (!subscriptionUrl.startsWith("http://") && !subscriptionUrl.startsWith("https://"))) {
            throw new IllegalArgumentException("Invalid subscription URL");
        }
        Exception firstErr = null;
        HttpPayload payload = null;

        // If built-in sing-box is already running, try direct first, then fallback to local SOCKS5
        try {
            payload = download(subscriptionUrl, Proxy.NO_PROXY);
        } catch (Exception e) {
            firstErr = e;
            if (activeSocksPort > 0) {
                try {
                    Proxy socksProxy = new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", activeSocksPort));
                    payload = download(subscriptionUrl, socksProxy);
                } catch (Exception ignored) {
                }
            }
        }

        if (payload == null) {
            throw firstErr != null ? firstErr : new RuntimeException("Failed to fetch subscription");
        }

        MxProxyModels.ParseResult parsed = MxProxyLinkParser.parseAny(payload.body, subscriptionId);
        MxProxyModels.SubscriptionUserInfo userInfo = parseUserInfoHeader(payload.userInfoHeader);
        return new FetchResult(parsed, userInfo, payload.contentDispositionName);
    }

    private static final class HttpPayload {
        String body;
        String userInfoHeader;
        String contentDispositionName;
    }

    private static HttpPayload download(String urlStr, Proxy proxy) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) (proxy != null ? url.openConnection(proxy) : url.openConnection());
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "clash-verge/v2.0.0 clash.meta NagramMX");
            conn.setRequestProperty("Accept", "*/*");

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new RuntimeException("HTTP " + code);
            }

            HttpPayload payload = new HttpPayload();
            payload.userInfoHeader = conn.getHeaderField("Subscription-Userinfo");
            if (payload.userInfoHeader == null) {
                payload.userInfoHeader = conn.getHeaderField("subscription-userinfo");
            }
            payload.contentDispositionName = parseFilenameFromContentDisposition(conn.getHeaderField("Content-Disposition"));

            try (InputStream is = conn.getInputStream(); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int total = 0;
                int n;
                while ((n = is.read(buf)) != -1) {
                    total += n;
                    if (total > MAX_BODY_BYTES) {
                        throw new RuntimeException("Subscription response too large (>10MB)");
                    }
                    baos.write(buf, 0, n);
                }
                payload.body = new String(baos.toByteArray(), StandardCharsets.UTF_8);
            }
            return payload;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    public static MxProxyModels.SubscriptionUserInfo parseUserInfoHeader(String header) {
        MxProxyModels.SubscriptionUserInfo info = new MxProxyModels.SubscriptionUserInfo();
        if (header == null || header.trim().isEmpty()) {
            return info;
        }
        String[] parts = header.split(";");
        for (String part : parts) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String k = part.substring(0, eq).trim().toLowerCase(Locale.US);
            String v = part.substring(eq + 1).trim();
            try {
                long num = Long.parseLong(v);
                switch (k) {
                    case "upload":
                        info.uploadBytes = num;
                        break;
                    case "download":
                        info.downloadBytes = num;
                        break;
                    case "total":
                        info.totalBytes = num;
                        break;
                    case "expire":
                        info.expireTimestamp = num;
                        break;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return info;
    }

    private static String parseFilenameFromContentDisposition(String cd) {
        if (cd == null || cd.isEmpty()) return null;
        try {
            int utf8Idx = cd.toLowerCase(Locale.US).indexOf("filename*=utf-8''");
            if (utf8Idx >= 0) {
                String raw = cd.substring(utf8Idx + "filename*=utf-8''".length());
                int semi = raw.indexOf(';');
                if (semi >= 0) raw = raw.substring(0, semi);
                return java.net.URLDecoder.decode(raw.trim(), "UTF-8");
            }
            int idx = cd.toLowerCase(Locale.US).indexOf("filename=");
            if (idx >= 0) {
                String raw = cd.substring(idx + "filename=".length()).trim();
                int semi = raw.indexOf(';');
                if (semi >= 0) raw = raw.substring(0, semi);
                raw = raw.replace("\"", "").trim();
                if (!raw.isEmpty()) return raw;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
