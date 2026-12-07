package com.onetoall.generation.vue;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import com.onetoall.generation.agent.DependencyDocs;
import com.onetoall.generation.agent.EditAgent;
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
    private EditAgent.AgentTools cachedTools;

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
        Path template = requireTemplate();
        long queued = System.nanoTime();
        synchronized (lock) {
            long waited = System.nanoTime() - queued;
            long started = System.nanoTime();
            try {
                return buildLocked(template, sources);
            } finally {
                log.info("vue build waited={}ms took={}ms", millis(waited),
                        millis(System.nanoTime() - started));
            }
        }
    }

    /**
     * 只跑类型检查，不产出构建结果，供工具循环里的 check 使用。
     * 与 build 共用一把锁：两者都会把模型代码写进模板的 src，不能并行。
     *
     * @return 归一化后的诊断；空列表表示通过
     */
    public List<String> typecheck(Map<String, String> sources) {
        Path template = requireTemplate();
        long queued = System.nanoTime();
        synchronized (lock) {
            long waited = System.nanoTime() - queued;
            long started = System.nanoTime();
            try {
                return typecheckLocked(template, sources);
            } finally {
                log.info("vue typecheck waited={}ms took={}ms", millis(waited),
                        millis(System.nanoTime() - started));
            }
        }
    }

    private static long millis(long nanos) {
        return nanos / 1_000_000L;
    }

    /** 已安装依赖的目录：模型只能读，用来查第三方包的真实类型声明。 */
    public Path nodeModules() {
        return templateDir().resolve("node_modules");
    }

    /**
     * 工具循环可用的平台能力：check 跑真实类型检查，@deps/ 查已安装依赖的类型声明。
     * 模型因此能自己核对 API、自己发现类型错误，提示词里不需要抄写任何第三方用法。
     * 配置固定，生成与修复共用一个实例，避免每个任务重复构造依赖索引。
     */
    public synchronized EditAgent.AgentTools agentTools() {
        if (cachedTools == null) {
            AppProperties.Edit edit = properties.edit();
            cachedTools = new EditAgent.AgentTools(this::typecheck,
                    new DependencyDocs(nodeModules(), edit.maxReadChars(),
                            edit.maxSearchResults(), edit.searchContextLines()));
        }
        return cachedTools;
    }

    private Path requireTemplate() {
        if (!properties.vue().enabled()) {
            throw new GenerationException("VUE_DISABLED", "Vue 产物模式当前不可用");
        }
        Path template = templateDir();
        if (!Files.isDirectory(template.resolve("node_modules"))) {
            throw new GenerationException("VUE_TEMPLATE_NOT_READY",
                    "Vue 构建模板还没有安装依赖，请先运行 backend/vue-template/setup.sh");
        }
        return template;
    }

    private BuildResult buildLocked(Path template, Map<String, String> sources) {
        // 必须在写入模型代码之前取模板默认源码，否则缓存下来的是这次生成的代码
        Map<String, String> defaults = defaultSources();
        return withSources(template, sources, "Vue 构建", true, dir -> {
            RunResult result = runNpm(dir, "build", "Vue 构建");
            if (!result.ok()) {
                // 只有失败时才解析日志，成功构建不必为几 MB 的输出分配字符串
                throw new GenerationException("VUE_BUILD_FAILED",
                        "Vue 构建或类型检查未通过：\n"
                                + String.join("\n", BuildDiagnostics.normalize(result.log())));
            }
            Map<String, String> distFiles = readTree(dir.resolve("dist"));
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
                Path file = dir.resolve(name);
                if (Files.isRegularFile(file)) {
                    storedSources.put("source/" + name,
                            Files.readString(file, StandardCharsets.UTF_8));
                }
            }
            return new BuildResult(distFiles, storedSources);
        });
    }

    private List<String> typecheckLocked(Path template, Map<String, String> sources) {
        return withSources(template, sources, "类型检查", false, dir -> {
            RunResult result = runNpm(dir, "typecheck", "类型检查");
            return result.ok() ? List.of() : BuildDiagnostics.normalize(result.log());
        });
    }

    /**
     * 在模板 src 上临时写入模型源码，结束后无论成败都恢复模板并清理临时目录。
     * build 与 typecheck 共用一份恢复逻辑：模板被写坏会污染后续所有生成，这里不能有两份。
     */
    private <T> T withSources(Path template, Map<String, String> sources, String label,
                              boolean clearDist, TemplateWork<T> work) {
        Path src = template.resolve("src");
        Path dist = template.resolve("dist");
        Path temp = null;
        try {
            temp = Files.createTempDirectory("onetoall-vue-");
            copyTree(src, temp.resolve("src"));
            writeSources(src, sources);
            if (clearDist) {
                deleteTree(dist);
            }
            return work.run(template);
        } catch (GenerationException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new GenerationException("VUE_BUILD_FAILED", label + "失败：" + ex.getMessage());
        } finally {
            try {
                if (temp != null) {
                    deleteTree(src);
                    copyTree(temp.resolve("src"), src);
                }
            } catch (IOException ex) {
                log.error("failed to restore Vue template src", ex);
            }
            if (clearDist) {
                try {
                    deleteTree(dist);
                } catch (IOException ignored) {
                    // 清理失败不影响本次结果
                }
            }
            try {
                if (temp != null) {
                    deleteTree(temp);
                }
            } catch (IOException ignored) {
                // 清理失败不影响本次结果
            }
        }
    }

    @FunctionalInterface
    private interface TemplateWork<T> {
        T run(Path template) throws IOException;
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

    private record RunResult(boolean ok, String log) {
    }

    private RunResult runNpm(Path template, String script, String label) throws IOException {
        Path logFile = Files.createTempFile("onetoall-vue-npm-", ".log");
        try {
            ProcessBuilder builder = new ProcessBuilder(npmCommand(), "run", script, "--silent")
                    .directory(template.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(logFile.toFile());
            builder.environment().put("CI", "1");
            Process process = builder.start();
            int timeout = Math.max(30, properties.vue().buildTimeoutSeconds());
            if (!process.waitFor(timeout, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new GenerationException("VUE_BUILD_TIMEOUT",
                        label + "超过 " + timeout + " 秒仍未完成");
            }
            boolean ok = process.exitValue() == 0;
            return new RunResult(ok, ok ? "" : Files.readString(logFile, StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new GenerationException("VUE_BUILD_FAILED", label + "被中断");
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

    private Path templateDir() {
        String configured = properties.vue().templateDir();
        return Paths.get(configured == null || configured.isBlank() ? "./vue-template" : configured)
                .toAbsolutePath().normalize();
    }
}
