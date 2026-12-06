package com.onetoall.common.exception;

import lombok.Getter;

/**
 * 生成链路的可预期失败：带业务码，由 SSE 的 error 事件与任务记录原样输出。
 */
@Getter
public class GenerationException extends RuntimeException {

    private final String code;
    /** 换一个模型重试可能成功；欠费、鉴权、参数错误重试也没用。 */
    private final boolean retryable;

    public GenerationException(String code, String message) {
        this(code, message, false);
    }

    public GenerationException(String code, String message, boolean retryable) {
        super(message);
        this.code = code;
        this.retryable = retryable;
    }

    public static GenerationException modelError(String message) {
        return new GenerationException("MODEL_ERROR", message);
    }

    public static GenerationException modelError(String message, boolean retryable) {
        return new GenerationException("MODEL_ERROR", message, retryable);
    }
}
