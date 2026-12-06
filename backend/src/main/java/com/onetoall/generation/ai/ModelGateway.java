package com.onetoall.generation.ai;

import java.util.function.Consumer;

/**
 * 模型调用的唯一出口。生成链路只依赖这个接口，便于用固定样例做契约测试。
 * 阶段参数决定思考强度；实现负责按固定链降级。
 */
public interface ModelGateway {

    record ModelReply(String content, int promptTokens, int completionTokens,
                      String model, boolean truncated) {

        public ModelReply(String content, int promptTokens, int completionTokens) {
            this(content, promptTokens, completionTokens, "", false);
        }
    }

    ModelReply stream(String system, String user, Consumer<String> onDelta);

    /** 不流式的一次完整调用；编辑动作循环只需要最终文本。 */
    ModelReply complete(String system, String user);

    default ModelReply stream(String system, String user, ReasoningStage stage,
                              Consumer<String> onDelta) {
        return stream(system, user, onDelta);
    }

    default ModelReply complete(String system, String user, ReasoningStage stage) {
        return complete(system, user);
    }

    String modelName();
}
