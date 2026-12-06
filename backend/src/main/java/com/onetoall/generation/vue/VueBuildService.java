package com.onetoall.generation.vue;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import com.onetoall.generation.protocol.FilePaths;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * 在固定模板里构建 Vue 产物：模板与依赖由部署时预装，生成时只写 src/ 源码。
 * 构建在模板目录内串行执行，避免并发写同一份 src；结束或失败都会把模板恢复原样。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VueBuildService {

    private static final Set<String> TEXT_EXTENSIONS =
            Set.of("html", "js", "mjs", "css", "svg", "json", "map", "vue", "ts", "mts", "cts");
    private static final List<String> TEMPLATE_CONFIG_FILES =
            List.of("package.json", "vite.config.ts", "tsconfig.json", "index.html");

    private final AppProperties properties;
    private final Object lock = new Object();
    private volatile Map<String, String> cachedDefaults;

    /** dist 是可直接预览的静态产物；sources 是带 source/ 前缀的源码，供后续编辑。 */
    public record BuildResult(Map<String, String> dist, Map<String, String> sources) {
    }

    /** 模板自带的源码（main.ts、App.vue、router 等），用于补齐模型漏掉的入口。 */
    public Map<String, String> defaultSources() {
        Map<String, String> cached = cachedDefaults;
        if (cached != null) {
            return cached;
        }
        synchronized (lock) {
            if (cachedDefaults == null) {
                try {
                    Path src = templateDir().resolve("src");
                    Map<String, String> files = readTree(src);
                    Map<String, String> sources = new LinkedHashMap<>();
                    files.forEach((path, content) -> sources.put("src/" + path, content));
                    cachedDefaults = Map.copyOf(sources);
                } catch (IOException ex) {
                    throw new GenerationException("VUE_TEMPLATE_NOT_READY",
                            "Vue 模板不可读：" + ex.getMessage());
                }
            }
            return cachedDefaults;
        }
    }

    /**
     * @param sources 以 src/ 开头的源码文件；模板固定文件会被保留，模型文件覆盖同名文件
     */
    public BuildResult build(Map<String, String> sources) {
        if (!properties.vue().enabled()) {
            throw new GenerationException("VUE_DISABLED", "Vue 产物模式当前不可用");
        }
        Path template = templateDir();
        if (!Files.isDirectory(template.resolve("node_modules"))) {
            throw new GenerationException("VUE_TEMPLATE_NOT_READY",
                    "Vue 构建模板还没有安装依赖，请先运行 backend/vue-template/setup.sh");
        }
        synchronized (lock) {
            return buildLocked(template, sources);
        }
    }

    private BuildResult buildLocked(Path template, Map<String, String> sources) {
        Path src = template.resolve("src");
        Path dist = template.resolve("dist");
        Path temp = null;
        try {
            // 必须在写入模型代码之前取模板默认源码，否则缓存下来的是这次生成的代码
            Map<String, String> defaults = defaultSources();
            temp = Files.createTempDirectory("onetoall-vue-");
            Path backup = temp.resolve("src");
            copyTree(src, backup);
            writeSources(src, sources);
            deleteTree(dist);

            runNpm(template);
            Map<String, String> distFiles = readTree(dist);
            if (!distFiles.containsKey("index.html")) {
                throw new GenerationException("VUE_BUILD_FAILED",
                        "构建完成但没有生成 index.html");
            }
            Map<String, String> effective = new LinkedHashMap<>(defaults);
            effective.putAll(sources);
            Map<String, String> storedSources = new LinkedHashMap<>();
            effective.forEach((path, content) ->
                    storedSources.put("source/" + path, content));
            // 构建配置也随源码保存，下载后可以独立还原工程
            for (String name : TEMPLATE_CONFIG_FILES) {
                Path file = template.resolve(name);
                if (Files.isRegularFile(file)) {
                    storedSources.put("source/" + name,
                            Files.readString(file, StandardCharsets.UTF_8));
                }
            }
            return new BuildResult(distFiles, storedSources);
        } catch (GenerationException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new GenerationException("VUE_BUILD_FAILED", "Vue 构建失败：" + ex.getMessage());
        } finally {
            try {
                if (temp != null) {
                    deleteTree(src);
                    copyTree(temp.resolve("src"), src);
                }
            } catch (IOException ex) {
                log.error("failed to restore Vue template src", ex);
            }
            try {
                deleteTree(dist);
                if (temp != null) {
                    deleteTree(temp);
                }
            } catch (IOException ignored) {
                // 清理失败不影响本次结果
            }
        }
    }

    private void writeSources(Path src, Map<String, String> sources) throws IOException {
        for (Map.Entry<String, String> entry : sources.entrySet()) {
            if (!entry.getKey().startsWith("src/")) {
                continue;
            }
            Path target = src.resolve(entry.getKey().substring("src/".length())).normalize();
            if (!target.startsWith(src)) {
                throw new GenerationException("PATH_ESCAPE", "源码路径越界：" + entry.getKey());
            }
            Files.createDirectories(target.getParent());
            Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
        }
    }

    private void runNpm(Path template) throws IOException {
        Path logFile = Files.createTempFile("onetoall-vue-build-", ".log");
        try {
            ProcessBuilder builder = new ProcessBuilder(npmCommand(), "run", "build")
                    .directory(template.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(logFile.toFile());
            builder.environment().put("CI", "1");
            Process process = builder.start();
            int timeout = Math.max(30, properties.vue().buildTimeoutSeconds());
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new GenerationException("VUE_BUILD_TIMEOUT",
                        "Vue 构建超过 " + timeout + " 秒仍未完成");
            }
            if (process.exitValue() != 0) {
                // 只有失败时才读完整日志，成功构建不必为几 MB 的输出分配字符串
                String log = Files.readString(logFile, StandardCharsets.UTF_8);
                throw new GenerationException("VUE_BUILD_FAILED",
                        "Vue 构建或类型检查未通过：\n" + tail(log));
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new GenerationException("VUE_BUILD_FAILED", "Vue 构建被中断");
        } finally {
            Files.deleteIfExists(logFile);
        }
    }

    private static String npmCommand() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "npm.cmd" : "npm";
    }

    private static Map<String, String> readTree(Path root) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        if (!Files.isDirectory(root)) {
            return files;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            List<Path> rows = paths.filter(Files::isRegularFile).sorted().toList();
            for (Path file : rows) {
                String path = root.relativize(file).toString().replace('\\', '/');
                if (!TEXT_EXTENSIONS.contains(FilePaths.extension(path))) {
                    continue;
                }
                files.put(path, Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return files;
    }

    private static void copyTree(Path from, Path to) throws IOException {
        if (!Files.isDirectory(from)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(from)) {
            for (Path source : paths.toList()) {
                Path target = to.resolve(from.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static String tail(String text) {
        if (text == null) {
            return "";
        }
        int max = 4000;
        return text.length() <= max ? text : text.substring(text.length() - max);
    }

    private Path templateDir() {
        String configured = properties.vue().templateDir();
        return Paths.get(configured == null || configured.isBlank() ? "./vue-template" : configured)
                .toAbsolutePath().normalize();
    }
}
