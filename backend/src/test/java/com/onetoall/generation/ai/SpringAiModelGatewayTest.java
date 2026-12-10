package com.onetoall.generation.ai;

import com.onetoall.support.TestAppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class SpringAiModelGatewayTest {

    @Test
    void rejectsUnknownModelsAtStartup() {
        assertThatThrownBy(() -> new SpringAiModelGateway(provider(), chatModelProvider(),
                TestAppProperties.withAiModels(List.of("qwen3.8-flash", "mystery-model")),
                "qwen3.8-flash", mock(ModelBudget.class)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("未知模型");
    }

    @Test
    void acceptsTheConfirmedChainAndKeepsPrimaryFirst() {
        SpringAiModelGateway gateway = new SpringAiModelGateway(provider(), chatModelProvider(),
                TestAppProperties.withAiModels(List.of("qwen3.7-plus", "qwen3.8-flash")),
                "qwen3.8-flash", mock(ModelBudget.class));

        assertThat(gateway.modelName()).isEqualTo("qwen3.8-flash");
    }

    @Test
    void primaryModelDoesNotNeedToBeRepeatedInTheFallbackList() {
        SpringAiModelGateway gateway = new SpringAiModelGateway(provider(), chatModelProvider(),
                TestAppProperties.withAiModels(List.of("qwen3.7-plus", "qwen3.7-flash")),
                "qwen3.8-flash", mock(ModelBudget.class));

        assertThat(gateway.modelName()).isEqualTo("qwen3.8-flash");
    }

    @Test
    void reasoningStagesMapToExpectedEffort() {
        assertThat(ReasoningStage.DISCUSSION.effort()).isEqualTo("medium");
        assertThat(ReasoningStage.PLAN.effort()).isEqualTo("low");
        assertThat(ReasoningStage.GENERATE.effort()).isEqualTo("none");
        assertThat(ReasoningStage.REPAIR.effort()).isEqualTo("medium");
        assertThat(ReasoningStage.GENERATE.thinkingEnabled()).isFalse();
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<ChatClient.Builder> provider() {
        ObjectProvider<ChatClient.Builder> provider = mock(ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(null);
        return provider;
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<ChatModel> chatModelProvider() {
        ObjectProvider<ChatModel> provider = mock(ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(null);
        return provider;
    }
}
