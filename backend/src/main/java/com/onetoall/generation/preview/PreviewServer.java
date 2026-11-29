package com.onetoall.generation.preview;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.entity.AppVersion;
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

    private static final String CSP = """
            default-src 'self'; \
            img-src 'self' data:; \
            style-src 'self' 'unsafe-inline' https://cdn.jsdelivr.net https://unpkg.com https://fonts.googleapis.com; \
            script-src 'self' 'unsafe-inline' https://cdn.tailwindcss.com https://cdn.jsdelivr.net https://unpkg.com; \
            font-src 'self' data: https://fonts.gstatic.com; \
            connect-src 'self'\
            """;

    private final AppProperties properties;
    private final VersionService versionService;
    private final PreviewTokenService tokenService;
    private final ObjectMapper objectMapper;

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
            String file = fileOf(segments);
            if (file == null) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            AppVersion version = versionService.find(appId, versionNo);
            if (version == null) {
                sendText(exchange, 404, "版本不存在");
                return;
            }
            Map<String, String> snapshot = objectMapper.readValue(version.getSnapshot(),
                    new TypeReference<Map<String, String>>() {
                    });
            String content = snapshot.get(file);
            if (content == null && !file.contains(".") && snapshot.containsKey(file + ".html")) {
                content = snapshot.get(file + ".html");
            }
            if (content == null) {
                sendText(exchange, 404, "文件不存在");
                return;
            }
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
        } finally {
            exchange.close();
        }
    }

    private static String fileOf(String[] segments) {
        if (segments.length == 5) {
            return "index.html";
        }
        if (segments.length == 6 && segments[5].isEmpty()) {
            return "index.html";
        }
        List<String> parts = new java.util.ArrayList<>();
        for (int i = 5; i < segments.length; i++) {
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
        exchange.getResponseHeaders().set("Content-Security-Policy", CSP.replaceAll("\\s+", " ").trim());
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
        if (lower.endsWith(".json")) {
            return "application/json; charset=utf-8";
        }
        if (lower.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".webp")) {
            return "image/webp";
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
