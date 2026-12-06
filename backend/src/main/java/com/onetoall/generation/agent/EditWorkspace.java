package com.onetoall.generation.agent;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.protocol.FilePaths;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 编辑循环的工作区：在内存里读写文件，所有路径都先经过 FilePaths 校验。
 * 工具失败不抛异常，而是把原因作为观察结果交回模型，让它自己修正。
 */
public final class EditWorkspace {

    static final int MAX_SEARCH_QUERY_CHARS = 200;
    private static final String NO_DEPS = "当前应用没有可查的依赖声明";
    private static final String READ_ONLY = "@deps 下是已安装依赖的类型声明，只读，不能修改";
    private static final AppProperties.Edit DEFAULTS =
            AppProperties.Edit.defaults(12, 120);

    private final Map<String, String> files;
    private final Set<String> changed = new LinkedHashSet<>();
    private final int maxReadChars;
    private final int maxWriteChars;
    private final int maxSearchResults;
    private final int searchContextLines;
    private final DependencyDocs deps;

    public EditWorkspace(Map<String, String> files) {
        this(files, DEFAULTS, null);
    }

    public EditWorkspace(Map<String, String> files, AppProperties.Edit limits) {
        this(files, limits, null);
    }

    /**
     * @param deps 已安装依赖的类型声明，允许模型只读查询；静态模式传 null
     */
    public EditWorkspace(Map<String, String> files, AppProperties.Edit limits, DependencyDocs deps) {
        this.files = files;
        this.maxReadChars = Math.max(1000, limits.maxReadChars());
        this.maxWriteChars = Math.max(1000, limits.maxWriteChars());
        this.maxSearchResults = Math.max(1, limits.maxSearchResults());
        this.searchContextLines = Math.max(0, limits.searchContextLines());
        this.deps = deps;
    }

    public String list(String dir) {
        if (isDeps(dir)) {
            return deps == null ? NO_DEPS : deps.list(dir);
        }
        String prefix;
        try {
            prefix = safeDir(dir);
        } catch (IllegalArgumentException ex) {
            return "目录不合法：" + ex.getMessage();
        }
        List<String> paths = new ArrayList<>();
        for (String path : files.keySet()) {
            if (prefix.isEmpty() || path.startsWith(prefix)) {
                paths.add(path);
            }
        }
        return paths.isEmpty() ? "目录为空" : String.join("\n", paths);
    }

    public String read(String path) {
        if (isDeps(path)) {
            return deps == null ? NO_DEPS : deps.read(path);
        }
        String normalized;
        try {
            normalized = FilePaths.normalize(path);
        } catch (IllegalArgumentException ex) {
            return "路径不合法：" + ex.getMessage();
        }
        String content = files.get(normalized);
        if (content == null) {
            return "文件不存在：" + normalized;
        }
        if (content.length() > maxReadChars) {
            return "文件过大，只返回前 " + maxReadChars + " 字符：\n"
                    + content.substring(0, maxReadChars);
        }
        return content;
    }

    public String search(String path, String dir, String query) {
        if (query == null || query.isBlank()) {
            return "搜索内容为空";
        }
        if (query.length() > MAX_SEARCH_QUERY_CHARS) {
            return "搜索内容过长";
        }
        if (isDeps(path) || isDeps(dir)) {
            if (deps == null) {
                return NO_DEPS;
            }
            String scope = isDeps(path) ? path : dir;
            return deps.search(query, scope);
        }
        List<String> targets = new ArrayList<>();
        if (path != null && !path.isBlank()) {
            try {
                targets.add(FilePaths.normalize(path));
            } catch (IllegalArgumentException ex) {
                return "路径不合法：" + ex.getMessage();
            }
        } else {
            String prefix;
            try {
                prefix = safeDir(dir);
            } catch (IllegalArgumentException ex) {
                return "目录不合法：" + ex.getMessage();
            }
            for (String key : files.keySet()) {
                if (prefix.isEmpty() || key.startsWith(prefix)) {
                    targets.add(key);
                }
            }
        }
        StringBuilder hits = new StringBuilder();
        int matched = 0;
        boolean truncated = false;
        for (String target : targets) {
            String content = files.get(target);
            if (content == null || !content.contains(query)) {
                continue;
            }
            String[] lines = content.split("\n", -1);
            Set<Integer> shown = new HashSet<>();
            for (int i = 0; i < lines.length; i++) {
                if (!lines[i].contains(query)) {
                    continue;
                }
                if (matched >= maxSearchResults) {
                    truncated = true;
                    break;
                }
                matched++;
                int from = Math.max(0, i - searchContextLines);
                int to = Math.min(lines.length - 1, i + searchContextLines);
                for (int j = from; j <= to; j++) {
                    if (!shown.add(j)) {
                        continue;
                    }
                    hits.append(target).append(':').append(j + 1).append(": ")
                            .append(lines[j].stripTrailing()).append('\n');
                }
            }
            if (truncated) {
                break;
            }
        }
        if (matched == 0) {
            return "没有找到：" + query;
        }
        if (truncated) {
            hits.append("……命中超过 ").append(maxSearchResults)
                    .append(" 处，只显示前 ").append(maxSearchResults).append(" 处\n");
        }
        return hits.toString().stripTrailing();
    }

    public String replace(String path, String search, String replacement) {
        if (isDeps(path)) {
            return READ_ONLY;
        }
        String normalized;
        try {
            normalized = FilePaths.normalize(path);
        } catch (IllegalArgumentException ex) {
            return "路径不合法：" + ex.getMessage();
        }
        String content = files.get(normalized);
        if (content == null) {
            return "文件不存在：" + normalized;
        }
        if (search == null || search.isEmpty()) {
            return "search 不能为空";
        }
        if (search.length() > maxWriteChars || replacement.length() > maxWriteChars) {
            return "替换内容过大";
        }
        int first = content.indexOf(search);
        if (first < 0) {
            return "在 " + normalized + " 里找不到这段内容，请重新读取文件后再试";
        }
        if (content.indexOf(search, first + 1) >= 0) {
            return "这段内容在 " + normalized + " 里出现多次，请带上更多上下文，确保唯一";
        }
        String updated = content.substring(0, first) + replacement
                + content.substring(first + search.length());
        if (updated.length() > maxWriteChars) {
            return "修改后文件过大，单文件最多 " + maxWriteChars + " 字符";
        }
        files.put(normalized, updated);
        changed.add(normalized);
        return "已替换 " + normalized + " 中的一处内容";
    }

    public String write(String path, String content) {
        if (isDeps(path)) {
            return READ_ONLY;
        }
        String normalized;
        try {
            normalized = FilePaths.normalize(path);
        } catch (IllegalArgumentException ex) {
            return "路径不合法：" + ex.getMessage();
        }
        if (content == null) {
            return "content 不能为空";
        }
        if (content.length() > maxWriteChars) {
            return "文件过大，单文件最多 " + maxWriteChars + " 字符";
        }
        files.put(normalized, content);
        changed.add(normalized);
        return "已写入 " + normalized + "（" + content.length() + " 字符）";
    }

    /**
     * 批量写入：每个文件单独校验，合法的照常写入，不因为一个文件有问题就整批丢弃。
     * 结果按文件逐条返回，模型能直接看到是哪个文件失败、为什么。
     */
    public String writeAll(List<EditAction.FileWrite> writes) {
        if (writes == null || writes.isEmpty()) {
            return "files 不能为空";
        }
        Set<String> before = new LinkedHashSet<>(changed);
        StringBuilder result = new StringBuilder();
        for (EditAction.FileWrite write : writes) {
            result.append(write(write.path(), write.content())).append('\n');
        }
        int written = changed.size() - before.size();
        result.insert(0, "批量写入完成：" + written + " / " + writes.size() + " 个文件\n");
        return result.toString().stripTrailing();
    }

    public String finish() {
        return "收到，平台开始检查";
    }

    /** 返回副本：下一轮修复会在这份文件树上继续修改，不能把只读视图传出去。 */
    public Map<String, String> files() {
        return new LinkedHashMap<>(files);
    }

    public List<String> changedFiles() {
        return new ArrayList<>(changed);
    }

    private static String safeDir(String dir) {
        return FilePaths.normalizeDir(dir);
    }

    private static boolean isDeps(String path) {
        return path != null && (path.equals("@deps") || path.startsWith(DependencyDocs.PREFIX));
    }
}
