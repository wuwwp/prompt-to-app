package com.onetoall.generation.dto;

import jakarta.validation.constraints.NotBlank;

public record DiscussionRequest(
        @NotBlank(message = "先说说你想做什么")
        String message
) {
}
