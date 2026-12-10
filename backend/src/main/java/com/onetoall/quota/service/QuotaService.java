package com.onetoall.quota.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.config.AppProperties;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.GenerationTaskMapper;
import com.onetoall.quota.dto.QuotaVO;
import com.onetoall.quota.entity.QuotaAccount;
import com.onetoall.quota.entity.QuotaLog;
import com.onetoall.quota.mapper.QuotaAccountMapper;
import com.onetoall.quota.mapper.QuotaLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 配额：创建任务时预扣，成功后按实际 token 结算，失败或取消全额退还。
 * 扣减全部交给一条带条件的 update，并发下不会把余额扣成负数。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuotaService {

    private final QuotaAccountMapper accountMapper;
    private final QuotaLogMapper logMapper;
    private final GenerationTaskMapper taskMapper;
    private final AppProperties properties;

    public QuotaVO view(Long userId) {
        QuotaAccount account = requireAccount(userId);
        AppProperties.Quota config = properties.quota();
        boolean stale = account.getDailyResetOn().isBefore(LocalDate.now());
        return new QuotaVO(account.getBalance(),
                account.getDailyLimit(),
                stale ? 0 : account.getDailyUsed(),
                config.tokensPerPoint(),
                config.generateReserve(),
                config.editReserve(),
                account.getExperienceBalance() == null ? 0 : account.getExperienceBalance());
    }

    /** 任务真正开始运行时扣一次体验额度，排队阶段不动该额度。 */
    @Transactional
    public void chargeExperience(GenerationTask task) {
        if (task == null || task.getId() == null || task.getExperienceCharged() != null
                && task.getExperienceCharged() != 0) {
            return;
        }
        if (accountMapper.reserveExperience(task.getUserId()) == 0) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "EXPERIENCE_EXHAUSTED",
                    "体验次数已用完");
        }
        int rows = taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, task.getId())
                .eq(GenerationTask::getExperienceCharged, 0)
                .set(GenerationTask::getExperienceCharged, 1));
        if (rows == 0) {
            accountMapper.refundExperience(task.getUserId());
        }
    }

    /**
     * 在任务事务里预扣：余额不足或当日次数用完返回 429，事务回滚后任务与对话都不落库。
     *
     * @return 预扣的积分
     */
    public int reserve(Long userId, Long taskId, String taskType) {
        requireAccount(userId);
        int points = reservePoints(taskType);
        if (accountMapper.reserve(userId, points) == 0) {
            throw quotaExceeded(userId);
        }
        writeLog(userId, taskId, -points, QuotaLog.REASON_GENERATE);
        return points;
    }

    /**
     * 成功：按实际 token 折算积分，多退少补。
     */
    public void settle(GenerationTask task) {
        int reserved = reservedOf(task);
        if (reserved <= 0 || !claimSettlement(task.getId())) {
            return;
        }
        long actual = pointsFor((long) task.getPromptTokens() + task.getCompletionTokens());
        long delta = reserved - actual;
        if (delta == 0) {
            return;
        }
        accountMapper.adjust(task.getUserId(), delta);
        writeLog(task.getUserId(), task.getId(), delta,
                delta > 0 ? QuotaLog.REASON_REFUND : QuotaLog.REASON_GENERATE);
    }

    /**
     * 任务结束后统一结算：成功按 token 多退少补，失败或取消全额退还。只结算一次。
     */
    public void settleOrRefund(GenerationTask task) {
        if (task == null || !task.isFinished()) {
            return;
        }
        if (GenerationTask.STATUS_SUCCEEDED.equals(task.getStatus())) {
            settle(task);
        } else {
            refund(task);
        }
    }

    /**
     * 失败或取消：预扣全额退还，当日次数也退回去。
     */
    public void refund(GenerationTask task) {
        int reserved = reservedOf(task);
        if (reserved <= 0 || !claimSettlement(task.getId())) {
            return;
        }
        accountMapper.refund(task.getUserId(), reserved);
        if (Integer.valueOf(1).equals(task.getExperienceCharged())) {
            accountMapper.refundExperience(task.getUserId());
        }
        writeLog(task.getUserId(), task.getId(), reserved, QuotaLog.REASON_REFUND);
    }

    public int reservePoints(String taskType) {
        AppProperties.Quota config = properties.quota();
        return "edit".equals(taskType) ? config.editReserve() : config.generateReserve();
    }

    /**
     * 讨论回合预扣少量积分；不占每日生成次数，余额不足时按配额超限处理。
     */
    public int reserveDiscussion(Long userId) {
        requireAccount(userId);
        int points = Math.max(1, properties.quota().discussReserve());
        if (accountMapper.reserveDiscussion(userId, points) == 0) {
            throw quotaExceeded(userId);
        }
        writeLog(userId, null, -points, QuotaLog.REASON_DISCUSS);
        return points;
    }

    /**
     * 讨论成功：按本轮实际 token 多退少补，账单原因记为 discuss。
     */
    public void settleDiscussion(Long userId, int reserved, int promptTokens,
                                 int completionTokens) {
        long actual = pointsFor((long) promptTokens + completionTokens);
        long delta = reserved - actual;
        if (delta == 0) {
            return;
        }
        accountMapper.adjust(userId, delta);
        writeLog(userId, null, delta,
                delta > 0 ? QuotaLog.REASON_REFUND : QuotaLog.REASON_DISCUSS);
    }

    /** 讨论调用失败：全额退回预扣。 */
    public void refundDiscussion(Long userId, int reserved) {
        if (reserved <= 0) {
            return;
        }
        accountMapper.adjust(userId, reserved);
        writeLog(userId, null, reserved, QuotaLog.REASON_REFUND);
    }

    /**
     * 积分 = token / tokensPerPoint 向上取整；成功任务至少算 1 分，避免零用量记录。
     */
    long pointsFor(long tokens) {
        int unit = Math.max(1, properties.quota().tokensPerPoint());
        if (tokens <= 0) {
            return 1;
        }
        return (tokens + unit - 1) / unit;
    }

    QuotaAccount requireAccount(Long userId) {
        QuotaAccount account = find(userId);
        if (account != null) {
            return account;
        }
        QuotaAccount created = new QuotaAccount();
        created.setUserId(userId);
        created.setBalance((long) properties.quota().initialPoints());
        created.setExperienceBalance(5);
        created.setDailyLimit(properties.quota().dailyLimit());
        created.setDailyUsed(0);
        created.setDailyResetOn(LocalDate.now());
        try {
            accountMapper.insert(created);
        } catch (DuplicateKeyException ignored) {
            // 并发首次使用，另一个请求已经建好账户
        }
        QuotaAccount saved = find(userId);
        if (saved == null) {
            throw new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, "QUOTA_ACCOUNT_MISSING",
                    "配额账户创建失败，请稍后重试");
        }
        return saved;
    }

    private QuotaAccount find(Long userId) {
        return accountMapper.selectOne(Wrappers.<QuotaAccount>lambdaQuery()
                .eq(QuotaAccount::getUserId, userId)
                .last("limit 1"));
    }

    private BusinessException quotaExceeded(Long userId) {
        QuotaAccount account = find(userId);
        boolean dailyExhausted = account != null
                && !account.getDailyResetOn().isBefore(LocalDate.now())
                && account.getDailyUsed() >= account.getDailyLimit();
        if (dailyExhausted) {
            return new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "QUOTA_EXCEEDED",
                    "今天的生成次数已经用完，明天再来");
        }
        return new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "QUOTA_EXCEEDED",
                "积分不足，无法开始新的生成");
    }

    private void writeLog(Long userId, Long taskId, long change, String reason) {
        QuotaAccount after = find(userId);
        QuotaLog row = new QuotaLog();
        row.setUserId(userId);
        row.setTaskId(taskId);
        row.setChangeAmount(change);
        row.setBalanceAfter(after == null ? 0 : after.getBalance());
        row.setReason(reason);
        try {
            logMapper.insert(row);
        } catch (RuntimeException ex) {
            // 流水只是审计信息，写失败不能影响已经完成的扣减或退还
            log.warn("failed to write quota log, userId={}, taskId={}", userId, taskId, ex);
        }
    }

    private boolean claimSettlement(Long taskId) {
        return taskMapper.claimQuotaSettlement(taskId) > 0;
    }

    private static int reservedOf(GenerationTask task) {
        return task.getReservedPoints() == null ? 0 : task.getReservedPoints();
    }
}
