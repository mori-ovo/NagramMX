package xyz.nextalone.nagram.mx;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import xyz.nextalone.nagram.mx.proxy.MxClashYamlParser;
import xyz.nextalone.nagram.mx.proxy.MxProxyLinkParser;
import xyz.nextalone.nagram.mx.proxy.MxProxyModels;
import xyz.nextalone.nagram.mx.proxy.MxSingBoxConfigBuilder;
import xyz.nextalone.nagram.mx.proxy.MxSubscriptionFetcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class)
public class MxProxyUnitTest {

    @Test
    public void parsesAllMainstreamProxyUrisAndGeneratesValidSingBox114Config() throws Exception {
        String vlessReality = "vless://11111111-2222-3333-4444-555555555555@hk.example.com:443"
                + "?encryption=none&flow=xtls-rprx-vision&security=reality&sni=www.microsoft.com"
                + "&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA&sid=abcd1234&type=tcp#HK%20Reality";

        String vmessJson = "{\"v\":\"2\",\"ps\":\"JP WS\",\"add\":\"jp.example.com\",\"port\":\"443\","
                + "\"id\":\"22222222-3333-4444-5555-666666666666\",\"aid\":\"0\",\"scy\":\"auto\","
                + "\"net\":\"ws\",\"type\":\"none\",\"host\":\"cdn.example.com\",\"path\":\"/ray\",\"tls\":\"tls\",\"sni\":\"cdn.example.com\"}";
        String vmessUri = "vmess://" + Base64.getEncoder().encodeToString(vmessJson.getBytes(StandardCharsets.UTF_8));

        String trojanUri = "trojan://mySecretPass@sg.example.com:443?security=tls&sni=sg.example.com&type=grpc&serviceName=tg#SG%20Trojan";

        String ssUser = Base64.getEncoder().encodeToString("aes-256-gcm:pass123".getBytes(StandardCharsets.UTF_8));
        String ssUri = "ss://" + ssUser + "@us.example.com:8388#US%20SS";

        String hy2Uri = "hysteria2://hy2pass@tw.example.com:443?sni=tw.example.com&insecure=1&obfs=salamander&obfs-password=obfspass#TW%20HY2";

        String tuicUri = "tuic://33333333-4444-5555-6666-777777777777:tuicpass@uk.example.com:443?sni=uk.example.com&congestion_control=bbr&alpn=h3#UK%20TUIC";

        String anytlsUri = "anytls://anypass@de.example.com:443?sni=de.example.com#DE%20AnyTLS";

        String socksUri = "socks5://user:pass@127.0.0.1:1080#Local%20Socks";

        String nativeTg = "tg://proxy?server=1.2.3.4&port=443&secret=dd00000000000000000000000000000000";

        String combined = String.join("\n", vlessReality, vmessUri, trojanUri, ssUri, hy2Uri, tuicUri, anytlsUri, socksUri, nativeTg);
        MxProxyModels.ParseResult parsed = MxProxyLinkParser.parseAny(combined, "sub-1");

        assertEquals(8, parsed.singBoxNodes.size());
        assertEquals(1, parsed.nativeTelegramLinks.size());
        assertEquals("HK Reality", parsed.singBoxNodes.get(0).name);
        assertEquals("vless", parsed.singBoxNodes.get(0).type);
        assertEquals("JP WS", parsed.singBoxNodes.get(1).name);
        assertEquals("vmess", parsed.singBoxNodes.get(1).type);
        assertEquals("SG Trojan", parsed.singBoxNodes.get(2).name);
        assertEquals("trojan", parsed.singBoxNodes.get(2).type);
        assertEquals("US SS", parsed.singBoxNodes.get(3).name);
        assertEquals("shadowsocks", parsed.singBoxNodes.get(3).type);
        assertEquals("TW HY2", parsed.singBoxNodes.get(4).name);
        assertEquals("hysteria2", parsed.singBoxNodes.get(4).type);
        assertEquals("UK TUIC", parsed.singBoxNodes.get(5).name);
        assertEquals("tuic", parsed.singBoxNodes.get(5).type);
        assertEquals("DE AnyTLS", parsed.singBoxNodes.get(6).name);
        assertEquals("anytls", parsed.singBoxNodes.get(6).type);
        assertEquals("socks", parsed.singBoxNodes.get(7).type);

        // Also test Base64-wrapped subscription parsing
        String b64Sub = Base64.getEncoder().encodeToString(combined.getBytes(StandardCharsets.UTF_8));
        MxProxyModels.ParseResult b64Parsed = MxProxyLinkParser.parseAny(b64Sub, "sub-b64");
        assertEquals(8, b64Parsed.singBoxNodes.size());
        assertEquals(1, b64Parsed.nativeTelegramLinks.size());

        // Verify built sing-box v1.14 config against REAL sing-box binary when MX_SINGBOX_BIN is set in CI
        validateWithRealSingBoxIfPresent(parsed.singBoxNodes);
    }

    @Test
    public void parsesClashMetaYamlSubscriptionAndValidatesWithSingBox() throws Exception {
        String clashYaml = ""
                + "proxies:\n"
                + "  - name: \"香港 01\"\n"
                + "    type: vless\n"
                + "    server: hk1.example.com\n"
                + "    port: 443\n"
                + "    uuid: 11111111-2222-3333-4444-555555555555\n"
                + "    tls: true\n"
                + "    servername: www.apple.com\n"
                + "    client-fingerprint: chrome\n"
                + "    flow: xtls-rprx-vision\n"
                + "    reality-opts:\n"
                + "      public-key: AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\n"
                + "      short-id: 1234abcd\n"
                + "  - name: \"日本 VMess\"\n"
                + "    type: vmess\n"
                + "    server: jp1.example.com\n"
                + "    port: 443\n"
                + "    uuid: 22222222-3333-4444-5555-666666666666\n"
                + "    alterId: 0\n"
                + "    cipher: auto\n"
                + "    tls: true\n"
                + "    network: ws\n"
                + "    ws-opts:\n"
                + "      path: /ws\n"
                + "      headers:\n"
                + "        Host: jp1.example.com\n"
                + "  - name: \"新加坡 HY2\"\n"
                + "    type: hysteria2\n"
                + "    server: sg1.example.com\n"
                + "    port: 443\n"
                + "    password: secret\n"
                + "    sni: sg1.example.com\n"
                + "    skip-cert-verify: true\n"
                + "  - name: \"美国 SS\"\n"
                + "    type: ss\n"
                + "    server: us1.example.com\n"
                + "    port: 8388\n"
                + "    cipher: chacha20-ietf-poly1305\n"
                + "    password: sspassword\n"
                + "  - name: \"欧洲 Trojan\"\n"
                + "    type: trojan\n"
                + "    server: eu1.example.com\n"
                + "    port: 443\n"
                + "    password: trojanpass\n"
                + "    sni: eu1.example.com\n";

        List<MxProxyModels.MxProxyNode> nodes = MxClashYamlParser.parseYaml(clashYaml, "sub-clash");
        assertEquals(5, nodes.size());
        assertEquals("香港 01", nodes.get(0).name);
        assertEquals("vless", nodes.get(0).type);
        assertEquals("hysteria2", nodes.get(2).type);

        // Also ensure parseAny auto-detects Clash YAML
        MxProxyModels.ParseResult auto = MxProxyLinkParser.parseAny(clashYaml, "sub-clash");
        assertEquals(5, auto.singBoxNodes.size());

        validateWithRealSingBoxIfPresent(nodes);
    }

    @Test
    public void parsesSubscriptionUserinfoHeader() {
        MxProxyModels.SubscriptionUserInfo info = MxSubscriptionFetcher.parseUserInfoHeader(
                "upload=1073741824; download=2147483648; total=107374182400; expire=1800000000"
        );
        assertEquals(1073741824L, info.uploadBytes);
        assertEquals(2147483648L, info.downloadBytes);
        assertEquals(107374182400L, info.totalBytes);
        assertEquals(1800000000L, info.expireTimestamp);
    }

    @Test
    public void proxyManagerAndPushMigrationHooksAreWired() throws Exception {
        java.lang.reflect.Method startMethod = xyz.nextalone.nagram.mx.proxy.MxProxyManager.class
                .getMethod("ensureStartedForTelegram");
        assertEquals(int.class, startMethod.getReturnType());

        java.lang.reflect.Method pushMigrate = org.telegram.messenger.ApplicationLoader.class
                .getDeclaredMethod("ensureInAppPushDefaultsForThirdPartyApi");
        assertNotNull(pushMigrate);
    }

    private void validateWithRealSingBoxIfPresent(List<MxProxyModels.MxProxyNode> nodes) throws Exception {
        MxSingBoxConfigBuilder.BuiltConfig built = MxSingBoxConfigBuilder.build(
                nodes, nodes.get(0).id, 10808, 19090, "testsecret"
        );
        assertNotNull(built.json);
        assertEquals(nodes.size(), built.nodeIdToTag.size());

        String singBoxBin = System.getenv("MX_SINGBOX_BIN");
        if (singBoxBin == null || singBoxBin.trim().isEmpty()) {
            return;
        }
        File bin = new File(singBoxBin);
        assertTrue("MX_SINGBOX_BIN must exist: " + singBoxBin, bin.exists());

        File tmp = File.createTempFile("mx-singbox-test-", ".json");
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(built.json.getBytes(StandardCharsets.UTF_8));
            }
            Process proc = new ProcessBuilder(bin.getAbsolutePath(), "check", "-c", tmp.getAbsolutePath())
                    .redirectErrorStream(true)
                    .start();
            StringBuilder output = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }
            int code = proc.waitFor();
            assertEquals("sing-box check failed:\n" + output + "\nConfig:\n" + built.json, 0, code);
        } finally {
            tmp.delete();
        }
    }
}
