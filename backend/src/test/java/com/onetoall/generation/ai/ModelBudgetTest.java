package com.onetoall.generation.ai;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.support.TestAppProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ModelBudgetTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);

    @BeforeEach
    void emptyLedger() {
        when(db.queryForObject(anyString(), eq(Long.class), any(Object[].class))).thenReturn(0L);
    }

    @Test
    void smallerRemainingBudgetLimitsTheOutgoingCompletion() {
        var budget = new ModelBudget(db, new BigDecimal("0.00001"), BigDecimal.TEN);
        try (var scope = budget.open(1L, 2L)) {
            var hold = budget.reserve("qwen3.7-flash", "TOOLS", 10, 131072);
            assertThat(hold.outputLimit()).isEqualTo(10);
            assertThat(hold.amount()).isEqualTo(10_000);
            budget.settle(hold, 0, 0);
            verify(db, never()).update(startsWith("update model_call set"), any(Object[].class));
        }
        assertThatThrownBy(() -> budget.reserve("qwen3.7-flash", "TOOLS", 10, 10))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void exhaustedTaskAndDayBothStopBeforeEitherTransport() {
        for (boolean exhaustedDay : List.of(false, true)) {
            var budget = new ModelBudget(db, exhaustedDay ? BigDecimal.ONE : BigDecimal.ZERO,
                    exhaustedDay ? BigDecimal.ZERO : BigDecimal.TEN);
            var builder = mock(ChatClient.Builder.class);
            var client = mock(ChatClient.class);
            var model = mock(ChatModel.class);
            when(builder.build()).thenReturn(client);
            var gateway = new SpringAiModelGateway(provider(builder), provider(model),
                    TestAppProperties.defaults(), "qwen3.7-flash", budget);
            try (var scope = budget.open(1L, null)) {
                assertThatThrownBy(() -> gateway.complete("system", "user"))
                        .isInstanceOf(GenerationException.class)
                        .hasMessageContaining(exhaustedDay ? "今日" : "本次任务");
                assertThatThrownBy(() -> gateway.completeWithTools("system", "user", List.of(), List.of()))
                        .isInstanceOf(GenerationException.class);
            }
            verifyNoInteractions(client, model);
        }
    }

    @Test
    void upperBoundIncludesToolSchemasAndReplayedArguments() {
        var tool = new ModelGateway.ToolDescriptor("write", "写文件", "{\"type\":\"object\"}");
        var exchange = new ModelGateway.ToolExchange(null, List.of(new ModelGateway.ToolCall(
                "id", "write", "文".repeat(5000))), List.of(), null);
        assertThat(SpringAiModelGateway.inputBound("system", "user", List.of(exchange), List.of(tool)))
                .isGreaterThan(15_000);
        assertThat(ModelBudget.Rate.forPrompt("qwen3.7-flash", 32_000).input()).isEqualTo(200);
        assertThat(ModelBudget.Rate.forPrompt("qwen3.7-flash", 32_001).input()).isEqualTo(600);
        assertThat(ModelBudget.Rate.forPrompt("qwen3.7-plus", 256_001).output()).isEqualTo(24_000);
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
