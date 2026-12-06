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
        return parsePlan(raw, null);
    }

    /**
     * @param requiredMode 已有应用沿用原模式时由调用方指定；为空才采用模型选择的模式
     */
    public GenerationPlan parsePlan(String raw, String requiredMode) {
        String json = extractJson(raw);
        JsonNode root;
        try {
            root = objectMapper.readTree(json);
        } catch (RuntimeException ex) {
            throw new GenerationException("PLAN_INVALID", "规划结果不是合法 JSON");
        }
        String mode = root.isObject() ? ModelJson.text(root, "mode") : null;
        boolean vue = requiredMode != null
                ? GenerationPlan.MODE_VUE.equals(requiredMode)
                : "vue".equalsIgnoreCase(mode);
        String planMode = vue ? GenerationPlan.MODE_VUE : GenerationPlan.MODE_STATIC;
        Set<String> allowed = vue ? FilePaths.VUE_EXTENSIONS : FilePaths.STATIC_EXTENSIONS;
        int limit = vue ? 12 : 3;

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
            if (!allowed.contains(FilePaths.extension(path))) {
                continue;
            }
            if (vue && !path.startsWith("src/")) {
                continue;
            }
            if (seen.add(path)) {
                files.add(new GenerationPlan.FileSpec(path, role));
            }
            if (files.size() >= limit) {
                break;
            }
        }
        if (files.isEmpty()) {
            throw new GenerationException("PLAN_INVALID", "规划结果没有可用文件");
        }
        if (!vue) {
            return new GenerationPlan(planMode, withIndexFirst(files));
        }
        return new GenerationPlan(planMode, files);
    }

    /** 静态产物必须有 index.html，且放在第一项。 */
    private static List<GenerationPlan.FileSpec> withIndexFirst(
            List<GenerationPlan.FileSpec> files) {
        int indexAt = -1;
        for (int i = 0; i < files.size(); i++) {
            if (files.get(i).path().equals("index.html")) {
                indexAt = i;
                break;
            }
        }
        if (indexAt < 0) {
            // 静态模式最多 3 个文件：补入口时挤掉最后一个，不能变成 4 个
            if (files.size() >= 3) {
                files.remove(files.size() - 1);
            }
            files.add(0, new GenerationPlan.FileSpec("index.html", "页面入口"));
        } else if (indexAt > 0) {
            GenerationPlan.FileSpec index = files.remove(indexAt);
            files.add(0, index);
        }
        return files;
    }

    public String extractJson(String raw) {
        try {
            return ModelJson.object(stripFence(raw));
        } catch (IllegalArgumentException ex) {
            throw new GenerationException("PLAN_INVALID", "规划结果不是合法 JSON");
        }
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
