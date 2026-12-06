package com.onetoall.generation.agent;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.protocol.ModelJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析模型返回的单个动作。只接受已知动作与必填字段，其余一律拒绝，让模型重写。
 */
public final class EditActionParser {

    private static final int MAX_BATCH_FILES = 20;

    private EditActionParser() {
    }

    public static EditAction parse(String raw, ObjectMapper mapper) {
        JsonNode root;
        try {
            root = mapper.readTree(ModelJson.object(raw));
        } catch (RuntimeException ex) {
            throw new GenerationException("ACTION_INVALID", "返回的不是合法 JSON 动作");
        }
        String action = ModelJson.text(root, "action");
        if (action == null || action.isBlank()) {
            throw new GenerationException("ACTION_INVALID", "动作缺少 action");
        }
        return switch (action) {
            case EditAction.PLAN -> plan(root, mapper);
            case EditAction.LIST_FILES -> EditAction.list(ModelJson.text(root, "dir"));
            case EditAction.READ_FILE -> EditAction.read(required(root, "path"));
            case EditAction.SEARCH -> EditAction.search(ModelJson.text(root, "dir"),
                    ModelJson.text(root, "path"), required(root, "query"));
            case EditAction.REPLACE_IN_FILE -> replace(root);
            case EditAction.WRITE_FILE -> write(root);
            case EditAction.WRITE_FILES -> writeAll(root);
            case EditAction.CHECK -> EditAction.check();
            case EditAction.FINISH -> EditAction.finish();
            default -> throw new GenerationException("ACTION_INVALID", "未知动作：" + action);
        };
    }

    private static EditAction plan(JsonNode root, ObjectMapper mapper) {
        JsonNode routes = root.get("routes");
        if (routes == null || !routes.isArray() || routes.size() == 0) {
            throw new GenerationException("ACTION_INVALID",
                    "plan 缺少 routes 数组：每条路由要有 path 与 name");
        }
        for (JsonNode route : routes) {
            if (ModelJson.text(route, "path") == null || ModelJson.text(route, "name") == null) {
                throw new GenerationException("ACTION_INVALID",
                        "plan 的每条路由都必须同时有 path 与 name");
            }
        }
        JsonNode pages = root.get("pages");
        if (pages == null || !pages.isArray() || pages.size() == 0) {
            throw new GenerationException("ACTION_INVALID", "plan 缺少 pages 数组");
        }
        try {
            return EditAction.plan(mapper.writeValueAsString(root));
        } catch (RuntimeException ex) {
            throw new GenerationException("ACTION_INVALID", "plan 内容无法序列化");
        }
    }

    private static EditAction replace(JsonNode root) {
        String replacement = ModelJson.text(root, "replace");
        if (replacement == null) {
            throw new GenerationException("ACTION_INVALID", "replace_in_file 缺少 replace");
        }
        return EditAction.replace(required(root, "path"), required(root, "search"), replacement);
    }

    private static EditAction write(JsonNode root) {
        String content = ModelJson.text(root, "content");
        if (content == null) {
            throw new GenerationException("ACTION_INVALID", "write_file 缺少 content");
        }
        return EditAction.write(required(root, "path"), content);
    }

    private static EditAction writeAll(JsonNode root) {
        JsonNode files = root.get("files");
        if (files == null || !files.isArray() || files.isEmpty()) {
            throw new GenerationException("ACTION_INVALID",
                    "write_files 缺少 files 数组：[{\"path\":\"...\",\"content\":\"...\"}]");
        }
        if (files.size() > MAX_BATCH_FILES) {
            throw new GenerationException("ACTION_INVALID",
                    "write_files 一次最多 " + MAX_BATCH_FILES + " 个文件，请分批提交");
        }
        List<EditAction.FileWrite> writes = new ArrayList<>();
        for (JsonNode file : files) {
            String path = required(file, "path");
            String content = ModelJson.text(file, "content");
            if (content == null) {
                throw new GenerationException("ACTION_INVALID",
                        "write_files 的 " + path + " 缺少 content");
            }
            writes.add(new EditAction.FileWrite(path, content));
        }
        return EditAction.writeAll(writes);
    }

    private static String required(JsonNode root, String key) {
        String value = ModelJson.text(root, key);
        if (value == null || value.isBlank()) {
            throw new GenerationException("ACTION_INVALID", "动作缺少 " + key);
        }
        return value;
    }

}
