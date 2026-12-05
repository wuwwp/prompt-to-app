package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.agent.EditAgent;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.queue.TaskRuntime;
import com.onetoall.generation.runtime.RuntimeChecker;
import com.onetoall.generation.runtime.RuntimeReport;
import com.onetoall.generation.sse.GenerationSink;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 编辑任务：模型在工具循环里读文件、改文件；平台负责沙箱、预算、健康检查与版本。
 * 平台不判断“改得对不对”，只判断有没有把应用改坏。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EditService {

    private final AppMapper appMapper;
    private final TaskSupport taskSupport;
    private final TaskService taskService;
    private final VersionService versionService;
    private final ChatService chatService;
    private final EditAgent editAgent;
    private final StaticChecker staticChecker;
    private final RuntimeChecker runtimeChecker;
    private final PreviewTokenService previewTokenService;
    private final TaskRuntime taskRuntime;
    private final ObjectMapper objectMapper;

    public void run(GenerationTask task, GenerationSink sink) {
        Long taskId = task.getId();
        Long appId = task.getAppId();
        boolean succeeded = false;
        Map<String, Object> doneData = null;
        int promptTokens = 0;
        int completionTokens = 0;
        try {
            App app = appMapper.selectById(appId);
            if (app == null) {
                throw new GenerationException("APP_NOT_FOUND", "应用已删除");
            }
            appMapper.update(null, Wrappers.<App>update()
                    .eq("id", appId)
                    .set("status", App.STATUS_GENERATING));
            taskService.updateProgress(taskId, 10);

            TaskPayload payload = TaskPayload.parse(task.getPayload(), objectMapper);
            if (payload.selector() == null || payload.selector().isBlank()) {
                throw new GenerationException("EMPTY_TARGET", "请先选中要修改的元素");
            }
            Map<String, String> files = taskSupport.files(appId);
            if (files.isEmpty()) {
                throw new GenerationException("NO_FILES", "这个应用还没有可修改的内容");
            }
            String instruction = chatService.requirementOf(taskId);
            if (instruction == null || instruction.isBlank()) {
                throw new GenerationException("EMPTY_INSTRUCTION", "缺少修改要求");
            }
            List<String> history = chatService.recentInstructions(appId, taskId, 3);

            EditAgent.Result result = editAgent.run(new EditAgent.Request(
                    instruction, payload.selector(), payload.tag(), payload.text(),
                    payload.pagePath(), files, history,
                    () -> taskRuntime.isCancelRequested(taskId)),
                    this::staticCheck,
                    step -> taskService.updateProgress(taskId,
                            20 + Math.min(60, step * 6)));
            promptTokens = result.promptTokens();
            completionTokens = result.completionTokens();

            if ("canceled".equals(result.stopReason())) {
                cancel(task, sink, promptTokens, completionTokens);
                return;
            }
            if ("check_failed".equals(result.stopReason())) {
                sink.check(false, result.errors());
                throw new GenerationException("CHECK_FAILED",
                        String.join("；", result.errors()));
            }
            if (!"finish".equals(result.stopReason())) {
                throw new GenerationException("EDIT_NOT_FINISHED",
                        "这次修改没有完成，可以换个说法再试");
            }
            if (result.changedFiles().isEmpty()) {
                throw new GenerationException("NO_CHANGES", "这次没有修改任何文件");
            }
            sink.check(true, List.of());

            RuntimeReport runtime = runtimeChecker.check(result.files());
            sink.runtime(runtime);
            if (runtime.failed()) {
                throw new GenerationException("RUNTIME_CHECK_FAILED",
                        "页面运行检查未通过：" + String.join("；", runtime.errors()));
            }
            taskService.updateProgress(taskId, 90);

            for (String path : result.changedFiles()) {
                sink.file(path, result.files().get(path).getBytes(StandardCharsets.UTF_8).length);
            }
            // 运行检查期间可能收到取消请求，保存前再确认一次
            if (taskRuntime.isCancelRequested(taskId)) {
                cancel(task, sink, promptTokens, completionTokens);
                return;
            }
            AppVersion version = versionService.save(appId, task.getUserId(), taskId,
                    result.files(), VersionService.SOURCE_EDIT);
            succeeded = true;
            taskSupport.addAssistant(appId, task.getUserId(),
                    summary(result, version), taskId);
            chatService.attachVersion(taskId, version.getVersionNo());

            doneData = new LinkedHashMap<>();
            doneData.put("taskId", taskId);
            doneData.put("versionId", version.getId());
            doneData.put("versionNo", version.getVersionNo());
            doneData.put("previewUrl", previewTokenService.latestUrl(appId));
            doneData.put("fileCount", result.files().size());
            doneData.put("changedFiles", result.changedFiles());
            doneData.put("promptTokens", promptTokens);
            doneData.put("completionTokens", completionTokens);
            sink.done(doneData);
            taskService.markSucceeded(taskId, promptTokens, completionTokens);
        } catch (GenerationException ex) {
            fail(task, sink, ex.getCode(), ex.getMessage(), ex, promptTokens, completionTokens);
        } catch (Exception ex) {
            if (succeeded) {
                log.error("post-save step failed, taskId={}", taskId, ex);
                taskService.markSucceeded(taskId, promptTokens, completionTokens);
                return;
            }
            fail(task, sink, "INTERNAL_ERROR", "修改失败，请稍后重试", ex,
                    promptTokens, completionTokens);
        }
    }

    private void cancel(GenerationTask task, GenerationSink sink, int promptTokens,
                        int completionTokens) {
        log.info("edit canceled, taskId={}", task.getId());
        taskSupport.restoreAppStatus(task.getAppId());
        sink.error("CANCELED", "任务已取消");
        taskService.markCanceled(task.getId(), promptTokens, completionTokens);
    }

    private List<String> staticCheck(Map<String, String> files) {
        List<String> errors = new ArrayList<>();
        for (Map.Entry<String, String> entry : files.entrySet()) {
            errors.addAll(staticChecker.checkFileForEdit(entry.getKey(), entry.getValue()));
        }
        errors.addAll(staticChecker.checkProduct(files));
        return errors;
    }

    private String summary(EditAgent.Result result, AppVersion version) {
        return "已修改 " + String.join("、", result.changedFiles())
                + "，版本 v" + version.getVersionNo() + "。";
    }

    private void fail(GenerationTask task, GenerationSink sink, String code, String message,
                      Exception cause, int promptTokens, int completionTokens) {
        Long taskId = task.getId();
        Long appId = task.getAppId();
        if (cause instanceof GenerationException) {
            log.warn("edit failed, taskId={}, code={}, message={}", taskId, code, message);
        } else {
            log.error("edit crashed, taskId={}", taskId, cause);
        }
        taskSupport.addAssistant(appId, task.getUserId(), message, taskId);
        taskSupport.restoreAppStatus(appId);
        sink.error(code, message);
        taskService.markFailed(taskId, message, promptTokens, completionTokens);
    }
}
