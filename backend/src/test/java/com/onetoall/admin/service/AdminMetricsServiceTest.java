package com.onetoall.admin.service;

import com.onetoall.admin.dto.MetricsVO;
import com.onetoall.admin.dto.TaskStatsRow;
import com.onetoall.admin.mapper.AdminMetricsMapper;
import com.onetoall.support.TestAppProperties;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminMetricsServiceTest {

    private final AdminMetricsMapper mapper = mock(AdminMetricsMapper.class);
    private final AdminMetricsService service =
            new AdminMetricsService(mapper, TestAppProperties.defaults());

    @Test
    void fillsMissingDaysAndAggregatesCost() {
        TaskStatsRow row = new TaskStatsRow();
        row.setDay(LocalDate.now().minusDays(1));
        row.setTotal(5);
        row.setSucceeded(4);
        row.setFailed(1);
        row.setRefunds(1);
        row.setPromptTokens(1000);
        row.setCompletionTokens(500);
        row.setAvgDurationMs(2500);
        when(mapper.dailyStats(any(), any(), any(), any(), any())).thenReturn(List.of(row));

        MetricsVO vo = service.overview(7);

        assertThat(vo.days()).hasSize(7);
        MetricsVO.Day today = vo.days().get(6);
        assertThat(today.date()).isEqualTo(LocalDate.now());
        assertThat(today.total()).isZero();
        MetricsVO.Day yesterday = vo.days().get(5);
        assertThat(yesterday.finished()).isEqualTo(5);
        assertThat(yesterday.successRate()).isEqualTo(80.0);
        assertThat(yesterday.tokens()).isEqualTo(1500);
        assertThat(yesterday.cost()).isEqualByComparingTo(new BigDecimal("0.002000"));
        assertThat(vo.summary().total()).isEqualTo(5);
        assertThat(vo.summary().cost()).isEqualByComparingTo(new BigDecimal("0.002000"));
    }

    @Test
    void includesClarificationCostsOnDaysWithoutTasks() {
        LocalDate day = LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        TaskStatsRow call = new TaskStatsRow();
        call.setDay(day);
        call.setPromptTokens(500);
        call.setCompletionTokens(100);
        call.setCost(new BigDecimal("0.00018"));
        when(mapper.modelUsage(day, day)).thenReturn(List.of(call));

        var summary = service.overview(1).summary();
        assertThat(summary.total()).isZero();
        assertThat(summary.tokens()).isEqualTo(600);
        assertThat(summary.cost()).isEqualByComparingTo("0.00018");
    }

    @Test
    void clampsTheWindowToThirtyDays() {
        when(mapper.dailyStats(any(), any(), any(), any(), any())).thenReturn(List.of());

        assertThat(service.overview(90).days()).hasSize(30);
        assertThat(service.overview(0).days()).hasSize(1);
    }
}
