// SPDX-License-Identifier: GPL-3.0-or-later
// Run with the system JDK on the extracted application's lib/app/* classpath.
import com.limelight.desktop.discovery.LinuxDiscoveredHost;
import com.limelight.desktop.protocol.LinuxClientIdentity;
import com.limelight.desktop.protocol.LinuxGameStreamTransport.GameStreamApp;
import com.limelight.desktop.protocol.SelectedApplication;
import com.limelight.desktop.protocol.LinuxGameStreamTransport;
import com.limelight.desktop.storage.LinuxDesktopSettings;
import com.limelight.desktop.streaming.MoonlightQtWorker;
import com.sun.net.httpserver.*;
import javax.net.ssl.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.*;

class WorkerLaunchSmoke {
    static final int GAME = 1801956417;
    static final String UUID = "00000000-0000-4000-8000-000000000027";

    static void reply(HttpExchange exchange, int status, String xml) throws Exception {
        byte[] bytes = ("<root status_code=\"" + status + "\">" + xml + "</root>").getBytes(StandardCharsets.UTF_8);
        try (exchange) {
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    static SSLContext tls(LinuxClientIdentity server, LinuxClientIdentity client) throws Exception {
        var keys = KeyStore.getInstance("PKCS12");
        char[] password = new char[0];
        keys.load(null, null);
        keys.setKeyEntry("fixture", server.getClientPrivateKey(), password, new Certificate[]{server.getClientCertificate()});
        var km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(keys, password);
        var peers = KeyStore.getInstance("PKCS12");
        peers.load(null, null);
        peers.setCertificateEntry("fixture-client", client.getClientCertificate());
        var tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(peers);
        var ctx = SSLContext.getInstance("TLS");
        ctx.init(km.getKeyManagers(), tm.getTrustManagers(), null);
        return ctx;
    }

    static void test(Path temp, Path workerFile) throws Exception {
        var server = new LinuxClientIdentity(temp.resolve("server"));
        var client = new LinuxClientIdentity(temp.resolve("client"));
        var endpoint = new InetSocketAddress("127.0.0.1", 0);
        var http = HttpServer.create(endpoint, 0);
        var https = HttpsServer.create(endpoint, 0);
        try {
            var ctx = tls(server, client);
            https.setHttpsConfigurator(new HttpsConfigurator(ctx) {
                @Override public void configure(HttpsParameters p) {
                    var params = ctx.getDefaultSSLParameters();
                    params.setNeedClientAuth(true);
                    p.setSSLParameters(params);
                }
            });
            var xml = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                var app = new GameStreamApp(i == 14 ? GAME : (100 + i), 15 - i,
                    i == 14 ? "GoldenEye 007" : i == 0 ? "Cemu" : "Fixture " + i, "", false);
                xml.append("<App><AppTitle>").append(app.getName()).append("</AppTitle><ID>").append(app.getId())
                    .append("</ID><IDX>").append(app.getIndex()).append("</IDX><IsHdrSupported>0</IsHdrSupported></App>");
            }
            var serverInfo = "<hostname>Fixture</hostname><uniqueid>" + UUID + "</uniqueid><HttpsPort>" +
                https.getAddress().getPort() + "</HttpsPort><appversion>7.1.431.-1</appversion><GfeVersion>3.23.0.74</GfeVersion>" +
                "<state>SUNSHINE_SERVER_FREE</state><currentgame>0</currentgame><ServerCodecModeSupport>1</ServerCodecModeSupport>";
            var observed = new CompletableFuture<String>();
            HttpHandler handler = exchange -> {
                try {
                    boolean authenticated = exchange instanceof HttpsExchange;
                    switch (exchange.getRequestURI().getPath()) {
                        case "/serverinfo" -> reply(exchange, 200, serverInfo + "<PairStatus>" + (authenticated ? 1 : 0) + "</PairStatus>");
                        case "/applist" -> reply(exchange, authenticated ? 200 : 401, authenticated ? xml.toString() : "");
                        case "/launch", "/resume" -> {
                            if (!authenticated) throw new AssertionError("Unauthenticated session request");
                            // Keep only the verb and appid. GameStream queries also contain private session material.
                            String id = Arrays.stream(exchange.getRequestURI().getRawQuery().split("&"))
                                .filter(field -> field.startsWith("appid=")).findFirst().orElse("missing");
                            observed.complete(exchange.getRequestURI().getPath() + " " + id);
                            reply(exchange, 503, ""); // Ends before RTSP, video, audio or controller forwarding.
                        }
                        default -> reply(exchange, 404, "");
                    }
                } catch (Throwable failure) {
                    observed.completeExceptionally(failure);
                    exchange.close();
                }
            };
            http.createContext("/", handler);
            https.createContext("/", handler);
            http.start();
            https.start();
            var host = new LinuxDiscoveredHost("Fixture", http.getAddress().getPort(), List.of("127.0.0.1"),
                UUID, "Fixture", true, true, https.getAddress().getPort());
            GameStreamApp selected;
            try (var transport = new LinuxGameStreamTransport("127.0.0.1", host.getPort(), client, "DELOS test",
                    server.getClientCertificate(), 5000, host.getHttpsPort(), 5000)) {
                transport.serverInfo();
                var authenticated = transport.appList();
                if (authenticated.size() != 16) throw new AssertionError("Incomplete test app list");
                var cachedTile = new GameStreamApp(GAME, 15, "GoldenEye 007", "", false);
                selected = SelectedApplication.INSTANCE.verify(cachedTile, authenticated, true);
            }
            var worker = new MoonlightQtWorker(workerFile, temp.resolve("logs"));
            var request = new MoonlightQtWorker.Request(host, selected, server.getClientCertificate(), client, new LinuxDesktopSettings());
            try (var session = worker.start(request)) {
                String actual = observed.get(35, TimeUnit.SECONDS);
                if (!actual.equals("/launch appid=" + GAME)) throw new AssertionError("Unexpected worker request " + actual);
                System.out.println("PASS: loopback mTLS received " + actual + " from the verified worker; fixture refused streaming.");
            }
        } finally {
            https.stop(0);
            http.stop(0);
        }
    }

    public static void main(String[] args) throws Exception {
        var binary = Path.of(args[0]).toAbsolutePath();
        if (!HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(binary)))
                .equals("620fec44fbd6494318ac10f6365e539d057a019386e3167bfdb8e3226f796f27"))
            throw new AssertionError("Wrong worker SHA256");
        var temp = Files.createTempDirectory("delos-launch-smoke-");
        try {
            test(temp, binary);
        } finally {
            try (var files = Files.walk(temp)) {
                for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }
}
