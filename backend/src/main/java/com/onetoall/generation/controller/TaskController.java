package com.onetoall.generation.controller;

import com.onetoall.common.api.ApiResponse;
import com.onetoall.common.api.PageResult;
import com.onetoall.common.exception.ClientGoneException;
import com.onetoall.common.security.SecurityUtils;
import com.onetoall.generation.dto.TaskCreateRequest;
import com.onetoall.generation.dto.TaskVO;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.service.TaskService;
import com.onetoall.generation.sse.SseGenerationSink;
import com.onetoall.generation.sse.SseWriter;
import com.onetoall.generation.sse.TaskEvent;
import com.onetoall.generation.sse.TaskEventStore;
import com.onetoall.ratelimit.RateLimit;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

@Slf4j
@RestController
@RequiredArgsConstructor
public class TaskController {

    private static final long FOLLOW_TIMEOUT_MILLIS = 30 * 60 * 1000L;

    private final TaskService taskService;
    private final TaskEventStore eventStore;
    private final ObjectMapper objectMapper;

    @RateLimit("task")
    @PostMapping("/api/apps/{appId}/tasks")
    public ResponseEntity<ApiResponse<TaskVO>> create(
            @PathVariable Long appId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody TaskCreateRequest request) {
        TaskVO task = taskService.create(SecurityUtils.current(), appId, request, idempotencyKey);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(task));
    }

    @GetMapping("/api/tasks/{taskId}")
    public ApiResponse<TaskVO> get(@PathVariable Long taskId) {
        return ApiResponse.ok(taskService.get(SecurityUtils.current(), taskId));
    }

    @PostMapping("/api/tasks/{taskId}/cancel")
    public ApiResponse<TaskVO> cancel(@PathVariable Long taskId) {
        return ApiResponse.ok(taskService.cancel(SecurityUtils.current(), taskId));
    }

    @GetMapping("/api/apps/{appId}/tasks")
    public ApiResponse<PageResult<TaskVO>> list(@PathVariable Long appId,
                                                @RequestParam(required = false) Long cursor,
                                                @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(taskService.page(SecurityUtils.current(), appId, cursor, size));
    }

    /** 重新打开页面时用它找回还没结束的任务，再订阅事件把进度接上。 */
    @GetMapping("/api/apps/{appId}/tasks/active")
    public ApiResponse<TaskVO> active(@PathVariable Long appId) {
        GenerationTask task = taskService.activeTask(appId);
        if (task != null && !SecurityUtils.current().canAccess(task.getUserId())) {
            task = null;
        }
        return ApiResponse.ok(task == null ? null : TaskVO.from(task));
    }

    /**
     * 只负责回放并跟随事件日志：任务由后台消费者执行，订阅请求断开不影响任务。
     * 带 Last-Event-ID 重连时从该序号之后继续，不重复不丢。
     */
    @GetMapping(value = "/api/tasks/{taskId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public void events(@PathVariable Long taskId,
                       @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
                       HttpServletResponse response) throws IOException {
        GenerationTask task = taskService.requireOwned(SecurityUtils.current(), taskId);
        int lastSeq = parseSeq(lastEventId);
        try (SseWriter writer = new SseWriter(response)) {
            if (task.isFinished()) {
                replay(task, writer);
                return;
            }
            follow(taskId, lastSeq, writer);
        } catch (ClientGoneException ignored) {
            log.debug("sse client disconnected, taskId={}", taskId);
        }
    }

    private void replay(GenerationTask task, SseWriter writer) {
        Drained drained = drain(task.getId(), 0, writer);
        if (!drained.terminal()) {
            sendTerminal(task, drained.cursor(), writer);
        }
    }

    private void follow(Long taskId, int lastSeq, SseWriter writer) {
        int cursor = lastSeq;
        long lastRowCheck = 0;
        long deadline = System.currentTimeMillis() + FOLLOW_TIMEOUT_MILLIS;
        while (!writer.isClosed() && System.currentTimeMillis() < deadline) {
            Drained drained = drain(taskId, cursor, writer);
            boolean progressed = drained.cursor() != cursor;
            cursor = drained.cursor();
            if (drained.terminal()) {
                return;
            }
            // 事件还在流动时不必查任务表；补终态兜底每 5 秒查一次即可
            if (!progressed && System.currentTimeMillis() - lastRowCheck > 5_000) {
                lastRowCheck = System.currentTimeMillis();
                GenerationTask latest = taskService.findById(taskId);
                if (latest == null || latest.isFinished()) {
                    drained = drain(taskId, cursor, writer);
                    if (!drained.terminal()) {
                        sendTerminal(latest, drained.cursor(), writer);
                    }
                    return;
                }
            }
            try {
                Thread.sleep(500);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private Drained drain(Long taskId, int cursor, SseWriter writer) {
        boolean terminal = false;
        for (TaskEvent event : eventStore.after(taskId, cursor)) {
            writer.send(event);
            cursor = event.seq();
            if ("done".equals(event.type()) || "error".equals(event.type())) {
                terminal = true;
            }
        }
        return new Drained(cursor, terminal);
    }

    private void sendTerminal(GenerationTask task, int lastSeq, SseWriter writer) {
        // 服务中断导致没有终态事件时补一条，避免客户端无限重连
        String message = task == null || task.getErrorMessage() == null || task.getErrorMessage().isBlank()
                ? "任务已结束，没有新版本" : task.getErrorMessage();
        String code = task != null && GenerationTask.STATUS_CANCELED.equals(task.getStatus())
                ? "CANCELED" : "TASK_FAILED";
        String json = objectMapper.writeValueAsString(SseGenerationSink.errorData(code, message));
        writer.send(new TaskEvent(lastSeq + 1, "error", json));
    }

    private record Drained(int cursor, boolean terminal) {
    }

    private static int parseSeq(String lastEventId) {
        if (lastEventId == null || lastEventId.isBlank()) {
            return 0;
        }
        try {
            return Integer.parseInt(lastEventId.trim());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
