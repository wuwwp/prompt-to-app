package com.onetoall.generation.preview;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.protocol.GeneratedResources;
import com.onetoall.generation.service.VersionService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 预览与平台不同源：固定监听 8081，只用签名令牌放行，内容取自版本快照。
 * 生成代码无法读取平台 Cookie。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PreviewServer {

    private static final int MAX_CACHED_SNAPSHOTS = 256;

    private final AppProperties properties;
    private final VersionService versionService;
    private final PreviewTokenService tokenService;
    private final DraftPreviewStore draftStore;
    private final ObjectMapper objectMapper;
    private final Map<Long, Map<String, String>> snapshotCache = new ConcurrentHashMap<>();

    private HttpServer server;
    private ExecutorService executor;

    @EventListener(ApplicationReadyEvent.class)
    public void start() throws IOException {
        AppProperties.Preview preview = properties.preview();
        server = HttpServer.create(new InetSocketAddress(preview.address(), preview.port()), 0);
        executor = Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "preview-http");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
        log.info("preview server started on {}:{}", preview.address(), preview.port());
    }

    @PreDestroy
    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String method = exchange.getRequestMethod();
            if (!"GET".equals(method) && !"HEAD".equals(method)) {
                sendText(exchange, 405, "Method Not Allowed");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            String[] segments = path.split("/", -1);
            if (segments.length >= 3 && "draft".equals(segments[1])) {
                serveDraft(exchange, path, method, segments);
                return;
            }
            // ["", "preview", appId, versionNo, token, ...file]
            if (segments.length < 5 || !"preview".equals(segments[1])) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            long appId;
            int versionNo;
            try {
                appId = Long.parseLong(segments[2]);
                versionNo = Integer.parseInt(segments[3]);
            } catch (NumberFormatException ex) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            String token = segments[4];
            if (token.isEmpty() || !tokenService.verify(appId, versionNo, token)) {
                sendText(exchange, 403, "链接已失效");
                return;
            }
            if (segments.length == 5) {
                exchange.getResponseHeaders().set("Location", path + "/");
                exchange.sendResponseHeaders(302, -1);
                return;
            }
            String file = fileOf(segments, 5);
            if (file == null) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            AppVersion version = versionService.find(appId, versionNo);
            if (version == null) {
                sendText(exchange, 404, "版本不存在");
                return;
            }
            if (snapshotCache.size() > MAX_CACHED_SNAPSHOTS) {
                snapshotCache.clear();
            }
            Map<String, String> snapshot = snapshotCache.computeIfAbsent(version.getId(),
                    id -> objectMapper.readValue(version.getSnapshot(),
                            new TypeReference<Map<String, String>>() {
                            }));
            String content = snapshot.get(file);
            if (content == null && !file.contains(".") && snapshot.containsKey(file + ".html")) {
                content = snapshot.get(file + ".html");
            }
            if (content == null) {
                sendText(exchange, 404, "文件不存在");
                return;
            }
            serveContent(exchange, method, file, content);
        } finally {
            exchange.close();
        }
    }

    private void serveDraft(HttpExchange exchange, String path, String method,
                            String[] segments) throws IOException {
        if (segments.length < 3 || segments[2].isEmpty()) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        String token = segments[2];
        if (segments.length == 3) {
            exchange.getResponseHeaders().set("Location", path + "/");
            exchange.sendResponseHeaders(302, -1);
            return;
        }
        String file = fileOf(segments, 3);
        Map<String, String> files = draftStore.get(token);
        if (file == null || files == null) {
            sendText(exchange, 404, "草稿已失效");
            return;
        }
        String content = files.get(file);
        if (content == null && !file.contains(".") && files.containsKey(file + ".html")) {
            content = files.get(file + ".html");
        }
        if (content == null) {
            sendText(exchange, 404, "文件不存在");
            return;
        }
        serveContent(exchange, method, file, content);
    }

    private static void serveContent(HttpExchange exchange, String method,
                                     String file, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType(file));
        securityHeaders(exchange);
        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(200, -1);
            return;
        }
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String fileOf(String[] segments, int start) {
        List<String> parts = new java.util.ArrayList<>();
        for (int i = start; i < segments.length; i++) {
            String part = segments[i];
            if (part.isEmpty()) {
                continue;
            }
            if (part.equals(".") || part.equals("..") || part.contains("\\")) {
                return null;
            }
            parts.add(part);
        }
        if (parts.isEmpty()) {
            return "index.html";
        }
        return String.join("/", parts);
    }

    private static void securityHeaders(HttpExchange exchange) {
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Content-Security-Policy", GeneratedResources.CSP);
    }

    private static String contentType(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".html")) {
            return "text/html; charset=utf-8";
        }
        if (lower.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (lower.endsWith(".js")) {
            return "text/javascript; charset=utf-8";
        }
        return "text/plain; charset=utf-8";
    }

    private static void sendText(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
