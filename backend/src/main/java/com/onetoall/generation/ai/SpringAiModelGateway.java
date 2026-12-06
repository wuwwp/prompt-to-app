package com.onetoall.generation.ai;

import com.onetoall.common.exception.ClientGoneException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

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
    private final List<String> chain;
    private final Duration timeout;
    private final double temperature;
    private final int maxOutputTokens;

    public SpringAiModelGateway(ObjectProvider<ChatClient.Builder> builderProvider,
                                AppProperties properties,
                                @Value("${spring.ai.openai.chat.options.model:qwen3.8-flash}")
                                String primaryModel) {
        ChatClient.Builder builder = builderProvider.getIfAvailable();
        this.chatClient = builder == null ? null : builder.build();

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
        AtomicInteger promptTokens = new AtomicInteger();
        AtomicInteger completionTokens = new AtomicInteger();
        boolean[] truncated = {false};
        try {
            chatClient.prompt()
                    .options(options(model, stage))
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
        return new ModelReply(content.toString(), promptTokens.get(), completionTokens.get(),
                model, truncated[0]);
    }

    private ModelReply completeOnce(String model, ReasoningStage stage, String system, String user) {
        // 复用流式调用，才能拿到 180 秒硬超时；非流式 call() 没有超时，卡住会一直占着任务
        return streamOnce(model, stage, system, user, chunk -> {
        });
    }

    /**
     * 固定降级链：429、5xx、网络异常、模型下线时换下一个；
     * 欠费、鉴权、参数错误换模型也没用，直接返回。
     */
    private ModelReply withFallback(ModelCall call) {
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

    private OpenAiChatOptions.Builder options(String model, ReasoningStage stage) {
        Map<String, Object> extra = new LinkedHashMap<>();
        if (stage.thinkingEnabled()) {
            extra.put("enable_thinking", true);
            extra.put("reasoning_effort", stage.effort());
        } else {
            extra.put("enable_thinking", false);
        }
        return OpenAiChatOptions.builder()
                .model(model)
                .temperature(temperature)
                .maxCompletionTokens(maxOutputTokens)
                .streamUsage(true)
                .extraBody(extra);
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

    @FunctionalInterface
    private interface ModelCall {
        ModelReply apply(String model);
    }
}
