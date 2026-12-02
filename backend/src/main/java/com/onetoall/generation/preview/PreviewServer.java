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
    private final PreviewEditor editor;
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
            if (PreviewEditor.SCRIPT_PATH.equals(path)) {
                sendScript(exchange, editor.script());
                return;
            }
            String[] segments = path.split("/", -1);
            if (segments.length >= 3 && "apps".equals(segments[1])) {
                serveDeployed(exchange, path, segments);
                return;
            }
            PreviewMode mode = PreviewMode.of(exchange.getRequestURI().getRawQuery());
            if (segments.length >= 3 && "draft".equals(segments[1])) {
                serveDraft(exchange, path, segments, mode);
                return;
            }
            // ["", "preview", appId, versionNo | latest, token, ...file]
            if (segments.length < 5 || !"preview".equals(segments[1])) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            long appId;
            try {
                appId = Long.parseLong(segments[2]);
            } catch (NumberFormatException ex) {
                sendText(exchange, 404, "Not Found");
                return;
            }
            String token = segments[4];
            AppVersion version;
            if ("latest".equals(segments[3])) {
                if (!tokenService.verifyLatest(appId, token)) {
                    sendText(exchange, 403, "链接已失效");
                    return;
                }
                version = versionService.latestWithSnapshot(appId);
            } else {
                int versionNo;
                try {
                    versionNo = Integer.parseInt(segments[3]);
                } catch (NumberFormatException ex) {
                    sendText(exchange, 404, "Not Found");
                    return;
                }
                if (!tokenService.verify(appId, versionNo, token)) {
                    sendText(exchange, 403, "链接已失效");
                    return;
                }
                version = versionService.find(appId, versionNo);
            }
            if (version == null) {
                sendText(exchange, 404, "版本不存在");
                return;
            }
            if (snapshotCache.size() > MAX_CACHED_SNAPSHOTS) {
                snapshotCache.clear();
            }
            Map<String, String> snapshot = snapshotCache.computeIfAbsent(version.getId(),
                    id -> versionService.snapshot(version));
            serveFromMap(exchange, path, segments, 5, snapshot, mode);
        } finally {
            exchange.close();
        }
    }

    /**
     * 已部署的应用直接读磁盘目录，按 deployKey 隔离。
     * 目录只写一次，所以可以放心让浏览器缓存。
     */
    private void serveDeployed(HttpExchange exchange, String path, String[] segments) throws IOException {
        String key = segments[2];
        if (!key.matches("[0-9a-z]{8,32}")) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        java.nio.file.Path dir = deployRoot().resolve(key).normalize();
        if (!dir.startsWith(deployRoot()) || !java.nio.file.Files.isDirectory(dir)) {
            sendText(exchange, 404, "部署不存在");
            return;
        }
        if (segments.length == 3) {
            exchange.getResponseHeaders().set("Location", path + "/");
            exchange.sendResponseHeaders(302, -1);
            return;
        }
        String file = fileOf(segments, 3);
        if (file == null) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        java.nio.file.Path target = dir.resolve(file).normalize();
        if (!target.startsWith(dir)) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        if (java.nio.file.Files.isDirectory(target)) {
            target = target.resolve("index.html");
        }
        if (!java.nio.file.Files.isRegularFile(target) && !file.contains(".")) {
            java.nio.file.Path withHtml = dir.resolve(file + ".html").normalize();
            if (java.nio.file.Files.isRegularFile(withHtml)) {
                target = withHtml;
            }
        }
        if (!java.nio.file.Files.isRegularFile(target)) {
            sendText(exchange, 404, "文件不存在");
            return;
        }
        exchange.getResponseHeaders().set("Content-Type", contentType(file));
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        exchange.getResponseHeaders().set("Content-Security-Policy", GeneratedResources.CSP);
        exchange.getResponseHeaders().set("Cache-Control", "public, max-age=3600");
        writeBytes(exchange, 200, java.nio.file.Files.readAllBytes(target));
    }

    private java.nio.file.Path deployRoot() {
        AppProperties.Deploy deploy = properties.deploy();
        String root = deploy == null || !org.springframework.util.StringUtils.hasText(deploy.root())
                ? "./data/deploy" : deploy.root();
        return java.nio.file.Paths.get(root).toAbsolutePath().normalize();
    }

    private void serveDraft(HttpExchange exchange, String path,
                            String[] segments, PreviewMode mode) throws IOException {
        if (segments[2].isEmpty()) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        Map<String, String> files = draftStore.get(segments[2]);
        if (files == null) {
            sendText(exchange, 404, "草稿已失效");
            return;
        }
        serveFromMap(exchange, path, segments, 3, files, mode);
    }

    private void serveFromMap(HttpExchange exchange, String path,
                              String[] segments, int start,
                              Map<String, String> files, PreviewMode mode) throws IOException {
        if (segments.length == start) {
            exchange.getResponseHeaders().set("Location", path + "/");
            exchange.sendResponseHeaders(302, -1);
            return;
        }
        String file = fileOf(segments, start);
        if (file == null) {
            sendText(exchange, 404, "Not Found");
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
        serveContent(exchange, file, content, mode);
    }

    private void serveContent(HttpExchange exchange, String file, String content,
                              PreviewMode mode) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType(file));
        securityHeaders(exchange);
        write(exchange, 200, editor.decorate(file, content, mode));
    }

    private static void sendScript(HttpExchange exchange, String body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "application/javascript; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        write(exchange, 200, body);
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
        if (lower.endsWith(".ico")) {
            return "image/x-icon";
        }
        if (lower.endsWith(".woff2")) {
            return "font/woff2";
        }
        return "text/plain; charset=utf-8";
    }

    private static void sendText(HttpExchange exchange, int status, String body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        write(exchange, status, body);
    }

    private static void writeBytes(HttpExchange exchange, int status, byte[] bytes) throws IOException {
        if ("HEAD".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void write(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if ("HEAD".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
