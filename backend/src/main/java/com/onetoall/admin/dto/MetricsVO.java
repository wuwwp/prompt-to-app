package com.onetoall.admin.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 管理看板：按天给出任务量、成功率、耗时、token 与成本估算。
 * 成功率以已结束任务为分母；成本是 token × 配置单价的估算值。
 */
public record MetricsVO(List<Day> days, Summary summary, Pricing pricing) {

    public record Day(LocalDate date, long total, long finished, long succeeded, long failed,
                      long canceled, long refunds, double successRate, double avgDurationMs,
                      long promptTokens, long completionTokens, long tokens, BigDecimal cost) {
    }

    public record Summary(long total, long finished, long succeeded, long failed, long canceled,
                          long refunds, double successRate, double avgDurationMs,
                          long promptTokens, long completionTokens, long tokens,
                          BigDecimal cost) {
    }

    public record Pricing(BigDecimal inputPricePer1k, BigDecimal outputPricePer1k) {
    }
}
