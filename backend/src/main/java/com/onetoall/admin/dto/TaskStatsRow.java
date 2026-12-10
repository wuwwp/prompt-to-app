package com.onetoall.admin.dto;

import lombok.Data;

import java.time.LocalDate;
import java.math.BigDecimal;

/**
 * 按天聚合的任务统计行，由 MyBatis 直接填充。
 */
@Data
public class TaskStatsRow {

    private LocalDate day;
    private long total;
    private long succeeded;
    private long failed;
    private long canceled;
    private long refunds;
    private long promptTokens;
    private long completionTokens;
    private double avgDurationMs;
    private BigDecimal cost = BigDecimal.ZERO;
}
