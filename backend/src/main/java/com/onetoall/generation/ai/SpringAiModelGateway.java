package com.onetoall.generation.ai;

import com.onetoall.common.exception.ClientGoneException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 模型调用的唯一实现：固定降级链 + 按阶段设置思考强度。
 * 只接受已确认模型，配置里出现未知名字时启动直接失败。
 */
@Slf4j
@Component
public class SpringAiModelGateway implements ModelGateway {

    /** 已确认可用、已核对输出上限的模型；降级链只能从这里取。 */
    public static final Set<String> KNOWN_MODELS =
            Set.of("qwen3.8-flash", "qwen3.7-plus", "qwen3.7-flash");

    private final ChatClient chatClient;
    private final ChatModel chatModel;
    private final List<String> chain;
    private final Duration timeout;
    private final double temperature;
    private final int maxOutputTokens;
    private final ModelBudget budget;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public SpringAiModelGateway(ObjectProvider<ChatClient.Builder> builderProvider,
                                ObjectProvider<ChatModel> chatModelProvider,
                                AppProperties properties,
                                @Value("${spring.ai.openai.chat.options.model:qwen3.8-flash}")
                                String primaryModel, ModelBudget budget) {
        this.budget = budget;
        ChatClient.Builder builder = builderProvider.getIfAvailable();
        this.chatClient = builder == null ? null : builder.build();
        // 原生工具调用直接走 ChatModel：ChatClient 默认会挂工具执行顾问，把执行权交给框架
        this.chatModel = chatModelProvider.getIfAvailable();

        AppProperties.Ai ai = properties.ai();
        List<String> configured = ai == null || ai.models() == null || ai.models().isEmpty()
                ? List.of(primaryModel) : ai.models();
        this.chain = validateChain(primaryModel, configured);
        this.timeout = Duration.ofSeconds(Math.max(1,
                ai == null ? 180 : ai.timeoutSeconds()));
        this.temperature = ai == null ? 0.4 : ai.temperature();
        this.maxOutputTokens = ai == null ? 131_072 : (int) ai.maxOutputTokens();
        log.info("model chain configured: {}, max output {}, thinking per stage",
                chain, maxOutputTokens);
    }

    private static List<String> validateChain(String primaryModel, List<String> configured) {
        Set<String> unique = new LinkedHashSet<>();
        for (String raw : configured) {
            String model = raw == null ? "" : raw.trim();
            if (model.isEmpty()) {
                continue;
            }
            if (!KNOWN_MODELS.contains(model)) {
                throw new IllegalStateException("未知模型：" + model
                        + "；只允许 " + String.join("、", KNOWN_MODELS));
            }
            unique.add(model);
        }
        if (unique.isEmpty()) {
            throw new IllegalStateException("没有配置任何可用模型");
        }
        if (!KNOWN_MODELS.contains(primaryModel)) {
            throw new IllegalStateException("未知主模型：" + primaryModel);
        }
        // 主模型放最前，其余按配置顺序作为固定降级链；主模型不必在列表里重复写
        List<String> ordered = new ArrayList<>();
        ordered.add(primaryModel);
        for (String model : unique) {
            if (!model.equals(primaryModel)) {
                ordered.add(model);
            }
        }
        return List.copyOf(ordered);
    }

    @Override
    public ModelReply stream(String system, String user, Consumer<String> onDelta) {
        return stream(system, user, ReasoningStage.GENERATE, onDelta);
    }

    @Override
    public ModelReply stream(String system, String user, ReasoningStage stage,
                             Consumer<String> onDelta) {
        return withFallback(model -> streamOnce(model, stage, system, user, onDelta));
    }

    @Override
    public ModelReply complete(String system, String user) {
        return complete(system, user, ReasoningStage.REPAIR);
    }

    @Override
    public ModelReply complete(String system, String user, ReasoningStage stage) {
        return withFallback(model -> completeOnce(model, stage, system, user));
    }

    @Override
    public ToolReply completeWithTools(String system, String user, List<ToolExchange> history,
                                       List<ToolDescriptor> tools) {
        return withFallback(model -> completeToolsOnce(model, system, user, history, tools));
    }

    @Override
    public String modelName() {
        return chain.getFirst();
    }

    private ModelReply streamOnce(String model, ReasoningStage stage, String system, String user,
                                  Consumer<String> onDelta) {
        if (chatClient == null) {
            throw new GenerationException("MODEL_NOT_CONFIGURED",
                    "模型服务未配置，请检查 ONETOALL_AI_API_KEY");
        }
        StringBuilder content = new StringBuilder();
        AtomicInteger promptTokens = new AtomicInteger(-1);
        AtomicInteger completionTokens = new AtomicInteger(-1);
        boolean[] truncated = {false};
        int outputLimit = stage == ReasoningStage.VERIFY ? Math.min(maxOutputTokens, 4_096) : maxOutputTokens;
        var hold = budget.reserve(model, stage.name(), inputBound(system, user, List.of(), List.of()), outputLimit);
        try {
            chatClient.prompt()
                    .options(options(model, stage, hold.outputLimit()))
                    .system(system)
                    .user(user)
                    .stream()
                    .chatResponse()
                    .timeout(timeout)
                    .doOnNext(response -> {
                        collectUsage(response, promptTokens, completionTokens);
                        truncated[0] |= isTruncated(response);
                        String text = textOf(response);
                        if (!text.isEmpty()) {
                            content.append(text);
                            onDelta.accept(text);
                        }
                    })
                    .blockLast();
        } catch (ClientGoneException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw translate(ex);
        }
        budget.settle(hold, promptTokens.get(), completionTokens.get());
        return new ModelReply(content.toString(), Math.max(0, promptTokens.get()), Math.max(0, completionTokens.get()),
                model, truncated[0]);
    }

    private ModelReply completeOnce(String model, ReasoningStage stage, String system, String user) {
        // 复用流式调用，才能拿到 180 秒硬超时；非流式 call() 没有超时，卡住会一直占着任务
        return streamOnce(model, stage, system, user, chunk -> {
        });
    }

    /**
     * 原生工具调用的一轮：把历史消息原样还原成 assistant(tool_calls) + tool(results)，
     * 平台自己执行工具，所以这里只声明工具、不挂工具的自动执行顾问。
     */
    private ToolReply completeToolsOnce(String model, String system, String user,
                                        List<ToolExchange> history, List<ToolDescriptor> tools) {
        if (chatModel == null) {
            throw new GenerationException("MODEL_NOT_CONFIGURED",
                    "模型服务未配置，请检查 ONETOALL_AI_API_KEY");
        }
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(system));
        messages.add(new UserMessage(user));
        if (history != null) {
            for (ToolExchange exchange : history) {
                boolean hasAssistant = exchange.assistantContent() != null
                        || (exchange.calls() != null && !exchange.calls().isEmpty());
                if (hasAssistant) {
                    messages.add(AssistantMessage.builder()
                            .content(exchange.assistantContent() == null
                                    ? "" : exchange.assistantContent())
                            .toolCalls(toolCallsOf(exchange.calls()))
                            .build());
                }
                if (exchange.results() != null && !exchange.results().isEmpty()) {
                    messages.add(ToolResponseMessage.builder()
                            .responses(exchange.results().stream()
                                    .map(result -> new ToolResponseMessage.ToolResponse(
                                            result.id(), result.name(), result.output()))
                                    .toList())
                            .build());
                }
                if (exchange.userMessage() != null && !exchange.userMessage().isBlank()) {
                    messages.add(new UserMessage(exchange.userMessage()));
                }
            }
        }
        ChatResponse response;
        var hold = budget.reserve(model, "TOOLS", inputBound(system, user, history, tools), maxOutputTokens);
        try {
            response = chatModel.call(new Prompt(messages, toolOptions(model, tools, hold.outputLimit())));
        } catch (RuntimeException ex) {
            throw translate(ex);
        }
        AtomicInteger promptTokens = new AtomicInteger(-1);
        AtomicInteger completionTokens = new AtomicInteger(-1);
        collectUsage(response, promptTokens, completionTokens);
        budget.settle(hold, promptTokens.get(), completionTokens.get());
        List<ToolCall> calls = new ArrayList<>();
        if (response != null && response.getResult() != null
                && response.getResult().getOutput() != null
                && response.getResult().getOutput().getToolCalls() != null) {
            for (AssistantMessage.ToolCall call
                    : response.getResult().getOutput().getToolCalls()) {
                calls.add(new ToolCall(call.id(), call.name(), call.arguments()));
            }
        }
        return new ToolReply(textOf(response), calls, Math.max(0, promptTokens.get()),
                Math.max(0, completionTokens.get()), model, isTruncated(response));
    }

    // UTF-8 字节数保守覆盖文本分词，并为消息包装和工具协议留量。
    static int inputBound(String system, String user, List<ToolExchange> history, List<ToolDescriptor> tools) {
        int bytes = JSON.writeValueAsBytes(java.util.Arrays.asList(system, user, history, tools)).length;
        return Math.addExact(1024, Math.multiplyExact(bytes, 2));
    }

    private OpenAiChatOptions toolOptions(String model, List<ToolDescriptor> tools, int outputLimit) {
        return OpenAiChatOptions.builder()
                .model(model)
                .temperature(temperature)
                .maxRetries(0)
                .maxCompletionTokens(outputLimit)
                .timeout(timeout)
                .extraBody(extraBody(ReasoningStage.REPAIR))
                // 思考模式不支持 tool_choice=required，保持默认的 auto
                .parallelToolCalls(true)
                .toolCallbacks(toolCallbacks(tools))
                .build();
    }

    private static List<AssistantMessage.ToolCall> toolCallsOf(List<ToolCall> calls) {
        if (calls == null) {
            return List.of();
        }
        return calls.stream()
                .map(call -> new AssistantMessage.ToolCall(call.id(), "function",
                        call.name(), call.arguments()))
                .toList();
    }

    /** 只用于把工具声明发给模型；执行由平台在循环里完成，因此 call 永远不会被调用。 */
    private static List<ToolCallback> toolCallbacks(List<ToolDescriptor> tools) {
        List<ToolCallback> callbacks = new ArrayList<>();
        if (tools == null) {
            return callbacks;
        }
        for (ToolDescriptor tool : tools) {
            ToolDefinition definition = DefaultToolDefinition.builder()
                    .name(tool.name())
                    .description(tool.description())
                    .inputSchema(tool.inputSchema())
                    .build();
            callbacks.add(new ToolCallback() {
                @Override
                public ToolDefinition getToolDefinition() {
                    return definition;
                }

                @Override
                public String call(String toolInput) {
                    throw new UnsupportedOperationException("工具由平台执行");
                }
            });
        }
        return callbacks;
    }

    /**
     * 固定降级链：429、5xx、网络异常、模型下线时换下一个；
     * 欠费、鉴权、参数错误换模型也没用，直接返回。
     */
    private <T> T withFallback(Function<String, T> call) {
        for (int i = 0; i < chain.size(); i++) {
            String model = chain.get(i);
            try {
                return call.apply(model);
            } catch (ClientGoneException ex) {
                throw ex;
            } catch (GenerationException ex) {
                if (!fallbackAllowed(ex) || i == chain.size() - 1) {
                    throw ex;
                }
                log.warn("model {} unavailable ({}), falling back to {}",
                        model, ex.getMessage(), chain.get(i + 1));
            }
        }
        throw new GenerationException("MODEL_UNAVAILABLE", "模型服务暂不可用，请稍后重试");
    }

    private OpenAiChatOptions.Builder options(String model, ReasoningStage stage, int outputLimit) {
        return OpenAiChatOptions.builder()
                .model(model)
                .temperature(temperature)
                .maxRetries(0)
                .maxCompletionTokens(outputLimit)
                .streamUsage(true)
                .extraBody(extraBody(stage));
    }

    private static Map<String, Object> extraBody(ReasoningStage stage) {
        Map<String, Object> extra = new LinkedHashMap<>();
        if (stage.thinkingEnabled()) {
            extra.put("enable_thinking", true);
            extra.put("reasoning_effort", stage.effort());
        } else {
            extra.put("enable_thinking", false);
        }
        return extra;
    }

    private static boolean isTruncated(ChatResponse response) {
        if (response == null || response.getResult() == null
                || response.getResult().getMetadata() == null) {
            return false;
        }
        return response.getResult().getMetadata().getFinishReasonCategory()
                == FinishReasonCategory.TRUNCATED;
    }

    private static void collectUsage(ChatResponse response, AtomicInteger prompt,
                                     AtomicInteger completion) {
        if (response == null || response.getMetadata() == null) {
            return;
        }
        Usage usage = response.getMetadata().getUsage();
        if (usage == null) {
            return;
        }
        if (usage.getPromptTokens() != null) {
            prompt.set(usage.getPromptTokens());
        }
        if (usage.getCompletionTokens() != null) {
            completion.set(usage.getCompletionTokens());
        }
    }

    private static String textOf(ChatResponse response) {
        if (response == null || response.getResult() == null
                || response.getResult().getOutput() == null
                || response.getResult().getOutput().getText() == null) {
            return "";
        }
        return response.getResult().getOutput().getText();
    }

    private static boolean fallbackAllowed(GenerationException ex) {
        return !"MODEL_QUOTA".equals(ex.getCode())
                && !"MODEL_NOT_CONFIGURED".equals(ex.getCode())
                && ex.isRetryable();
    }

    private static GenerationException translate(RuntimeException ex) {
        String raw = rootMessage(ex);
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("insufficient") || lower.contains("quota") || lower.contains("balance")
                || lower.contains("欠费") || lower.contains("额度") || lower.contains("arrears")) {
            log.warn("model quota exhausted: {}", raw);
            return new GenerationException("MODEL_QUOTA", "模型额度不足，请稍后再试或联系管理员");
        }
        log.warn("model call failed: {}", raw);
        String message = raw.length() > 200 ? raw.substring(0, 200) + "..." : raw;
        boolean retryable = retryableHttpStatus(ex) || isTransient(lower);
        return GenerationException.modelError("模型调用失败：" + message, retryable);
    }

    private static boolean retryableHttpStatus(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null && cursor.getCause() != cursor) {
            if (cursor instanceof RestClientResponseException http) {
                int code = http.getStatusCode().value();
                return code == 429 || code >= 500;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static boolean isTransient(String lower) {
        return lower.contains("429") || lower.contains("503") || lower.contains("502")
                || lower.contains("500") || lower.contains("timeout") || lower.contains("timed out")
                || lower.contains("connection reset") || lower.contains("stream was reset")
                || lower.contains("premature") || lower.contains("unexpected end")
                || lower.contains("connect exception")
                || lower.contains("model not found") || lower.contains("not exist");
    }

    private static String rootMessage(Throwable ex) {
        Throwable cursor = ex;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            if (cursor instanceof RestClientResponseException http
                    && http.getResponseBodyAsString() != null) {
                return http.getStatusCode() + " " + http.getResponseBodyAsString();
            }
            cursor = cursor.getCause();
        }
        String message = cursor.getMessage();
        return message == null || message.isBlank() ? cursor.getClass().getSimpleName() : message;
    }

}
