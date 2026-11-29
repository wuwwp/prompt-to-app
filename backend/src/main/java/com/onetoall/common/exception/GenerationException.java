package com.onetoall.common.exception;

import lombok.Getter;

/**
 * 生成链路的可预期失败：带业务码，由 SSE 的 error 事件与任务记录原样输出。
 */
@Getter
public class GenerationException extends RuntimeException {

    private final String code;

    public GenerationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public static GenerationException modelError(String message) {
        return new GenerationException("MODEL_ERROR", message);
    }
}
