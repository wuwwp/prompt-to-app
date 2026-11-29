package com.onetoall.generation.protocol;

import java.util.List;

public record GenerationPlan(List<FileSpec> files) {

    public record FileSpec(String path, String role) {
    }
}
