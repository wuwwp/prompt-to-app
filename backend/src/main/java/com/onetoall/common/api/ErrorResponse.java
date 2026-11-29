package com.onetoall.common.api;

public record ErrorResponse(String code, String message, String requestId) {
}
