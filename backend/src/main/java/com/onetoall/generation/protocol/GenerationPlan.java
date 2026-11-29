package com.onetoall.generation.protocol;

import java.util.List;

public record GenerationPlan(List<FileSpec> files) {

    public record FileSpec(String path, String role) {
    }

    public static GenerationPlan fallback() {
        return new GenerationPlan(List.of(
                new FileSpec("index.html", "页面结构、文案与 data-oid 标记"),
                new FileSpec("style.css", "页面样式"),
                new FileSpec("app.js", "交互逻辑")
        ));
    }
}
