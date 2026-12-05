package com.onetoall.quota.service;

import com.onetoall.common.exception.BusinessException;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.GenerationTaskMapper;
import com.onetoall.quota.entity.QuotaAccount;
import com.onetoall.quota.entity.QuotaLog;
import com.onetoall.quota.mapper.QuotaAccountMapper;
import com.onetoall.quota.mapper.QuotaLogMapper;
import com.onetoall.support.TestAppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 配额的结算规则：按 token 向上取整、失败全额退还、同一任务只结算一次。
 */
class QuotaServiceTest {

    private QuotaAccountMapper accountMapper;
    private QuotaLogMapper logMapper;
    private GenerationTaskMapper taskMapper;
    private QuotaService quotaService;
    private QuotaAccount account;

    @BeforeEach
    void setUp() {
        accountMapper = mock(QuotaAccountMapper.class);
        logMapper = mock(QuotaLogMapper.class);
        taskMapper = mock(GenerationTaskMapper.class);
        quotaService = new QuotaService(accountMapper, logMapper, taskMapper,
                TestAppProperties.defaults());

        account = new QuotaAccount();
        account.setUserId(2L);
        account.setBalance(500L);
        account.setDailyLimit(20);
        account.setDailyUsed(3);
        account.setDailyResetOn(LocalDate.now());
        when(accountMapper.selectOne(any())).thenReturn(account);
    }

    @Test
    void pointsRoundUpPerThousandTokens() {
        assertThat(quotaService.pointsFor(0)).isEqualTo(1);
        assertThat(quotaService.pointsFor(1)).isEqualTo(1);
        assertThat(quotaService.pointsFor(1_000)).isEqualTo(1);
        assertThat(quotaService.pointsFor(1_001)).isEqualTo(2);
        assertThat(quotaService.pointsFor(14_759)).isEqualTo(15);
    }

    @Test
    void reserveFailsWith429WhenTheConditionalUpdateMatchesNothing() {
        when(accountMapper.reserve(2L, 30)).thenReturn(0);

        assertThatThrownBy(() -> quotaService.reserve(2L, 7L, "generate"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> {
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(ex.getCode()).isEqualTo("QUOTA_EXCEEDED");
                });
        verify(logMapper, never()).insert(any(QuotaLog.class));
    }

    @Test
    void reserveDeductsAndWritesAFlowRecord() {
        when(accountMapper.reserve(2L, 20)).thenReturn(1);

        int points = quotaService.reserve(2L, 7L, "edit");

        assertThat(points).isEqualTo(20);
        ArgumentCaptor<QuotaLog> captor = ArgumentCaptor.forClass(QuotaLog.class);
        verify(logMapper).insert((QuotaLog) captor.capture());
        assertThat(captor.getValue().getChangeAmount()).isEqualTo(-20L);
        assertThat(captor.getValue().getReason()).isEqualTo(QuotaLog.REASON_GENERATE);
    }

    @Test
    void settleRefundsTheDifferenceBetweenReserveAndActualUsage() {
        when(taskMapper.claimQuotaSettlement(7L)).thenReturn(1);
        GenerationTask task = finishedTask(30, 10_000, 5_000);

        quotaService.settle(task);

        verify(accountMapper).adjust(2L, 15L);
    }

    @Test
    void settleIsSkippedWhenAnotherSweepAlreadyClaimedIt() {
        when(taskMapper.claimQuotaSettlement(7L)).thenReturn(0);

        quotaService.settle(finishedTask(30, 10_000, 5_000));

        verify(accountMapper, never()).adjust(anyLong(), anyLong());
    }

    @Test
    void refundReturnsTheWholeReserveAndReleasesTheDailySlot() {
        when(taskMapper.claimQuotaSettlement(7L)).thenReturn(1);

        quotaService.refund(finishedTask(30, 0, 0));

        verify(accountMapper).refund(2L, 30);
    }

    @Test
    void tasksWithoutReserveAreNotSettled() {
        quotaService.refund(finishedTask(0, 0, 0));

        verify(taskMapper, never()).claimQuotaSettlement(anyLong());
        verify(accountMapper, never()).refund(anyLong(), anyInt());
        verify(accountMapper, never()).adjust(eq(2L), anyLong());
    }

    private static GenerationTask finishedTask(int reserved, int prompt, int completion) {
        GenerationTask task = new GenerationTask();
        task.setId(7L);
        task.setUserId(2L);
        task.setReservedPoints(reserved);
        task.setPromptTokens(prompt);
        task.setCompletionTokens(completion);
        return task;
    }
}
