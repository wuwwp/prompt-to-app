package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.service.AppService;
import com.onetoall.common.api.CursorPage;
import com.onetoall.common.api.PageResult;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.dto.TaskCreateRequest;
import com.onetoall.generation.dto.TaskVO;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.guard.InputGuard;
import com.onetoall.generation.mapper.GenerationTaskMapper;
import com.onetoall.generation.queue.TaskQueue;
import com.onetoall.generation.queue.TaskRuntime;
import com.onetoall.generation.sse.SseGenerationSink;
import com.onetoall.generation.sse.TaskEventStore;
import com.onetoall.metrics.OperationMetrics;
import com.onetoall.quota.service.QuotaService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TaskService {

    private final GenerationTaskMapper taskMapper;
    private final AppService appService;
    private final ChatService chatService;
    private final ModelGateway modelGateway;
    private final ObjectMapper objectMapper;
    private final VersionService versionService;
    private final QuotaService quotaService;
    private final TaskQueue taskQueue;
    private final TaskRuntime taskRuntime;
    private final TaskEventStore eventStore;
    private final TaskSupport taskSupport;
    private final OperationMetrics metrics;
    private final InputGuard inputGuard;

    @Transactional
    public TaskVO create(UserPrincipal principal, Long appId, TaskCreateRequest request,
                         String idempotencyKey) {
        // 锁住应用行，串行化“检查进行中任务 + 插入任务”，避免并发创建两个任务
        App app = appService.requireOwnedForUpdate(principal, appId);
        String type = StringUtils.hasText(request.type()) ? request.type() : "generate";
        boolean edit = "edit".equals(type);
        if (!edit && !"generate".equals(type)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_TASK",
                    "当前阶段只支持生成与点选修改");
        }
        TaskPayload payload = TaskPayload.empty();
        if (edit) {
            if (!StringUtils.hasText(request.selector())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_TARGET",
                        "请先选中要修改的元素");
            }
            payload = TaskPayload.forEdit(request.selector().trim(),
                    StringUtils.trimWhitespace(request.tag()),
                    StringUtils.trimWhitespace(request.text()),
                    StringUtils.trimWhitespace(request.pagePath()));
        }
        if (StringUtils.hasText(idempotencyKey)) {
            if (idempotencyKey.length() > 64) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                        "幂等键最长 64 个字符");
            }
            TaskVO existing = findByKey(idempotencyKey, principal, appId);
            if (existing != null) {
                return existing;
            }
        }
        Long active = taskMapper.selectCount(Wrappers.<GenerationTask>lambdaQuery()
                .eq(GenerationTask::getAppId, appId)
                .in(GenerationTask::getStatus,
                        GenerationTask.STATUS_QUEUED, GenerationTask.STATUS_RUNNING));
        if (active != null && active > 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "TASK_IN_PROGRESS",
                    "这个应用还有生成任务没结束");
        }

        if (request.retryMessageId() != null) {
            payload = prepareRetry(appId, request.retryMessageId(), edit);
        }
        String instruction = StringUtils.hasText(request.instruction())
                ? request.instruction().trim()
                : "";
        ChatMessage discussionMessage = null;
        if (request.discussionMessageId() != null) {
            discussionMessage = chatService.find(appId, request.discussionMessageId());
            if (discussionMessage == null
                    || !ChatMessage.ROLE_USER.equals(discussionMessage.getRole())
                    || discussionMessage.getTaskId() != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_MESSAGE",
                        "这条消息不能用于生成");
            }
            if (!StringUtils.hasText(instruction)) {
                instruction = discussionMessage.getContent();
            }
        }
        if (!StringUtils.hasText(instruction) && !edit && request.retryMessageId() == null) {
            instruction = app.effectiveRequirement();
        }
        if (!StringUtils.hasText(instruction)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_INSTRUCTION",
                    edit ? "请先描述要改什么" : "请先描述需求");
        }
        // 长度与明显的指令劫持在这里拦下；模型本身没有危险权限，规则只做体验与成本保护
        inputGuard.check(instruction);

        GenerationTask task = new GenerationTask();
        task.setAppId(appId);
        task.setUserId(principal.id());
        task.setType(type);
        task.setPayload(payload.json(objectMapper));
        task.setStatus(GenerationTask.STATUS_QUEUED);
        task.setProgress(0);
        task.setModel(modelGateway.modelName());
        task.setPromptTokens(0);
        task.setCompletionTokens(0);
        task.setCost(BigDecimal.ZERO);
        task.setErrorMessage("");
        task.setReservedPoints(quotaService.reservePoints(type));
        task.setIdempotencyKey(StringUtils.hasText(idempotencyKey) ? idempotencyKey : null);
        try {
            taskMapper.insert(task);
        } catch (DuplicateKeyException ex) {
            TaskVO existing = findByKey(idempotencyKey, principal, appId);
            if (existing == null) {
                throw ex;
            }
            return existing;
        }

        // 先落任务再预扣：预扣失败会抛 429，整个事务回滚，任务与对话都不会留下
        quotaService.reserve(principal.id(), task.getId(), type);

        if (discussionMessage == null) {
            chatService.add(appId, principal.id(), ChatMessage.ROLE_USER, instruction, task.getId());
        } else {
            // 对话里的这条用户消息已经落库，把任务挂上去即可，不重复写一条
            chatService.bindTask(discussionMessage.getId(), task.getId());
        }
        // 与任务同事务写本地消息表：任务提交失败则消息不落库，消息发不出去则任务还在库里
        taskQueue.enqueue(task.getId());
        afterCommit(() -> metrics.taskSubmitted(type, task.getModel()));
        return TaskVO.from(task);
    }

    /**
     * 重试 = 丢弃这条消息及其之后的对话，从它之前的那一版重新生成。
     * 返回生成链路用的坐标：基准版本号（0 表示空白），以及从哪一版开始作废。
     */
    private TaskPayload prepareRetry(Long appId, Long messageId, boolean edit) {
        if (edit) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "RETRY_NOT_SUPPORTED",
                    "点选修改不能重试，请重新选中元素");
        }
        ChatMessage target = chatService.find(appId, messageId);
        if (target == null || !ChatMessage.ROLE_USER.equals(target.getRole())
                || target.getVersionNo() == null) {
            throw BusinessException.notFound("这条消息不能重试");
        }
        AppVersion base = versionService.previousActive(appId, target.getVersionNo());
        int baseVersionNo = base == null ? 0 : base.getVersionNo();
        // 对话在发送时立即删除；被放弃的版本等生成成功后再作废，失败时仍可回滚
        chatService.deleteAfterMessage(appId, target.getId());
        return TaskPayload.forRetry(baseVersionNo, target.getVersionNo());
    }

    public GenerationTask requireOwned(UserPrincipal principal, Long taskId) {
        GenerationTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw BusinessException.notFound("任务不存在");
        }
        if (!principal.canAccess(task.getUserId())) {
            throw BusinessException.notFound("任务不存在");
        }
        return task;
    }

    private TaskVO findByKey(String idempotencyKey, UserPrincipal principal, Long appId) {
        GenerationTask existing = taskMapper.selectOne(Wrappers.<GenerationTask>lambdaQuery()
                .eq(GenerationTask::getIdempotencyKey, idempotencyKey));
        if (existing == null) {
            return null;
        }
        assertSameScope(existing, principal, appId);
        return TaskVO.from(existing);
    }

    private static void assertSameScope(GenerationTask task, UserPrincipal principal, Long appId) {
        if (!task.getUserId().equals(principal.id()) || !task.getAppId().equals(appId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "幂等键已被其它请求使用");
        }
    }

    /**
     * 只有把 queued 改成 running 的唯一一个订阅者会执行生成，避免重复扣费与重复写版本。
     */
    public boolean claim(Long taskId) {
        int rows = taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .eq(GenerationTask::getStatus, GenerationTask.STATUS_QUEUED)
                .set(GenerationTask::getStatus, GenerationTask.STATUS_RUNNING)
                .set(GenerationTask::getStartedAt, LocalDateTime.now()));
        return rows > 0;
    }

    public void updateProgress(Long taskId, int progress) {
        taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .set(GenerationTask::getProgress, Math.clamp(progress, 0, 100)));
    }

    public void recordAcceptance(Long taskId, com.onetoall.generation.runtime.AcceptanceReport report) {
        taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .eq(GenerationTask::getStatus, GenerationTask.STATUS_RUNNING)
                .set(GenerationTask::getAcceptanceReport, objectMapper.writeValueAsString(report)));
    }

    public void markSucceeded(Long taskId, int promptTokens, int completionTokens) {
        finish(taskId, GenerationTask.STATUS_SUCCEEDED, promptTokens, completionTokens, "", 100);
    }

    /**
     * 记录这次执行实际用的模型、工具步数与修复轮数；在终态之前写，失败任务也能看到消耗。
     */
    public void recordExecution(Long taskId, String model, int agentSteps, int repairRounds) {
        var update = Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .set(GenerationTask::getAgentSteps, Math.max(0, agentSteps))
                .set(GenerationTask::getRepairRounds, Math.max(0, repairRounds));
        if (StringUtils.hasText(model)) {
            update.set(GenerationTask::getModel, model);
        }
        taskMapper.update(null, update);
    }

    public void markFailed(Long taskId, String message, int promptTokens, int completionTokens) {
        String stored = message == null ? "生成失败" : message;
        if (stored.length() > 1000) {
            stored = stored.substring(0, 1000);
        }
        finish(taskId, GenerationTask.STATUS_FAILED, promptTokens, completionTokens, stored, null);
    }

    public void markCanceled(Long taskId, int promptTokens, int completionTokens) {
        finish(taskId, GenerationTask.STATUS_CANCELED, promptTokens, completionTokens,
                "任务已取消", null);
    }

    /** 三个终态共用的条件更新：同一状态只写一次，进度只在该状态需要时更新。 */
    private void finish(Long taskId, String status, int promptTokens, int completionTokens,
                        String errorMessage, Integer progress) {
        var update = Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .ne(GenerationTask::getStatus, status)
                .set(GenerationTask::getStatus, status)
                .set(GenerationTask::getPromptTokens, promptTokens)
                .set(GenerationTask::getCompletionTokens, completionTokens)
                .set(GenerationTask::getErrorMessage, errorMessage)
                .set(GenerationTask::getFinishedAt, LocalDateTime.now());
        if (progress != null) {
            update.set(GenerationTask::getProgress, progress);
        }
        recordFinished(taskId, taskMapper.update(null, update));
    }

    public boolean cancelIfQueued(Long taskId) {
        int rows = taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .eq(GenerationTask::getStatus, GenerationTask.STATUS_QUEUED)
                .set(GenerationTask::getStatus, GenerationTask.STATUS_CANCELED)
                .set(GenerationTask::getErrorMessage, "任务已取消")
                .set(GenerationTask::getFinishedAt, LocalDateTime.now()));
        recordFinished(taskId, rows);
        return rows > 0;
    }

    /** 只有真正产生状态变更的那一次才计数，扫描器与执行方重复收尾不会重复上报。 */
    private void recordFinished(Long taskId, int rows) {
        if (rows > 0) {
            metrics.taskFinished(taskMapper.selectById(taskId));
        }
    }

    /** 提交指标放在事务提交之后，回滚的任务不会被 Prometheus 记成已提交。 */
    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    /**
     * 排队中的任务直接取消并退还；正在运行的只写取消标记，由执行方在下一个检查点停下。
     */
    public TaskVO cancel(UserPrincipal principal, Long taskId) {
        requireOwned(principal, taskId);
        if (cancelIfQueued(taskId)) {
            finishCanceled(taskId);
            return TaskVO.from(requireOwned(principal, taskId));
        }
        GenerationTask latest = requireOwned(principal, taskId);
        if (latest.isFinished()) {
            throw new BusinessException(HttpStatus.CONFLICT, "CANNOT_CANCEL", "任务已经结束");
        }
        taskRuntime.requestCancel(taskId);
        return TaskVO.from(latest);
    }

    /**
     * 已取消的任务不走执行方，由取消接口自己结算与通知。
     */
    public void finishCanceled(Long taskId) {
        GenerationTask task = taskMapper.selectById(taskId);
        if (task == null) {
            return;
        }
        closeAndRefund(task, "CANCELED", "任务已取消");
    }

    /**
     * 消费者崩溃后留下的任务：状态还是运行中，但存活键已经过期。
     */
    public void failStale(Long taskId) {
        failUnfinished(taskId, "TASK_FAILED", "服务中断，任务已中止，请重新发起",
                GenerationTask.STATUS_RUNNING);
    }

    /** 消息重试次数用尽：任务还没结束，就地失败并全额退款。 */
    public void failDead(Long taskId) {
        failUnfinished(taskId, "TASK_FAILED", "任务多次处理失败，已停止重试",
                GenerationTask.STATUS_QUEUED, GenerationTask.STATUS_RUNNING);
    }

    /** 排队过久仍没有消费者处理：多半是队列长期不可用，失败比无限期挂在排队里好。 */
    public void failQueuedTimeout(Long taskId) {
        failUnfinished(taskId, "TASK_FAILED", "任务排队超时，请重新发起",
                GenerationTask.STATUS_QUEUED);
    }

    /** 执行中抛出未预料异常：与其它失败一样走条件更新、退款和事件收尾。 */
    public void failRunning(Long taskId, String code, String message) {
        failUnfinished(taskId, code, message, GenerationTask.STATUS_RUNNING);
    }

    /**
     * 条件更新成失败：扫描或重试判定期间任务可能刚好结束，不能把成功改成失败。
     * 只有真正改成失败的那一次才退款、恢复应用状态、补发事件。
     */
    private void failUnfinished(Long taskId, String code, String message, String... statuses) {
        int rows = taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .in(GenerationTask::getStatus, (Object[]) statuses)
                .set(GenerationTask::getStatus, GenerationTask.STATUS_FAILED)
                .set(GenerationTask::getErrorMessage, message)
                .set(GenerationTask::getFinishedAt, LocalDateTime.now()));
        if (rows == 0) {
            return;
        }
        GenerationTask latest = taskMapper.selectById(taskId);
        if (latest == null) {
            return;
        }
        metrics.taskFinished(latest);
        closeAndRefund(latest, code, message);
    }

    /** 任务进入终态后的统一收尾：退还预扣、恢复应用状态、补事件、清运行时标记。 */
    private void closeAndRefund(GenerationTask task, String code, String message) {
        quotaService.refund(task);
        taskSupport.restoreAppStatus(task.getAppId());
        eventStore.append(task.getId(), "error",
                SseGenerationSink.errorData(code, message));
        taskRuntime.clearAlive(task.getId());
        taskRuntime.clearCancel(task.getId());
    }

    public PageResult<TaskVO> page(UserPrincipal principal, Long appId, Long cursor, int size) {
        appService.requireOwned(principal, appId);
        int limit = CursorPage.clamp(size);
        LambdaQueryWrapper<GenerationTask> query = Wrappers.lambdaQuery(GenerationTask.class)
                .eq(GenerationTask::getAppId, appId)
                .orderByDesc(GenerationTask::getId)
                .last("limit " + (limit + 1));
        if (cursor != null) {
            query.lt(GenerationTask::getId, cursor);
        }
        return CursorPage.of(taskMapper.selectList(query), size,
                GenerationTask::getId, TaskVO::from);
    }

    public GenerationTask activeTask(Long appId) {
        return taskMapper.selectOne(Wrappers.<GenerationTask>lambdaQuery()
                .eq(GenerationTask::getAppId, appId)
                .in(GenerationTask::getStatus,
                        GenerationTask.STATUS_QUEUED, GenerationTask.STATUS_RUNNING)
                .orderByDesc(GenerationTask::getId)
                .last("limit 1"));
    }

    /** 扫描器用：早于阈值仍在排队或运行的任务。 */
    public List<GenerationTask> tasksInStatusBefore(String status, LocalDateTime before, int limit) {
        return taskMapper.selectList(Wrappers.<GenerationTask>lambdaQuery()
                .eq(GenerationTask::getStatus, status)
                .lt(GenerationTask::getCreatedAt, before)
                .orderByAsc(GenerationTask::getId)
                .last("limit " + Math.max(1, limit)));
    }

    /**
     * 扫描器用：已经结束但配额还没结算的任务（进程在收尾时中断）。
     * 只回看最近一天：正常结算在秒级完成，限定时间窗后走 created_at 索引，不随历史任务变慢。
     */
    public List<GenerationTask> unsettledTasks(LocalDateTime finishedBefore,
                                               LocalDateTime createdAfter, int limit) {
        return taskMapper.selectList(Wrappers.<GenerationTask>lambdaQuery()
                .in(GenerationTask::getStatus, GenerationTask.STATUS_SUCCEEDED,
                        GenerationTask.STATUS_FAILED, GenerationTask.STATUS_CANCELED)
                .eq(GenerationTask::getQuotaSettled, 0)
                .gt(GenerationTask::getReservedPoints, 0)
                .gt(GenerationTask::getCreatedAt, createdAfter)
                .lt(GenerationTask::getFinishedAt, finishedBefore)
                .orderByAsc(GenerationTask::getId)
                .last("limit " + Math.max(1, limit)));
    }

    public List<GenerationTask> runningTasksBefore(LocalDateTime startedBefore, int limit) {
        return taskMapper.selectList(Wrappers.<GenerationTask>lambdaQuery()
                .eq(GenerationTask::getStatus, GenerationTask.STATUS_RUNNING)
                .lt(GenerationTask::getStartedAt, startedBefore)
                .orderByAsc(GenerationTask::getId)
                .last("limit " + Math.max(1, limit)));
    }

    public TaskVO get(UserPrincipal principal, Long taskId) {
        return TaskVO.from(requireOwned(principal, taskId));
    }

    public GenerationTask findById(Long taskId) {
        return taskMapper.selectById(taskId);
    }

    /** 最近一次点选修改的选择上下文，用于用户说“没改好”时把上下文带进下一轮。 */
    public TaskPayload lastEditSelection(Long appId, Long beforeTaskId) {
        GenerationTask task = taskMapper.selectOne(Wrappers.<GenerationTask>lambdaQuery()
                .select(GenerationTask::getPayload)
                .eq(GenerationTask::getAppId, appId)
                .eq(GenerationTask::getType, "edit")
                .lt(beforeTaskId != null, GenerationTask::getId, beforeTaskId)
                .orderByDesc(GenerationTask::getId)
                .last("limit 1"));
        if (task == null) {
            return null;
        }
        try {
            return TaskPayload.parse(task.getPayload(), objectMapper);
        } catch (RuntimeException ex) {
            return null;
        }
    }

}
