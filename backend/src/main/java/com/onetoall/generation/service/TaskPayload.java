package com.onetoall.generation.service;

import com.onetoall.common.exception.GenerationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * generation_task.payload 的唯一读写点：任务的附加参数放在这里，缺省为 null。
 * 写入方与读取方共用同一份结构，避免各自啃 JSON 字符串。
 */
record TaskPayload(String selector, String tag, String text, String pagePath,
                   Integer baseVersionNo, Integer abandonFromVersionNo) {

    static TaskPayload empty() {
        return new TaskPayload(null, null, null, null, null, null);
    }

    static TaskPayload forEdit(String selector, String tag, String text, String pagePath) {
        return new TaskPayload(selector, tag, text, pagePath, null, null);
    }

    static TaskPayload forRetry(Integer baseVersionNo, Integer abandonFromVersionNo) {
        return new TaskPayload(null, null, null, null, baseVersionNo, abandonFromVersionNo);
    }

    static TaskPayload parse(String json, ObjectMapper mapper) {
        if (json == null || json.isBlank()) {
            return empty();
        }
        JsonNode node;
        try {
            node = mapper.readTree(json);
        } catch (RuntimeException ex) {
            throw new GenerationException("INVALID_TASK", "任务参数无法解析");
        }
        return new TaskPayload(text(node, "selector"), text(node, "tag"), text(node, "text"),
                text(node, "pagePath"), integer(node, "baseVersionNo"),
                integer(node, "abandonFromVersionNo"));
    }

    String json(ObjectMapper mapper) {
        return mapper.writeValueAsString(this);
    }

    private static String text(JsonNode node, String key) {
        JsonNode value = node.get(key);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static Integer integer(JsonNode node, String key) {
        JsonNode value = node.get(key);
        return value == null || value.isNull() ? null : value.asInt();
    }
}
