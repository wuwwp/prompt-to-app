package com.onetoall.generation.ai;

import java.util.List;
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

    /** 原生工具定义：参数 schema 是 JSON Schema 字符串，由模型 API 直接校验。 */
    record ToolDescriptor(String name, String description, String inputSchema) {
    }

    record ToolCall(String id, String name, String arguments) {
    }

    record ToolResult(String id, String name, String output) {
    }

    /**
     * 一轮工具往返：助手发起的调用与平台执行后的结果。
     * userMessage 用于平台补充一句提醒（例如检查未通过、模型只回了文字），没有时为 null。
     */
    record ToolExchange(String assistantContent, List<ToolCall> calls,
                        List<ToolResult> results, String userMessage) {
    }

    record ToolReply(String content, List<ToolCall> toolCalls, int promptTokens,
                     int completionTokens, String model, boolean truncated) {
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

    /**
     * 原生工具调用：一次请求返回若干工具调用，平台执行后按助手消息 + 工具结果的形式回传。
     * 默认实现直接失败，只有真正支持工具调用的网关才覆盖。
     */
    default ToolReply completeWithTools(String system, String user,
                                        List<ToolExchange> history,
                                        List<ToolDescriptor> tools) {
        throw new UnsupportedOperationException("当前模型网关不支持原生工具调用");
    }

    String modelName();
}
