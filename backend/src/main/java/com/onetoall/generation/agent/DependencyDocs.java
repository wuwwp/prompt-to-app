package com.onetoall.generation.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 已安装依赖的类型声明（只读）。
 *
 * 模型对第三方组件的导出名、属性名经常靠记忆而不是事实，写出来的代码在类型检查里必然失败。
 * 平台既不认识这些组件，也不该把它们抄进提示词，所以把 node_modules 里的 .d.ts 当成一份可查的资料：
 * 模型用 @deps/ 前缀 read_file / search，看到的就是这个版本真实存在的 API。
 */
public final class DependencyDocs {

    public static final String PREFIX = "@deps/";

    /** 只索引类型声明与包描述，源码与映射文件对查 API 没有用，还占扫描预算。 */
    private static final Set<String> SCANNED_EXTENSIONS = Set.of("ts", "mts", "json");

    private static final int MAX_LISTED = 200;
    private static final int MAX_SCANNED_FILES = 400;
    private static final int MAX_SCANNED_BYTES = 6 * 1024 * 1024;

    private final Path root;
    private final int maxReadChars;
    private final int maxSearchResults;
    private final int searchContextLines;

    public DependencyDocs(Path root, int maxReadChars, int maxSearchResults, int searchContextLines) {
        this.root = root == null ? null : root.toAbsolutePath().normalize();
        this.maxReadChars = Math.max(1000, maxReadChars);
        this.maxSearchResults = Math.max(1, maxSearchResults);
        this.searchContextLines = Math.max(0, searchContextLines);
    }

    public boolean available() {
        return root != null && Files.isDirectory(root);
    }

    public String read(String path) {
        Path target;
        try {
            target = resolve(path);
        } catch (IllegalArgumentException ex) {
            return "路径不合法：" + ex.getMessage();
        }
        if (!Files.isRegularFile(target)) {
            return "依赖里没有这个文件：" + PREFIX + relative(path);
        }
        try {
            String content = Files.readString(target, StandardCharsets.UTF_8);
            return content.length() > maxReadChars
                    ? "文件过大，只返回前 " + maxReadChars + " 字符：\n"
                    + content.substring(0, maxReadChars)
                    : content;
        } catch (IOException ex) {
            return "读取失败：" + ex.getMessage();
        }
    }

    public String list(String dir) {
        Path target;
        try {
            target = baseDir(dir);
        } catch (IllegalArgumentException ex) {
            return "目录不合法：" + ex.getMessage();
        }
        if (!Files.isDirectory(target)) {
            return "依赖里没有这个目录：" + (dir == null ? PREFIX : dir);
        }
        try (Stream<Path> paths = Files.walk(target, 2)) {
            List<String> entries = new ArrayList<>();
            paths.filter(path -> !path.equals(target))
                    .sorted(Comparator.comparing(Path::toString))
                    .limit(MAX_LISTED)
                    .forEach(path -> entries.add(PREFIX + relative(target.relativize(path).toString())));
            return entries.isEmpty() ? "目录为空" : String.join("\n", entries);
        } catch (IOException ex) {
            return "读取失败：" + ex.getMessage();
        }
    }

    public String search(String query, String dir) {
        if (!available()) {
            return "当前应用没有可查的依赖声明";
        }
        Path base;
        try {
            base = baseDir(dir);
        } catch (IllegalArgumentException ex) {
            return "目录不合法：" + ex.getMessage();
        }
        if (!Files.isDirectory(base)) {
            return "依赖里没有这个目录：" + dir;
        }
        List<Path> candidates = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(base)) {
            paths.filter(Files::isRegularFile)
                    .filter(path -> SCANNED_EXTENSIONS.contains(extension(path)))
                    .sorted()
                    .limit(MAX_SCANNED_FILES)
                    .forEach(candidates::add);
        } catch (IOException ex) {
            return "读取失败：" + ex.getMessage();
        }
        StringBuilder hits = new StringBuilder();
        int matched = 0;
        long scanned = 0;
        for (Path file : candidates) {
            String content;
            try {
                if (scanned > MAX_SCANNED_BYTES) {
                    hits.append("……扫描量已达上限，请缩小 dir 范围再搜\n");
                    break;
                }
                content = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                continue;
            }
            scanned += content.length();
            if (!content.contains(query)) {
                continue;
            }
            String label = PREFIX + relative(root.relativize(file).toString());
            String[] lines = content.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                if (!lines[i].contains(query)) {
                    continue;
                }
                if (matched >= maxSearchResults) {
                    return appendLimit(hits).toString();
                }
                matched++;
                int from = Math.max(0, i - searchContextLines);
                int to = Math.min(lines.length - 1, i + searchContextLines);
                for (int j = from; j <= to; j++) {
                    hits.append(label).append(':').append(j + 1).append(": ")
                            .append(lines[j].stripTrailing()).append('\n');
                }
            }
        }
        if (matched == 0) {
            return "依赖声明里没有找到：" + query;
        }
        return hits.toString().stripTrailing();
    }

    private StringBuilder appendLimit(StringBuilder hits) {
        return hits.append("……命中超过 ").append(maxSearchResults)
                .append(" 处，只显示前 ").append(maxSearchResults)
                .append(" 处；请把 dir 缩小到具体包或子目录\n");
    }

    private Path baseDir(String dir) {
        if (dir == null || dir.isBlank() || dir.trim().equals("@deps")) {
            return root;
        }
        return resolve(dir);
    }

    private Path resolve(String raw) {
        if (!available()) {
            throw new IllegalArgumentException("当前应用没有可查的依赖声明");
        }
        String path = raw == null ? "" : raw.trim().replace('\\', '/');
        if (path.startsWith(PREFIX)) {
            path = path.substring(PREFIX.length());
        }
        while (path.startsWith("./")) {
            path = path.substring(2);
        }
        if (path.isEmpty()) {
            throw new IllegalArgumentException("路径为空");
        }
        if (path.startsWith("/") || path.contains(":")) {
            throw new IllegalArgumentException("不允许绝对路径：" + raw);
        }
        Path target = root.resolve(path).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("路径不允许穿越：" + raw);
        }
        return target;
    }

    private static String relative(String raw) {
        return raw.replace('\\', '/');
    }

    private static String extension(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
