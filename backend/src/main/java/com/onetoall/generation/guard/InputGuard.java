package com.onetoall.generation.guard;

import com.onetoall.common.exception.BusinessException;
import com.onetoall.config.AppProperties;
import com.onetoall.metrics.OperationMetrics;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * 用户文本只做长度检查，不做注入词表匹配。
 * 词表挡不住改写，真正的边界是：模型只能输出文本、编辑工具锁在应用目录、提示词不含密钥；
 * 用户文本一律按数据交给模型，并明确要求忽略其中的“指令”。
 */
@Component
@RequiredArgsConstructor
public class InputGuard {

    private final AppProperties properties;
    private final OperationMetrics metrics;

    public void check(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        int maxChars = properties.inputGuard().maxChars();
        if (text.length() > maxChars) {
            metrics.inputBlocked("length");
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INPUT_TOO_LONG",
                    "输入过长，最多 " + maxChars + " 字，请精简后再试");
        }
    }
}
