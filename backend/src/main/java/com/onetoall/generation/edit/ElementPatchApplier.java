package com.onetoall.generation.edit;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.protocol.FilePaths;
import com.onetoall.generation.protocol.HtmlOids;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 把模型返回的片段写回源码：HTML 按选中元素的区间替换，样式按规则区间替换。
 * 只改这些区间，其余内容逐字节不变；任何非法输入都抛异常，调用方据此不落盘。
 */
public final class ElementPatchApplier {

    private static final int MAX_ELEMENT_CHARS = 300_000;
    private static final int MAX_SCRIPT_MATCH_CHARS = 20_000;

    public record Applied(Map<String, String> files, List<String> changedFiles) {

        public static Applied of(Map<String, String> before, Map<String, String> after) {
            List<String> changed = new ArrayList<>();
            for (Map.Entry<String, String> entry : after.entrySet()) {
                if (!Objects.equals(before.get(entry.getKey()), entry.getValue())) {
                    changed.add(entry.getKey());
                }
            }
            return new Applied(after, changed);
        }
    }

    private ElementPatchApplier() {
    }

    public static Applied apply(Map<String, String> files, ElementRange element,
                                ElementPatch patch, List<CssRule> rules) {
        String elementHtml = patch.element() == null ? "" : patch.element().trim();
        Map<String, String> updated = new LinkedHashMap<>(files);
        if (!elementHtml.isEmpty()) {
            if (elementHtml.length() > MAX_ELEMENT_CHARS) {
                throw new GenerationException("PATCH_INVALID", "返回的元素过大");
            }
            if (elementHtml.contains("```")) {
                throw new GenerationException("PATCH_INVALID", "元素源码里混入了 Markdown 围栏");
            }
            if (!HtmlOids.contains(elementHtml, element.oid())) {
                throw new GenerationException("PATCH_INVALID",
                        "返回的片段缺少 data-oid=\"" + element.oid() + "\"");
            }
            String html = requireFile(files, element.path());
            updated.put(element.path(), html.substring(0, element.start())
                    + elementHtml + html.substring(element.end()));
        }

        applyStyles(files, updated, patch.styles(), rules);
        applyScripts(updated, patch.scripts());

        Applied applied = Applied.of(files, updated);
        if (applied.changedFiles().isEmpty()) {
            throw new GenerationException("PATCH_INVALID", "修改后内容没有变化，可能已经改过了；刷新预览后再试");
        }
        return applied;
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

    private static void applyScripts(Map<String, String> updated,
                                     List<ElementPatch.ScriptPatch> patches) {
        if (patches == null || patches.isEmpty()) {
            return;
        }
        for (ElementPatch.ScriptPatch patch : patches) {
            String path = patch.path();
            if (!FilePaths.isJs(path)) {
                throw new GenerationException("PATCH_INVALID", "只能修改脚本文件：" + path);
            }
            String content = requireFile(updated, path);
            String oldContent = patch.oldContent();
            String newContent = patch.newContent();
            if (oldContent.length() > MAX_SCRIPT_MATCH_CHARS
                    || newContent.length() > MAX_SCRIPT_MATCH_CHARS) {
                throw new GenerationException("PATCH_INVALID", "脚本改动过大：" + path);
            }
            if (oldContent.equals(newContent)) {
                throw new GenerationException("PATCH_INVALID", "脚本修改没有变化：" + path);
            }
            int first = content.indexOf(oldContent);
            if (first < 0) {
                throw new GenerationException("PATCH_INVALID",
                        "脚本里找不到要替换的内容：" + path);
            }
            if (content.indexOf(oldContent, first + 1) >= 0) {
                throw new GenerationException("PATCH_INVALID",
                        "要替换的内容在脚本里出现多次，请给出更完整的片段：" + path);
            }
            updated.put(path, content.substring(0, first) + newContent
                    + content.substring(first + oldContent.length()));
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
}
