package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.service.AppService;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.dto.TaskCreateRequest;
import com.onetoall.generation.dto.TaskVO;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.ChatMessage;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.mapper.GenerationTaskMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class TaskService {

    private final GenerationTaskMapper taskMapper;
    private final AppService appService;
    private final ChatService chatService;
    private final ModelGateway modelGateway;
    private final ObjectMapper objectMapper;
    private final VersionService versionService;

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
        String payload = "";
        if (edit) {
            if (!StringUtils.hasText(request.oid())) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_TARGET",
                        "请先选中要修改的元素");
            }
            payload = objectMapper.writeValueAsString(Map.of("oid", request.oid().trim()));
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
                : edit || request.retryMessageId() != null ? "" : app.getInitPrompt();
        if (!StringUtils.hasText(instruction)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "EMPTY_INSTRUCTION",
                    edit ? "请先描述要改什么" : "请先描述需求");
        }

        GenerationTask task = new GenerationTask();
        task.setAppId(appId);
        task.setUserId(principal.id());
        task.setType(type);
        task.setPayload(payload);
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
            TaskVO existing = findByKey(idempotencyKey, principal, appId);
            if (existing == null) {
                throw ex;
            }
            return existing;
        }

        chatService.add(appId, principal.id(), ChatMessage.ROLE_USER, instruction, task.getId());
        GenerationTask saved = taskMapper.selectById(task.getId());
        return TaskVO.from(saved == null ? task : saved);
    }

    /**
     * 重试 = 丢弃这条消息及其之后的对话，从它之前的那一版重新生成。
     * 返回生成链路用的 payload：基准版本号，0 表示从空白页面开始。
     */
    private String prepareRetry(Long appId, Long messageId, boolean edit) {
        if (edit) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "RETRY_NOT_SUPPORTED",
                    "点选修改不能重试，请重新选中元素");
        }
        ChatMessage target = chatService.find(appId, messageId);
        if (target == null || !ChatMessage.ROLE_USER.equals(target.getRole())
                || target.getVersionNo() == null) {
            throw BusinessException.notFound("这条消息不能重试");
        }
        AppVersion latest = versionService.latest(appId);
        if (latest == null || !latest.getVersionNo().equals(target.getVersionNo())) {
            throw new BusinessException(HttpStatus.CONFLICT, "RETRY_NOT_LATEST",
                    "只能重试最近一次生成");
        }
        AppVersion base = versionService.previousActive(appId, target.getVersionNo());
        int baseVersionNo = base == null ? 0 : base.getVersionNo();
        // 被重试的版本在生成成功后才作废、旧消息才删除；失败时保持原样
        return objectMapper.writeValueAsString(Map.of(
                "baseVersionNo", baseVersionNo,
                "abandonVersionNo", target.getVersionNo()));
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
