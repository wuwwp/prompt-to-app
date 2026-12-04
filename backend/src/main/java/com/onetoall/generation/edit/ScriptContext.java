package com.onetoall.generation.edit;

import com.onetoall.generation.protocol.FilePaths;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 为点选修改挑出与元素相关的脚本：优先取引用了该 data-oid 的文件；
 * 一个都找不到时退回全部脚本（老产物可能用 id / class 选择元素）。
 * 只负责挑内容与截断，不判断脚本正确性。
 */
public final class ScriptContext {

    private static final int RELATED_FILE_CHARS = 4_000;
    private static final int FALLBACK_FILE_CHARS = 3_000;
    private static final int MAX_FILES = 3;

    public record Snippet(String path, String content, boolean related, boolean truncated) {
    }

    private ScriptContext() {
    }

    public static List<Snippet> collect(Map<String, String> files, String oid) {
        List<Map.Entry<String, String>> scripts = new ArrayList<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            if (FilePaths.isJs(entry.getKey()) && !entry.getValue().isBlank()) {
                scripts.add(entry);
            }
        }

        List<Snippet> related = new ArrayList<>();
        for (Map.Entry<String, String> entry : scripts) {
            if (references(entry.getValue(), oid)) {
                related.add(snippet(entry, oid, RELATED_FILE_CHARS, true));
                if (related.size() >= MAX_FILES) {
                    return related;
                }
            }
        }
        if (!related.isEmpty()) {
            return related;
        }

        List<Snippet> all = new ArrayList<>();
        for (Map.Entry<String, String> entry : scripts) {
            all.add(snippet(entry, oid, FALLBACK_FILE_CHARS, false));
            if (all.size() >= MAX_FILES) {
                break;
            }
        }
        return all;
    }

    private static boolean references(String content, String oid) {
        return oid != null && !oid.isBlank()
                && (content.contains("[data-oid=\"" + oid + "\"]")
                || content.contains("[data-oid='" + oid + "']"));
    }

    private static Snippet snippet(Map.Entry<String, String> entry, String oid, int max,
                                   boolean related) {
        String content = entry.getValue();
        if (content.length() <= max) {
            return new Snippet(entry.getKey(), content, related, false);
        }
        int index = oid == null || oid.isBlank() ? -1 : content.indexOf(oid);
        if (index < 0) {
            index = content.indexOf("data-oid");
        }
        int start = Math.max(0, index < 0 ? 0 : index - max / 3);
        int end = Math.min(content.length(), start + max);
        start = Math.max(0, end - max);
        String prefix = start > 0 ? "/* … 前面省略 */\n" : "";
        String suffix = end < content.length() ? "\n/* … 后面省略 */" : "";
        return new Snippet(entry.getKey(), prefix + content.substring(start, end) + suffix,
                related, true);
    }
}
