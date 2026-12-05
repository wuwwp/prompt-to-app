package com.onetoall.generation.agent;

import com.onetoall.generation.protocol.FilePaths;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 编辑循环的工作区：在内存里读写文件，所有路径都先经过 FilePaths 校验。
 * 工具失败不抛异常，而是把原因作为观察结果交回模型，让它自己修正。
 */
public final class EditWorkspace {

    static final int MAX_READ_CHARS = 40_000;
    static final int MAX_WRITE_CHARS = 200_000;
    static final int MAX_SEARCH_QUERY_CHARS = 200;
    static final int MAX_SEARCH_RESULTS = 20;
    /** 命中行上下各带几行原文：模型要拿逐字片段做 replace，单行且去掉缩进不够用。 */
    static final int SEARCH_CONTEXT_LINES = 2;

    private final Map<String, String> files;
    private final Set<String> changed = new LinkedHashSet<>();

    public EditWorkspace(Map<String, String> files) {
        this.files = files;
    }

    public String list(String dir) {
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
        if (content.length() > MAX_READ_CHARS) {
            return "文件过大，只返回前 " + MAX_READ_CHARS + " 字符：\n"
                    + content.substring(0, MAX_READ_CHARS);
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
                if (matched >= MAX_SEARCH_RESULTS) {
                    truncated = true;
                    break;
                }
                matched++;
                int from = Math.max(0, i - SEARCH_CONTEXT_LINES);
                int to = Math.min(lines.length - 1, i + SEARCH_CONTEXT_LINES);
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
            hits.append("……命中超过 ").append(MAX_SEARCH_RESULTS)
                    .append(" 处，只显示前 ").append(MAX_SEARCH_RESULTS).append(" 处\n");
        }
        return hits.toString().stripTrailing();
    }

    public String replace(String path, String search, String replacement) {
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
        if (search.length() > MAX_WRITE_CHARS || replacement.length() > MAX_WRITE_CHARS) {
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
        if (updated.length() > MAX_WRITE_CHARS) {
            return "修改后文件过大，单文件最多 " + MAX_WRITE_CHARS + " 字符";
        }
        files.put(normalized, updated);
        changed.add(normalized);
        return "已替换 " + normalized + " 中的一处内容";
    }

    public String write(String path, String content) {
        String normalized;
        try {
            normalized = FilePaths.normalize(path);
        } catch (IllegalArgumentException ex) {
            return "路径不合法：" + ex.getMessage();
        }
        if (content == null) {
            return "content 不能为空";
        }
        if (content.length() > MAX_WRITE_CHARS) {
            return "文件过大，单文件最多 " + MAX_WRITE_CHARS + " 字符";
        }
        files.put(normalized, content);
        changed.add(normalized);
        return "已写入 " + normalized + "（" + content.length() + " 字符）";
    }

    public String finish() {
        return "收到，平台开始检查";
    }

    public Map<String, String> files() {
        return java.util.Collections.unmodifiableMap(files);
    }

    public List<String> changedFiles() {
        return new ArrayList<>(changed);
    }

    private static String safeDir(String dir) {
        return FilePaths.normalizeDir(dir);
    }
}
