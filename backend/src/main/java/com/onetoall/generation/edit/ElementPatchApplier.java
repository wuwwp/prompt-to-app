package com.onetoall.generation.edit;

import com.onetoall.common.exception.GenerationException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 把模型返回的片段写回源码：HTML 按选中元素的区间替换，样式按规则区间替换。
 * 只改这些区间，其余内容逐字节不变；任何非法输入都抛异常，调用方据此不落盘。
 */
public final class ElementPatchApplier {

    private static final int MAX_ELEMENT_CHARS = 300_000;

    public record Applied(Map<String, String> files, List<String> changedFiles) {
    }

    private ElementPatchApplier() {
    }

    public static Applied apply(Map<String, String> files, ElementRange element,
                                ElementPatch patch, List<CssRule> rules) {
        String elementHtml = patch.element() == null ? "" : patch.element().trim();
        if (elementHtml.isEmpty()) {
            throw new GenerationException("PATCH_INVALID", "模型没有返回元素源码");
        }
        if (elementHtml.length() > MAX_ELEMENT_CHARS) {
            throw new GenerationException("PATCH_INVALID", "返回的元素过大");
        }
        if (elementHtml.contains("```")) {
            throw new GenerationException("PATCH_INVALID", "元素源码里混入了 Markdown 围栏");
        }
        if (!keepsOid(elementHtml, element.oid())) {
            throw new GenerationException("PATCH_INVALID",
                    "返回的片段缺少 data-oid=\"" + element.oid() + "\"");
        }

        Map<String, String> updated = new LinkedHashMap<>(files);
        String html = requireFile(files, element.path());
        updated.put(element.path(), html.substring(0, element.start())
                + elementHtml + html.substring(element.end()));

        applyStyles(files, updated, patch.styles(), rules);

        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> entry : updated.entrySet()) {
            if (!Objects.equals(files.get(entry.getKey()), entry.getValue())) {
                changed.add(entry.getKey());
            }
        }
        if (changed.isEmpty()) {
            throw new GenerationException("PATCH_INVALID", "修改后内容没有变化");
        }
        return new Applied(updated, changed);
    }

    private static void applyStyles(Map<String, String> files, Map<String, String> updated,
                                    List<ElementPatch.StylePatch> patches, List<CssRule> rules) {
        if (patches == null || patches.isEmpty()) {
            return;
        }
        Map<String, CssRule> byId = new LinkedHashMap<>();
        for (CssRule rule : rules) {
            byId.put(rule.id(), rule);
        }
        Map<String, List<Replacement>> byFile = new LinkedHashMap<>();
        for (ElementPatch.StylePatch patch : patches) {
            CssRule rule = byId.get(patch.id());
            if (rule == null) {
                throw new GenerationException("PATCH_INVALID", "样式编号不存在：" + patch.id());
            }
            String content = patch.content() == null ? "" : patch.content().trim();
            if (!content.contains("{") || !content.contains("}")) {
                throw new GenerationException("PATCH_INVALID",
                        "样式 " + patch.id() + " 必须返回完整规则（选择器 + 花括号）");
            }
            byFile.computeIfAbsent(rule.file(), key -> new ArrayList<>())
                    .add(new Replacement(rule.start(), rule.end(), content));
        }
        for (Map.Entry<String, List<Replacement>> entry : byFile.entrySet()) {
            String css = requireFile(files, entry.getKey());
            List<Replacement> replacements = entry.getValue();
            replacements.sort(Comparator.comparingInt(Replacement::start).reversed());
            StringBuilder builder = new StringBuilder(css);
            for (Replacement replacement : replacements) {
                builder.replace(replacement.start(), replacement.end(), replacement.content());
            }
            updated.put(entry.getKey(), builder.toString());
        }
    }

    private static String requireFile(Map<String, String> files, String path) {
        String content = files.get(path);
        if (content == null) {
            throw new GenerationException("PATCH_INVALID", "找不到文件：" + path);
        }
        return content;
    }

    private record Replacement(int start, int end, String content) {
    }

    static boolean keepsOid(String html, String oid) {
        return Pattern.compile("data-oid\\s*=\\s*[\"']" + Pattern.quote(oid) + "[\"']")
                .matcher(html).find();
    }
}
