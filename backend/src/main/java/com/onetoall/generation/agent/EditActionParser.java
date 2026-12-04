package com.onetoall.generation.agent;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.protocol.ModelJson;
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
            root = mapper.readTree(ModelJson.object(raw));
        } catch (RuntimeException ex) {
            throw new GenerationException("ACTION_INVALID", "返回的不是合法 JSON 动作");
        }
        String action = text(root, "action");
        if (action == null || action.isBlank()) {
            throw new GenerationException("ACTION_INVALID", "动作缺少 action");
        }
        return switch (action) {
            case EditAction.LIST_FILES -> EditAction.list(text(root, "dir"));
            case EditAction.READ_FILE -> EditAction.read(required(root, "path"));
            case EditAction.SEARCH -> EditAction.search(text(root, "dir"), text(root, "path"),
                    required(root, "query"));
            case EditAction.REPLACE_IN_FILE -> replace(root);
            case EditAction.WRITE_FILE -> write(root);
            case EditAction.FINISH -> EditAction.finish();
            default -> throw new GenerationException("ACTION_INVALID", "未知动作：" + action);
        };
    }

    private static EditAction replace(JsonNode root) {
        String replacement = text(root, "replace");
        if (replacement == null) {
            throw new GenerationException("ACTION_INVALID", "replace_in_file 缺少 replace");
        }
        return EditAction.replace(required(root, "path"), required(root, "search"), replacement);
    }

    private static EditAction write(JsonNode root) {
        String content = text(root, "content");
        if (content == null) {
            throw new GenerationException("ACTION_INVALID", "write_file 缺少 content");
        }
        return EditAction.write(required(root, "path"), content);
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

}
