package com.onetoall.generation.ai;

import com.onetoall.common.exception.ClientGoneException;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@Slf4j
@Component
public class SpringAiModelGateway implements ModelGateway {

    private final ChatClient chatClient;
    private final String model;
    private final Duration timeout;
    private final OpenAiChatOptions.Builder optionsBuilder;

    public SpringAiModelGateway(ObjectProvider<ChatClient.Builder> builderProvider,
                                AppProperties properties,
                                @Value("${spring.ai.openai.chat.options.model:unknown}") String model,
                                @Value("${spring.ai.openai.chat.options.temperature:0.4}")
                                Double temperature,
                                @Value("${spring.ai.openai.chat.options.max-completion-tokens:8000}")
                                Integer maxCompletionTokens) {
        ChatClient.Builder builder = builderProvider.getIfAvailable();
        this.chatClient = builder == null ? null : builder.build();
        this.model = model;
        this.timeout = Duration.ofSeconds(properties.generation().timeoutSeconds());
        // 新版 Qwen 默认带思考，思考 token 也计费；生成代码不需要，显式关掉
        this.optionsBuilder = OpenAiChatOptions.builder()
                .model(model)
                .temperature(temperature)
                .maxCompletionTokens(maxCompletionTokens)
                .streamUsage(true)
                .extraBody(Map.of("enable_thinking", false));
        log.info("model configured: {}, thinking disabled", model);
    }

    @Override
    public ModelReply stream(String system, String user, Consumer<String> onDelta) {
        if (chatClient == null) {
            throw new GenerationException("MODEL_NOT_CONFIGURED", "模型服务未配置，请检查 ONETOALL_AI_API_KEY");
        }
        StringBuilder content = new StringBuilder();
        AtomicInteger promptTokens = new AtomicInteger();
        AtomicInteger completionTokens = new AtomicInteger();
        try {
            chatClient.prompt()
                    .options(optionsBuilder)
                    .system(system)
                    .user(user)
                    .stream()
                    .chatResponse()
                    .timeout(timeout)
                    .doOnNext(response -> {
                        collectUsage(response, promptTokens, completionTokens);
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
        return new ModelReply(content.toString(), promptTokens.get(), completionTokens.get());
    }

    @Override
    public ModelReply complete(String system, String user) {
        if (chatClient == null) {
            throw new GenerationException("MODEL_NOT_CONFIGURED", "模型服务未配置，请检查 ONETOALL_AI_API_KEY");
        }
        try {
            ChatResponse response = chatClient.prompt()
                    .options(optionsBuilder)
                    .system(system)
                    .user(user)
                    .call()
                    .chatResponse();
            AtomicInteger promptTokens = new AtomicInteger();
            AtomicInteger completionTokens = new AtomicInteger();
            collectUsage(response, promptTokens, completionTokens);
            return new ModelReply(textOf(response), promptTokens.get(), completionTokens.get());
        } catch (ClientGoneException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw translate(ex);
        }
    }

    @Override
    public String modelName() {
        return model;
    }

    private static void collectUsage(ChatResponse response, AtomicInteger prompt, AtomicInteger completion) {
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
        return GenerationException.modelError("模型调用失败：" + message);
    }

    private static String rootMessage(Throwable ex) {
        Throwable cursor = ex;
        while (cursor.getCause() != null && cursor.getCause() != cursor) {
            cursor = cursor.getCause();
        }
        String message = cursor.getMessage();
        return message == null || message.isBlank() ? cursor.getClass().getSimpleName() : message;
    }
}
