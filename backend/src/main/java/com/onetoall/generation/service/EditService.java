package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.common.exception.TaskCanceledException;
import com.onetoall.generation.agent.EditAgent;
import com.onetoall.generation.ai.EditPrompts;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.queue.TaskRuntime;
import com.onetoall.generation.runtime.RuntimeChecker;
import com.onetoall.generation.runtime.RuntimeReport;
import com.onetoall.generation.sse.GenerationSink;
import com.onetoall.generation.vue.VueArtifactPipeline;
import com.onetoall.generation.vue.VueFiles;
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
 * Vue 应用只让模型改 source/ 下的源码，改完重新构建 dist；构建失败就带着错误继续修。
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
    private final VueArtifactPipeline vuePipeline;
    private final PreviewTokenService previewTokenService;
    private final TaskRuntime taskRuntime;
    private final ObjectMapper objectMapper;
    private final AcceptanceService acceptance;

    public void run(GenerationTask task, GenerationSink sink) {
        Long taskId = task.getId();
        Long appId = task.getAppId();
        boolean succeeded = false;
        Map<String, Object> doneData = null;
        int promptTokens = 0;
        int completionTokens = 0;
        int agentSteps = 0;
        int repairRounds = 0;
        String model = "";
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
            boolean vue = App.GEN_TYPE_VUE.equals(app.getGenType());
            Map<String, String> allFiles = vue
                    ? taskSupport.filesUnder(appId, VueFiles.SOURCE_PREFIX)
                    : taskSupport.files(appId);
            if (allFiles.isEmpty()) {
                throw new GenerationException("NO_FILES", "这个应用还没有可修改的内容");
            }
            Map<String, String> files = vue ? editableVueSources(allFiles) : allFiles;

            String instruction = chatService.requirementOf(taskId);
            if (instruction == null || instruction.isBlank()) {
                throw new GenerationException("EMPTY_INSTRUCTION", "缺少修改要求");
            }
            List<String> history = chatService.recentInstructions(appId, taskId, 3);
            // Vue 只接受 src/ 下的改动，检查也得按同一范围：否则模型顺手写的 index.html
            // （Vite 模板里本来就引用 /src/main.ts）会被静态检查判成"绝对路径"，白白失败一次。
            Map<String, String> editBase = files;

            EditAgent.Result result = editAgent.run(new EditAgent.Request(
                    instruction, payload.selector(), payload.tag(), payload.text(),
                    payload.pagePath(), files, history,
                    () -> taskRuntime.isCancelRequested(taskId)),
                    vue ? EditPrompts.VUE_SYSTEM : EditPrompts.SYSTEM,
                    vue ? candidate -> checkVueCandidate(candidate, editBase, vuePipeline)
                            : this::staticCheck,
                    step -> taskService.updateProgress(taskId,
                            20 + Math.min(50, step * 5)));
            promptTokens += result.promptTokens();
            completionTokens += result.completionTokens();
            agentSteps += result.steps();
            if (result.model() != null && !result.model().isBlank()) {
                model = result.model();
            }
            files = onlySrc(result.files(), files);

            if ("canceled".equals(result.stopReason())) {
                cancel(task, sink, promptTokens, completionTokens, agentSteps, repairRounds, model);
                return;
            }
            if ("check_failed".equals(result.stopReason())) {
                sink.check(false, result.errors());
                throw new GenerationException("CHECK_FAILED",
                        String.join("；", result.errors()));
            }
            if (!"finish".equals(result.stopReason())) {
                throw new GenerationException("EDIT_NOT_FINISHED",
                        "这次修改没有完成：" + EditAgent.failureText(result));
            }
            if (result.changedFiles().isEmpty()) {
                throw new GenerationException("NO_CHANGES", "这次没有修改任何文件");
            }
            sink.check(true, List.of());

            Map<String, String> finalFiles;
            if (vue) {
                VueBuildOutcome outcome = buildVue(taskId, instruction, files, sink);
                finalFiles = outcome.files();
                agentSteps += outcome.steps();
                repairRounds += outcome.rounds();
                promptTokens += outcome.promptTokens();
                completionTokens += outcome.completionTokens();
                if (outcome.model() != null && !outcome.model().isBlank()) {
                    model = outcome.model();
                }
            } else {
                finalFiles = files;
                RuntimeReport runtime = runtimeChecker.check(finalFiles, List.of());
                sink.runtime(runtime);
                if (runtime.failed()) {
                    throw new GenerationException("RUNTIME_CHECK_FAILED",
                            "页面运行检查未通过：" + String.join("；", runtime.errors()));
                }
            }
            var verified = acceptance.verify(task, instruction, finalFiles, repairRounds, sink);
            finalFiles = verified.files();
            agentSteps += verified.steps();
            repairRounds += verified.rounds();
            promptTokens += verified.promptTokens();
            completionTokens += verified.completionTokens();
            if (verified.model() != null && !verified.model().isBlank()) {
                model = verified.model();
            }
            taskService.updateProgress(taskId, 90);

            for (String path : changedPaths(vue, result.changedFiles())) {
                String content = finalFiles.get(path);
                if (content != null) {
                    sink.file(path, content.getBytes(StandardCharsets.UTF_8).length);
                }
            }
            if (taskRuntime.isCancelRequested(taskId)) {
                cancel(task, sink, promptTokens, completionTokens, agentSteps, repairRounds, model);
                return;
            }
            AppVersion version = versionService.save(appId, task.getUserId(), taskId,
                    finalFiles, VersionService.SOURCE_EDIT);
            succeeded = true;
            taskSupport.addAssistant(appId, task.getUserId(),
                    "预览 v" + version.getVersionNo() + " 已就绪。" + verified.report().summary() + "。", taskId);
            chatService.attachVersion(taskId, version.getVersionNo());

            taskService.recordExecution(taskId, model, agentSteps, repairRounds);
            doneData = new LinkedHashMap<>();
            doneData.put("taskId", taskId);
            doneData.put("versionId", version.getId());
            doneData.put("versionNo", version.getVersionNo());
            doneData.put("previewUrl", previewTokenService.latestUrl(appId));
            doneData.put("fileCount", finalFiles.size());
            doneData.put("changedFiles", changedPaths(vue, result.changedFiles()));
            doneData.put("promptTokens", promptTokens);
            doneData.put("completionTokens", completionTokens);
            sink.done(doneData);
            taskService.markSucceeded(taskId, promptTokens, completionTokens);
        } catch (TaskCanceledException ex) {
            cancel(task, sink, promptTokens, completionTokens, agentSteps, repairRounds, model);
        } catch (GenerationException ex) {
            fail(task, sink, ex.getCode(), ex.getMessage(), ex, promptTokens, completionTokens,
                    agentSteps, repairRounds, model);
        } catch (Exception ex) {
            if (succeeded) {
                log.error("post-save step failed, taskId={}", taskId, ex);
                taskService.markSucceeded(taskId, promptTokens, completionTokens);
                return;
            }
            fail(task, sink, "INTERNAL_ERROR", "修改失败，请稍后重试", ex,
                    promptTokens, completionTokens, agentSteps, repairRounds, model);
        }
    }

    private record VueBuildOutcome(Map<String, String> files, int steps, int rounds,
                                   int promptTokens, int completionTokens, String model) {
    }

    private VueBuildOutcome buildVue(Long taskId, String instruction, Map<String, String> sources,
                                     GenerationSink sink) {
        VueArtifactPipeline.Result result = vuePipeline.run(new VueArtifactPipeline.Request(
                instruction, sources, sink,
                () -> taskRuntime.isCancelRequested(taskId),
                step -> taskService.updateProgress(taskId, 70 + Math.min(10, step))));
        return new VueBuildOutcome(result.files(), result.steps(), result.rounds(),
                result.promptTokens(), result.completionTokens(), result.model());
    }

    private void cancel(GenerationTask task, GenerationSink sink, int promptTokens,
                        int completionTokens, int agentSteps, int repairRounds, String model) {
        log.info("edit canceled, taskId={}", task.getId());
        taskSupport.restoreAppStatus(task.getAppId());
        sink.error("CANCELED", "任务已取消");
        taskService.recordExecution(task.getId(), model, agentSteps, repairRounds);
        taskService.markCanceled(task.getId(), promptTokens, completionTokens);
    }

    private List<String> staticCheck(Map<String, String> files) {
        return staticChecker.checkAll(files);
    }

    /** 只把 source/src 下、可编辑的源码交给模型；模板固定文件由平台维护。 */
    private static Map<String, String> editableVueSources(Map<String, String> files) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : VueFiles.editableSources(files).entrySet()) {
            if (!VueFiles.FIXED_FILES.contains(entry.getKey())) {
                sources.put(entry.getKey(), entry.getValue());
            }
        }
        return sources;
    }

    /** 工具循环只能写 src/ 下的源码；意外写入其它路径时回到原文件树。 */
    private static Map<String, String> onlySrc(Map<String, String> result,
                                               Map<String, String> original) {
        Map<String, String> sources = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : result.entrySet()) {
            if (entry.getKey().startsWith(VueFiles.SRC_PREFIX)) {
                sources.put(entry.getKey(), entry.getValue());
            }
        }
        return sources.isEmpty() ? original : sources;
    }

    /**
     * Vue 修改的静态检查只按 src/ 范围判定，并复用 Vue 产物管线那套规则
     * （安全项 + 路由契约，不含"必须有 index.html"这类整包约束）。
     * 模型偶尔会顺手重写 index.html（Vite 模板里本来就引用 /src/main.ts），
     * 那个文件既不会被保存、又会被"禁止绝对路径"规则判错，先滤掉才不会误杀。
     */
    static List<String> checkVueCandidate(Map<String, String> candidate,
                                          Map<String, String> base,
                                          VueArtifactPipeline pipeline) {
        return pipeline.checkSources(onlySrc(candidate, base));
    }

    private static List<String> changedPaths(boolean vue, List<String> changed) {
        if (!vue) {
            return changed;
        }
        List<String> paths = new ArrayList<>();
        for (String path : changed) {
            if (path.startsWith(VueFiles.SRC_PREFIX)) {
                paths.add(VueFiles.SOURCE_PREFIX + path);
            }
        }
        return paths;
    }

    private void fail(GenerationTask task, GenerationSink sink, String code, String message,
                      Exception cause, int promptTokens, int completionTokens, int agentSteps,
                      int repairRounds, String model) {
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
        taskService.recordExecution(taskId, model, agentSteps, repairRounds);
        taskService.markFailed(taskId, message, promptTokens, completionTokens);
    }
}
