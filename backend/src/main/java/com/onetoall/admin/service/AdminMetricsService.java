package com.onetoall.admin.service;

import com.onetoall.admin.dto.MetricsVO;
import com.onetoall.admin.dto.TaskStatsRow;
import com.onetoall.admin.mapper.AdminMetricsMapper;
import com.onetoall.config.AppProperties;
import com.onetoall.generation.entity.GenerationTask;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 看板的数据来自任务表，与后续评测报告同源，不另造一套数字。
 * 没有任务的日期补零，前端不用处理缺口。
 */
@Service
@RequiredArgsConstructor
public class AdminMetricsService {

    private static final int MAX_DAYS = 30;

    private final AdminMetricsMapper metricsMapper;
    private final AppProperties properties;

    public MetricsVO overview(int days) {
        int window = Math.clamp(days, 1, MAX_DAYS);
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        LocalDate from = today.minusDays(window - 1L);
        List<TaskStatsRow> rows = metricsMapper.dailyStats(
                from.atStartOfDay(), today.plusDays(1).atStartOfDay(),
                GenerationTask.STATUS_SUCCEEDED, GenerationTask.STATUS_FAILED,
                GenerationTask.STATUS_CANCELED);
        Map<LocalDate, TaskStatsRow> byDay = new HashMap<>();
        for (TaskStatsRow row : rows) {
            byDay.put(row.getDay(), row);
        }
        MetricsVO.Pricing pricing = pricing();
        Map<LocalDate, TaskStatsRow> usage = new HashMap<>();
        for (TaskStatsRow row : metricsMapper.modelUsage(from, today)) {
            usage.put(row.getDay(), row);
        }
        List<MetricsVO.Day> result = new ArrayList<>(window);
        for (int i = 0; i < window; i++) {
            LocalDate date = from.plusDays(i);
            result.add(day(date, byDay.getOrDefault(date, new TaskStatsRow()),
                    usage.getOrDefault(date, new TaskStatsRow()), pricing));
        }
        return new MetricsVO(result, summarize(result), pricing);
    }

    private MetricsVO.Day day(LocalDate date, TaskStatsRow row, TaskStatsRow usage, MetricsVO.Pricing pricing) {
        long finished = row.getSucceeded() + row.getFailed() + row.getCanceled();
        long promptTokens = row.getPromptTokens() + usage.getPromptTokens();
        long completionTokens = row.getCompletionTokens() + usage.getCompletionTokens();
        return new MetricsVO.Day(date, row.getTotal(), finished, row.getSucceeded(),
                row.getFailed(), row.getCanceled(), row.getRefunds(),
                rate(row.getSucceeded(), finished), round(row.getAvgDurationMs(), 1),
                promptTokens, completionTokens, promptTokens + completionTokens,
                usage.getCost().add(cost(row.getPromptTokens(), row.getCompletionTokens(), pricing)));
    }

    private MetricsVO.Summary summarize(List<MetricsVO.Day> days) {
        long total = 0;
        long finished = 0;
        long succeeded = 0;
        long failed = 0;
        long canceled = 0;
        long refunds = 0;
        long promptTokens = 0;
        long completionTokens = 0;
        double durationSum = 0;
        BigDecimal cost = BigDecimal.ZERO;
        for (MetricsVO.Day day : days) {
            total += day.total();
            finished += day.finished();
            succeeded += day.succeeded();
            failed += day.failed();
            canceled += day.canceled();
            refunds += day.refunds();
            promptTokens += day.promptTokens();
            completionTokens += day.completionTokens();
            durationSum += day.avgDurationMs() * day.finished();
            cost = cost.add(day.cost());
        }
        double avgDuration = finished == 0 ? 0 : durationSum / finished;
        return new MetricsVO.Summary(total, finished, succeeded, failed, canceled, refunds,
                rate(succeeded, finished), round(avgDuration, 1),
                promptTokens, completionTokens, promptTokens + completionTokens,
                cost.setScale(6, RoundingMode.HALF_UP));
    }

    private MetricsVO.Pricing pricing() {
        BigDecimal input = properties.metrics() == null || properties.metrics().inputPricePer1k() == null
                ? BigDecimal.ZERO : properties.metrics().inputPricePer1k();
        BigDecimal output = properties.metrics() == null || properties.metrics().outputPricePer1k() == null
                ? BigDecimal.ZERO : properties.metrics().outputPricePer1k();
        return new MetricsVO.Pricing(input, output);
    }

    private BigDecimal cost(long promptTokens, long completionTokens, MetricsVO.Pricing pricing) {
        return com.onetoall.metrics.TokenCost.estimate(pricing.inputPricePer1k(),
                pricing.outputPricePer1k(), promptTokens, completionTokens);
    }

    private static double rate(long succeeded, long finished) {
        return finished == 0 ? 0 : round(succeeded * 100.0 / finished, 1);
    }

    private static double round(double value, int digits) {
        return BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_UP).doubleValue();
    }
}
