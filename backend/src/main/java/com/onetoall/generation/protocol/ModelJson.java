package com.onetoall.generation.protocol;

/**
 * 模型输出里常见的“一段说明 + 一个 JSON 对象”：统一从第一个 { 取到最后一个 }。
 */
public final class ModelJson {

    private ModelJson() {
    }

    public static String object(String raw) {
        String content = raw == null ? "" : raw.trim();
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("没有找到 JSON 对象");
        }
        return content.substring(start, end + 1);
    }
}
