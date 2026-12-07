package com.onetoall.generation.agent;

import java.util.HashSet;
import java.util.Set;

/**
 * 按行搜索文本并带上下文：工作区与 @deps 依赖声明共用同一份输出格式。
 * 重叠的上下文行只输出一次，避免一个文件里连续命中时同一段内容重复刷屏。
 */
final class TextSearch {

    record Result(int matched, String text, boolean truncated) {
    }

    /**
     * @param remaining 还能再报告多少处命中；到 0 后再遇到命中就标记 truncated
     */
    static Result scan(String label, String content, String query, int contextLines,
                       int remaining) {
        String[] lines = content.split("\n", -1);
        Set<Integer> shown = new HashSet<>();
        StringBuilder hits = new StringBuilder();
        int matched = 0;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].contains(query)) {
                continue;
            }
            if (matched >= remaining) {
                return new Result(matched, hits.toString(), true);
            }
            matched++;
            int from = Math.max(0, i - contextLines);
            int to = Math.min(lines.length - 1, i + contextLines);
            for (int j = from; j <= to; j++) {
                if (!shown.add(j)) {
                    continue;
                }
                hits.append(label).append(':').append(j + 1).append(": ")
                        .append(lines[j].stripTrailing()).append('\n');
            }
        }
        return new Result(matched, hits.toString(), false);
    }

    private TextSearch() {
    }
}
