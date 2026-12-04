package com.onetoall.generation.protocol;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.edit.ElementPatch;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文本协议解析：模型只输出代码块或 JSON，这里负责去掉围栏、提取有效内容。
 */
@Component
public class CodeProtocol {

    private static final Pattern FENCE = Pattern.compile("```[a-zA-Z0-9]*\\s*\\n?(.*?)```", Pattern.DOTALL);

    private final ObjectMapper objectMapper;

    public CodeProtocol(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String extractCode(String raw, String extension) {
        if (raw == null || raw.isBlank()) {
            throw new GenerationException("EMPTY_OUTPUT", "模型没有返回内容");
        }
        String content = stripFence(raw).trim();
        if ("html".equals(extension)) {
            int doctype = indexOfIgnoreCase(content, "<!doctype");
            if (doctype > 0) {
                content = content.substring(doctype).trim();
            }
        }
        if (content.isEmpty()) {
            throw new GenerationException("EMPTY_OUTPUT", "模型返回的代码为空");
        }
        if (content.contains("```")) {
            content = content.replace("```", "");
        }
        return content;
    }

    public GenerationPlan parsePlan(String raw) {
        String json = extractJson(raw);
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (RuntimeException ex) {
            throw new GenerationException("PLAN_INVALID", "规划结果不是合法 JSON");
        }
        JsonNode filesNode = root.isArray() ? root : root.get("files");
        if (filesNode == null || !filesNode.isArray() || filesNode.isEmpty()) {
            throw new GenerationException("PLAN_INVALID", "规划结果缺少文件清单");
        }
        List<GenerationPlan.FileSpec> files = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonNode node : filesNode) {
            String rawPath = node.isTextual() ? node.asString() : node.path("path").asString("");
            String role = node.path("role").asString("");
            if (rawPath == null || rawPath.isBlank()) {
                continue;
            }
            String path;
            try {
                path = FilePaths.normalize(rawPath);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            if (seen.add(path)) {
                files.add(new GenerationPlan.FileSpec(path, role));
            }
            if (files.size() >= 6) {
                break;
            }
        }
        if (files.isEmpty()) {
            throw new GenerationException("PLAN_INVALID", "规划结果没有可用文件");
        }
        int indexAt = -1;
        for (int i = 0; i < files.size(); i++) {
            if (files.get(i).path().equals("index.html")) {
                indexAt = i;
                break;
            }
        }
        if (indexAt < 0) {
            files.add(0, new GenerationPlan.FileSpec("index.html", "页面入口"));
        } else if (indexAt > 0) {
            GenerationPlan.FileSpec index = files.remove(indexAt);
            files.add(0, index);
        }
        return new GenerationPlan(files);
    }

    /**
     * 片段修改的结果：新的元素源码 + 需要替换的样式规则。
     * 模型返回的偏移量一律忽略，位置由平台索引决定。
     */
    public ElementPatch parsePatch(String raw) {
        String json = extractJson(raw);
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (RuntimeException ex) {
            throw new GenerationException("PATCH_INVALID", "修改结果不是合法 JSON");
        }
        String element = root.path("element").asString("");
        if (element.isBlank()) {
            element = root.path("html").asString("");
        }
        JsonNode stylesNode = root.get("styles") != null ? root.get("styles") : root.get("css");
        List<ElementPatch.StylePatch> styles = new ArrayList<>();
        if (stylesNode != null && stylesNode.isArray()) {
            for (JsonNode node : stylesNode) {
                String id = node.path("id").asString("");
                String content = node.path("content").asString("");
                if (!id.isBlank() && !content.isBlank()) {
                    styles.add(new ElementPatch.StylePatch(id, content));
                }
            }
        }
        List<ElementPatch.ScriptPatch> scripts = new ArrayList<>();
        JsonNode scriptsNode = root.get("scripts");
        if (scriptsNode != null && scriptsNode.isArray()) {
            for (JsonNode node : scriptsNode) {
                String path = node.path("path").asString("");
                String oldContent = text(node, "oldContent", "old");
                String newContent = text(node, "newContent", "new");
                if (!path.isBlank() && !oldContent.isBlank() && newContent != null) {
                    scripts.add(new ElementPatch.ScriptPatch(path, oldContent, newContent));
                }
            }
        }
        if (element.isBlank() && styles.isEmpty() && scripts.isEmpty()) {
            throw new GenerationException("PATCH_INVALID", "修改结果没有任何内容");
        }
        return new ElementPatch(element, styles, scripts);
    }

    private static String text(JsonNode node, String primary, String alias) {
        if (node.hasNonNull(primary)) {
            return node.path(primary).asString();
        }
        if (node.hasNonNull(alias)) {
            return node.path(alias).asString();
        }
        return null;
    }

    public String extractJson(String raw) {
        String content = stripFence(raw).trim();
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new GenerationException("PLAN_INVALID", "规划结果不是合法 JSON");
        }
        return content.substring(start, end + 1);
    }

    private static String stripFence(String raw) {
        Matcher matcher = FENCE.matcher(raw);
        String best = null;
        while (matcher.find()) {
            String candidate = matcher.group(1);
            if (best == null || candidate.length() > best.length()) {
                best = candidate;
            }
        }
        return best == null ? raw : best;
    }

    private static int indexOfIgnoreCase(String text, String token) {
        return text.toLowerCase(java.util.Locale.ROOT).indexOf(token);
    }
}
