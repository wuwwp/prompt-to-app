package com.onetoall.generation.protocol;

import com.onetoall.common.exception.GenerationException;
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
