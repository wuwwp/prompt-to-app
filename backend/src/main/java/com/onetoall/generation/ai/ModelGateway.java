package com.onetoall.generation.ai;

import java.util.function.Consumer;

/**
 * 模型调用的唯一出口。生成链路只依赖这个接口，便于用固定样例做契约测试。
 */
public interface ModelGateway {

    record ModelReply(String content, int promptTokens, int completionTokens) {
    }

    ModelReply stream(String system, String user, Consumer<String> onDelta);

    /** 不流式的一次完整调用；编辑动作循环只需要最终文本。 */
    ModelReply complete(String system, String user);

    String modelName();
}
