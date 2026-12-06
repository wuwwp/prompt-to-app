package com.onetoall.metrics;

import com.onetoall.generation.entity.GenerationTask;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 业务指标的统一出口。标签只用模型、任务类型、状态这类取值很少的维度；
 * 用户与应用维度留在任务表里查，避免标签基数爆炸。
 */
@Component
@RequiredArgsConstructor
public class OperationMetrics {

    private final MeterRegistry registry;

    public void taskSubmitted(String type, String model) {
        counter("onetoall.task.submitted", "提交的后台任务数",
                "type", type, "model", model).increment();
    }

    /**
     * 任务进入终态时调用一次。耗时按创建到结束计算，token 按实际落库的数量累计。
     */
    public void taskFinished(GenerationTask task) {
        if (task == null) {
            return;
        }
        String type = safe(task.getType());
        String status = safe(task.getStatus());
        counter("onetoall.task.finished", "结束的后台任务数",
                "type", type, "status", status).increment();
        recordDuration(type, status, task);
        recordTokens(type, "input", task.getPromptTokens());
        recordTokens(type, "output", task.getCompletionTokens());
        recordAgentWork(type, task);
    }

    /** 工具循环步数与修复轮数：回答“这次生成靠模型改了几次才跑通”。 */
    private void recordAgentWork(String type, GenerationTask task) {
        if (task.getAgentSteps() != null && task.getAgentSteps() > 0) {
            DistributionSummary.builder("onetoall.agent.steps")
                    .description("工具循环累计步数")
                    .tag("type", type)
                    .publishPercentileHistogram()
                    .register(registry)
                    .record(task.getAgentSteps());
        }
        if (task.getRepairRounds() != null && task.getRepairRounds() > 0) {
            DistributionSummary.builder("onetoall.repair.rounds")
                    .description("运行检查失败后的修复轮数")
                    .tag("type", type)
                    .publishPercentileHistogram()
                    .register(registry)
                    .record(task.getRepairRounds());
        }
    }

    public void inputBlocked(String reason) {
        counter("onetoall.input.blocked", "被输入防护拦截的请求数",
                "reason", reason).increment();
    }

    public void rateLimited(String group) {
        counter("onetoall.rate_limit.rejected", "被限流拒绝的请求数",
                "group", group).increment();
    }

    private void recordDuration(String type, String status, GenerationTask task) {
        LocalDateTime started = task.getCreatedAt();
        LocalDateTime ended = task.getFinishedAt();
        if (started == null) {
            return;
        }
        long millis = Duration.between(started, ended == null ? LocalDateTime.now() : ended)
                .toMillis();
        timer("onetoall.task.duration", "任务从创建到结束的耗时",
                "type", type, "status", status)
                .record(Duration.ofMillis(Math.max(0, millis)));
    }

    private void recordTokens(String type, String kind, Integer tokens) {
        if (tokens == null || tokens <= 0) {
            return;
        }
        counter("onetoall.task.tokens", "任务消耗的 token 数",
                "type", type, "kind", kind).increment(tokens);
    }

    private Counter counter(String name, String description, String... tags) {
        Counter.Builder builder = Counter.builder(name).description(description);
        for (int i = 0; i + 1 < tags.length; i += 2) {
            builder.tag(tags[i], safe(tags[i + 1]));
        }
        return builder.register(registry);
    }

    private Timer timer(String name, String description, String... tags) {
        Timer.Builder builder = Timer.builder(name).description(description);
        for (int i = 0; i + 1 < tags.length; i += 2) {
            builder.tag(tags[i], safe(tags[i + 1]));
        }
        return builder.register(registry);
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }
}
