package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.app.service.AppService;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.dto.TaskCreateRequest;
import com.onetoall.generation.dto.TaskVO;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.GenerationTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class TaskService {

    private final GenerationTaskMapper taskMapper;
    private final AppMapper appMapper;
    private final AppService appService;
    private final ChatService chatService;
    private final ModelGateway modelGateway;

    @Transactional
    public TaskVO create(UserPrincipal principal, Long appId, TaskCreateRequest request,
                         String idempotencyKey) {
        App app = appService.requireOwned(principal, appId);
        // 锁住应用行，串行化“检查进行中任务 + 插入任务”，避免并发创建两个任务
        App locked = appMapper.selectOne(Wrappers.<App>lambdaQuery()
                .eq(App::getId, appId)
                .last("for update"));
        if (locked == null) {
            throw BusinessException.notFound("应用不存在");
        }
        String type = StringUtils.hasText(request.type()) ? request.type() : "generate";
        if (!"generate".equals(type)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_TASK",
                    "当前阶段只支持生成任务");
        }
        if (StringUtils.hasText(idempotencyKey)) {
            if (idempotencyKey.length() > 64) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY",
                        "幂等键最长 64 个字符");
            }
            GenerationTask existing = taskMapper.selectOne(Wrappers.<GenerationTask>lambdaQuery()
                    .eq(GenerationTask::getIdempotencyKey, idempotencyKey)
                    .last("limit 1"));
            if (existing != null) {
                assertSameScope(existing, principal, appId);
                return TaskVO.from(existing);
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

        String instruction = StringUtils.hasText(request.instruction())
                ? request.instruction().trim()
                : app.getInitPrompt();
        if (!StringUtils.hasText(instruction)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_INSTRUCTION", "请先描述需求");
        }

        GenerationTask task = new GenerationTask();
        task.setAppId(appId);
        task.setUserId(principal.id());
        task.setType("generate");
        task.setStatus(GenerationTask.STATUS_QUEUED);
        task.setProgress(0);
        task.setModel(modelGateway.modelName());
        task.setPromptTokens(0);
        task.setCompletionTokens(0);
        task.setCost(BigDecimal.ZERO);
        task.setErrorMessage("");
        task.setIdempotencyKey(StringUtils.hasText(idempotencyKey) ? idempotencyKey : null);
        try {
            taskMapper.insert(task);
        } catch (DuplicateKeyException ex) {
            GenerationTask existing = taskMapper.selectOne(Wrappers.<GenerationTask>lambdaQuery()
                    .eq(GenerationTask::getIdempotencyKey, idempotencyKey)
                    .last("limit 1"));
            if (existing == null) {
                throw ex;
            }
            assertSameScope(existing, principal, appId);
            return TaskVO.from(existing);
        }

        chatService.add(appId, principal.id(), ChatMessage.ROLE_USER, instruction, task.getId());
        GenerationTask saved = taskMapper.selectById(task.getId());
        return TaskVO.from(saved == null ? task : saved);
    }

    public GenerationTask requireOwned(UserPrincipal principal, Long taskId) {
        GenerationTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw BusinessException.notFound("任务不存在");
        }
        if (!principal.isAdmin() && !task.getUserId().equals(principal.id())) {
            throw BusinessException.notFound("任务不存在");
        }
        return task;
    }

    /**
     * 只有把 queued 改成 running 的唯一一个订阅者会执行生成，避免重复扣费与重复写版本。
     */
    private static void assertSameScope(GenerationTask task, UserPrincipal principal, Long appId) {
        if (!task.getUserId().equals(principal.id()) || !task.getAppId().equals(appId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "幂等键已被其它请求使用");
        }
    }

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

    public void markSucceeded(Long taskId, int promptTokens, int completionTokens) {
        taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .set(GenerationTask::getStatus, GenerationTask.STATUS_SUCCEEDED)
                .set(GenerationTask::getProgress, 100)
                .set(GenerationTask::getPromptTokens, promptTokens)
                .set(GenerationTask::getCompletionTokens, completionTokens)
                .set(GenerationTask::getErrorMessage, "")
                .set(GenerationTask::getFinishedAt, LocalDateTime.now()));
    }

    public void markFailed(Long taskId, String message) {
        String stored = message == null ? "生成失败" : message;
        if (stored.length() > 1000) {
            stored = stored.substring(0, 1000);
        }
        taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .set(GenerationTask::getStatus, GenerationTask.STATUS_FAILED)
                .set(GenerationTask::getErrorMessage, stored)
                .set(GenerationTask::getFinishedAt, LocalDateTime.now()));
    }

    public boolean cancelIfQueued(Long taskId) {
        int rows = taskMapper.update(null, Wrappers.<GenerationTask>lambdaUpdate()
                .eq(GenerationTask::getId, taskId)
                .eq(GenerationTask::getStatus, GenerationTask.STATUS_QUEUED)
                .set(GenerationTask::getStatus, GenerationTask.STATUS_CANCELED)
                .set(GenerationTask::getFinishedAt, LocalDateTime.now()));
        return rows > 0;
    }

    public TaskVO get(UserPrincipal principal, Long taskId) {
        return TaskVO.from(requireOwned(principal, taskId));
    }

    public GenerationTask findById(Long taskId) {
        return taskMapper.selectById(taskId);
    }
}
