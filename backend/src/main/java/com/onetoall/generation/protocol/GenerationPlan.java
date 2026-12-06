package com.onetoall.generation.protocol;

import java.util.List;

/**
 * 规划结果：产物模式由模型判断，用户不可见。
 * static 是可直接打开的 HTML/CSS/JS；vue 是固定模板里的 Vue 工程。
 */
public record GenerationPlan(String mode, List<FileSpec> files) {

    public static final String MODE_STATIC = "static";
    public static final String MODE_VUE = "vue";

    public record FileSpec(String path, String role) {
    }

    public boolean vue() {
        return MODE_VUE.equals(mode);
    }
}
