package com.onetoall.generation.agent;

import com.onetoall.common.exception.GenerationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 解析模型返回的单个动作。只接受已知动作与必填字段，其余一律拒绝，让模型重写。
 */
public final class EditActionParser {

    private EditActionParser() {
    }

    public static EditAction parse(String raw, ObjectMapper mapper) {
        JsonNode root;
        try {
            root = mapper.readTree(extractJson(raw));
        } catch (RuntimeException ex) {
            throw new GenerationException("ACTION_INVALID", "返回的不是合法 JSON 动作");
        }
        String action = text(root, "action");
        if (action == null || action.isBlank()) {
            throw new GenerationException("ACTION_INVALID", "动作缺少 action");
        }
        return switch (action) {
            case EditAction.LIST_FILES -> new EditAction(action, text(root, "dir"), null,
                    null, null, null, null);
            case EditAction.READ_FILE -> new EditAction(action, null,
                    required(root, "path"), null, null, null, null);
            case EditAction.SEARCH -> search(root);
            case EditAction.REPLACE_IN_FILE -> replace(root);
            case EditAction.WRITE_FILE -> write(root);
            case EditAction.FINISH -> new EditAction(action, null, null, null, null, null, null);
            default -> throw new GenerationException("ACTION_INVALID", "未知动作：" + action);
        };
    }

    private static EditAction search(JsonNode root) {
        return new EditAction(EditAction.SEARCH, text(root, "dir"), text(root, "path"),
                required(root, "query"), null, null, null);
    }

    private static EditAction replace(JsonNode root) {
        String replace = text(root, "replace");
        if (replace == null) {
            throw new GenerationException("ACTION_INVALID", "replace_in_file 缺少 replace");
        }
        return new EditAction(EditAction.REPLACE_IN_FILE, null, required(root, "path"),
                null, required(root, "search"), replace, null);
    }

    private static EditAction write(JsonNode root) {
        String content = text(root, "content");
        if (content == null) {
            throw new GenerationException("ACTION_INVALID", "write_file 缺少 content");
        }
        return new EditAction(EditAction.WRITE_FILE, null, required(root, "path"),
                null, null, null, content);
    }

    private static String required(JsonNode root, String key) {
        String value = text(root, key);
        if (value == null || value.isBlank()) {
            throw new GenerationException("ACTION_INVALID", "动作缺少 " + key);
        }
        return value;
    }

    private static String text(JsonNode root, String key) {
        JsonNode value = root.get(key);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static String extractJson(String raw) {
        String content = raw == null ? "" : raw.trim();
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new GenerationException("ACTION_INVALID", "没有找到 JSON 对象");
        }
        return content.substring(start, end + 1);
    }
}
