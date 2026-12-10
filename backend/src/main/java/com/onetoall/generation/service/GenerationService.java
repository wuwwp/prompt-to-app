package com.onetoall.generation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.app.entity.App;
import com.onetoall.app.mapper.AppMapper;
import com.onetoall.common.exception.GenerationException;
import com.onetoall.common.exception.TaskCanceledException;
import com.onetoall.config.AppProperties;
import com.onetoall.config.RuntimeCheckProperties;
import com.onetoall.generation.agent.EditAgent;
import com.onetoall.generation.ai.CodeGenTypeRouter;
import com.onetoall.generation.ai.GenerationPrompts;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.ai.ReasoningStage;
import com.onetoall.generation.check.StaticChecker;
import com.onetoall.generation.entity.AppVersion;
import com.onetoall.generation.entity.GenerationTask;
import com.onetoall.generation.preview.PreviewTokenService;
import com.onetoall.generation.protocol.CodeProtocol;
import com.onetoall.generation.protocol.FilePaths;
import com.onetoall.generation.protocol.GenerationPlan;
import com.onetoall.generation.protocol.TailwindInjector;
import com.onetoall.generation.queue.TaskRuntime;
import com.onetoall.generation.runtime.RuntimeChecker;
import com.onetoall.generation.runtime.RuntimeReport;
import com.onetoall.generation.sse.GenerationSink;
import com.onetoall.generation.vue.VueArtifactPipeline;
import com.onetoall.generation.vue.VueBuildService;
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
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 生成链路：规划（含产物模式）→ 逐文件生成 → 静态检查 → 构建（Vue）→ 运行检查。
 * 运行或构建失败后用工具循环修复，最多两轮；用户不可见模式差异。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GenerationService {

    private final AppMapper appMapper;
    private final TaskSupport taskSupport;
    private final TaskService taskService;
    private final VersionService versionService;
    private final ChatService chatService;
    private final ModelGateway modelGateway;
    private final CodeGenTypeRouter codeGenTypeRouter;
    private final CodeProtocol codeProtocol;
    private final StaticChecker staticChecker;
    private final TailwindInjector tailwindInjector;
    private final PreviewTokenService previewTokenService;
    private final RuntimeChecker runtimeChecker;
    private final VueBuildService vueBuildService;
    private final VueArtifactPipeline vuePipeline;
    private final EditAgent editAgent;
    private final TaskRuntime taskRuntime;
    private final AppProperties appProperties;
    private final RuntimeCheckProperties runtimeCheckProperties;
    private final ObjectMapper objectMapper;
    private final AcceptanceService acceptance;

    public void run(GenerationTask task, GenerationSink sink) {
        Long taskId = task.getId();
        Long appId = task.getAppId();
        Usage usage = new Usage();
        int agentSteps = 0;
        int repairRounds = 0;
        boolean succeeded = false;
        Map<String, Object> doneData = null;
        try {
            App app = appMapper.selectById(appId);
            if (app == null) {
                throw new GenerationException("APP_NOT_FOUND", "应用已删除");
            }
            appMapper.update(null, Wrappers.<App>update()
                    .eq("id", appId)
                    .set("status", App.STATUS_GENERATING));
            taskService.updateProgress(taskId, 5);

            Map<String, String> previous = previousFilesFor(task, app);
            String requirement = requirementOf(task, app, previous.isEmpty());

            // 已有应用沿用原模式；新建应用先用一次专门的短路由调用决定 static / vue
            boolean vueMode;
            if (previous.isEmpty()) {
                CodeGenTypeRouter.Route route = codeGenTypeRouter.route(requirement);
                usage.add(route.promptTokens(), route.completionTokens(), route.model());
                vueMode = App.GEN_TYPE_VUE.equals(route.mode());
            } else {
                vueMode = App.GEN_TYPE_VUE.equals(app.getGenType()) || VueFiles.isVue(previous);
            }
            String genType = vueMode ? App.GEN_TYPE_VUE : App.GEN_TYPE_STATIC;
            if (!genType.equals(app.getGenType())) {
                appMapper.update(null, Wrappers.<App>update()
                        .eq("id", appId)
                        .set("gen_type", genType));
            }

            Outcome outcome;
            if (vueMode) {
                // Vue 不再逐文件喂提示词：模型在工具循环里自己写工程，再统一类型检查与构建
                sink.plan(List.of(new GenerationPlan.FileSpec("应用工程", "页面与组件")));
                taskService.updateProgress(taskId, 10);
                outcome = generateVueProject(task, requirement, previous, sink, usage);
            } else {
                Set<String> existingPaths = previous.keySet();
                GenerationPlan plan = plan(requirement, existingPaths, sink, usage);
                plan = includeExisting(plan, previous);
                ensureNotCanceled(taskId);
                sink.plan(plan.files());
                taskService.updateProgress(taskId, 10);
                outcome = generateStatic(task, plan, requirement, previous, sink, usage);
            }
            Map<String, String> files = outcome.files();
            agentSteps += outcome.agentSteps();
            repairRounds += outcome.repairRounds();

            String userRequest = chatService.requirementOf(taskId);
            if (previous.isEmpty() && app.getInitPrompt() != null) {
                userRequest = app.getInitPrompt() + "\n" + (userRequest == null ? "" : userRequest);
            }
            var verified = acceptance.verify(task, userRequest == null ? requirement : userRequest,
                    files, repairRounds, sink);
            files = verified.files();
            agentSteps += verified.steps();
            repairRounds += verified.rounds();
            usage.add(verified.promptTokens(), verified.completionTokens(), verified.model());

            taskService.updateProgress(taskId, 90);
            // 检查可能跑了几十秒，保存前再看一眼用户是否已经取消
            ensureNotCanceled(taskId);

            AppVersion version = versionService.save(appId, task.getUserId(), taskId, files,
                    VersionService.SOURCE_GENERATE);
            succeeded = true;
            taskSupport.addAssistant(appId, task.getUserId(),
                    "预览 v" + version.getVersionNo() + " 已就绪。" + verified.report().summary() + "。", taskId);
            chatService.attachVersion(taskId, version.getVersionNo());
            abandonRetried(task, appId, version.getVersionNo());

            taskService.recordExecution(taskId, usage.model, agentSteps, repairRounds);
            doneData = new LinkedHashMap<>();
            doneData.put("taskId", taskId);
            doneData.put("versionId", version.getId());
            doneData.put("versionNo", version.getVersionNo());
            doneData.put("previewUrl", previewTokenService.latestUrl(appId));
            doneData.put("fileCount", files.size());
            doneData.put("promptTokens", usage.promptTokens);
            doneData.put("completionTokens", usage.completionTokens);
            // 先发 done 再改任务状态，订阅方看到任务结束时 done 一定已经在事件日志里
            sink.done(doneData);
            taskService.markSucceeded(taskId, usage.promptTokens, usage.completionTokens);
        } catch (TaskCanceledException ex) {
            log.info("generation canceled, taskId={}", taskId);
            taskSupport.restoreAppStatus(appId);
            emitError(sink, "CANCELED", "任务已取消");
            taskService.recordExecution(taskId, usage.model, agentSteps, repairRounds);
            taskService.markCanceled(taskId, usage.promptTokens, usage.completionTokens);
        } catch (VueArtifactPipeline.Failed ex) {
            // Vue 修复失败时长在管线内部，把步数与轮数带出来，任务记录才看得出卡在哪
            agentSteps += ex.steps();
            repairRounds += ex.rounds();
            fail(task, sink, ex.getCode(), ex.getMessage(), ex, usage, agentSteps, repairRounds);
        } catch (GenerationException ex) {
            fail(task, sink, ex.getCode(), ex.getMessage(), ex, usage, agentSteps, repairRounds);
        } catch (Exception ex) {
            if (succeeded) {
                log.error("post-save step failed, taskId={}", taskId, ex);
                taskService.markSucceeded(taskId, usage.promptTokens, usage.completionTokens);
                return;
            }
            fail(task, sink, "INTERNAL_ERROR", "生成失败，请稍后重试", ex, usage,
                    agentSteps, repairRounds);
        }
    }

    private record Outcome(Map<String, String> files, int agentSteps, int repairRounds) {
    }

    /** 同一次任务里所有模型调用的用量与最后一次实际使用的模型。 */
    private static final class Usage {
        private int promptTokens;
        private int completionTokens;
        private String model;

        private void add(ModelGateway.ModelReply reply) {
            add(reply.promptTokens(), reply.completionTokens(), reply.model());
        }

        private void add(int prompt, int completion, String usedModel) {
            promptTokens += prompt;
            completionTokens += completion;
            if (usedModel != null && !usedModel.isBlank()) {
                model = usedModel;
            }
        }
    }

    private Outcome generateStatic(GenerationTask task, GenerationPlan plan,
                                   String requirement, Map<String, String> previous,
                                   GenerationSink sink, Usage usage) {
        Long taskId = task.getId();
        Map<String, String> files = generateFiles(taskId, plan, requirement, previous,
                10, 60, sink, usage);
        files = mergeUnplanned(files, previous);
        ensureStaticCheck(files, sink);

        RuntimeReport runtime = runtimeChecker.check(files, List.of());
        sink.runtime(runtime);
        int rounds = 0;
        int steps = 0;
        int maxRounds = Math.max(0, runtimeCheckProperties.maxRepairRounds());
        while (runtime.failed() && rounds < maxRounds) {
            ensureNotCanceled(taskId);
            rounds++;
            EditAgent.Result repair = editAgent.runRepair(requirement, files, runtime.errors(),
                    () -> taskRuntime.isCancelRequested(taskId), this::staticCheck,
                    step -> taskService.updateProgress(taskId,
                            75 + Math.min(10, step)));
            steps += repair.steps();
            usage.add(repair.promptTokens(), repair.completionTokens(), repair.model());
            if (!"finish".equals(repair.stopReason())) {
                sink.check(false, repair.errors());
                throw new GenerationException("RUNTIME_CHECK_FAILED",
                        runtimeMessage(runtime, rounds)
                                + "；自动修复没有完成：" + EditAgent.failureText(repair));
            }
            files = repair.files();
            ensureStaticCheck(files, sink);
            runtime = runtimeChecker.check(files, List.of());
            sink.runtime(runtime);
        }
        if (runtime.failed()) {
            throw new GenerationException("RUNTIME_CHECK_FAILED", runtimeMessage(runtime, rounds));
        }
        return new Outcome(files, steps, rounds);
    }

    /**
     * Vue 工程：模型通过工具自己读模板、写页面，平台只负责构建、运行检查与修复。
     * 新建应用从模板开始；已有应用的文字修改在现有源码上改。
     */
    private Outcome generateVueProject(GenerationTask task, String requirement,
                                       Map<String, String> previous, GenerationSink sink,
                                       Usage usage) {
        Long taskId = task.getId();
        boolean createNew = previous.isEmpty();
        Map<String, String> sources = new LinkedHashMap<>(vueBuildService.defaultSources());
        sources.putAll(VueFiles.editableSources(previous));

        EditAgent.AgentTools tools = vueBuildService.agentTools();
        EditAgent.Result agent = createNew
                ? editAgent.generateVue(requirement, sources,
                        () -> taskRuntime.isCancelRequested(taskId), files -> List.of(),
                        step -> taskService.updateProgress(taskId, 10 + Math.min(50, step * 3)),
                        tools)
                : editAgent.modifyVue(requirement, sources, List.of(),
                        () -> taskRuntime.isCancelRequested(taskId), files -> List.of(),
                        step -> taskService.updateProgress(taskId, 10 + Math.min(50, step * 3)),
                        tools);
        usage.add(agent.promptTokens(), agent.completionTokens(), agent.model());
        if ("canceled".equals(agent.stopReason())) {
            throw new TaskCanceledException();
        }
        sources = agent.files();
        for (String path : agent.changedFiles()) {
            String content = sources.get(path);
            if (content != null) {
                sink.file(path, content.getBytes(StandardCharsets.UTF_8).length);
            }
        }

        VueArtifactPipeline.Result result = vuePipeline.run(new VueArtifactPipeline.Request(
                requirement, sources, sink,
                () -> taskRuntime.isCancelRequested(taskId),
                step -> taskService.updateProgress(taskId, 70 + Math.min(10, step))));
        usage.add(result.promptTokens(), result.completionTokens(), result.model());
        return new Outcome(result.files(), agent.steps() + result.steps(), result.rounds());
    }

    private void ensureNotCanceled(Long taskId) {
        if (taskRuntime.isCancelRequested(taskId)) {
            throw new TaskCanceledException();
        }
    }

    private List<String> staticCheck(Map<String, String> files) {
        return staticChecker.checkAll(files);
    }

    private void ensureStaticCheck(Map<String, String> files, GenerationSink sink) {
        List<String> errors = staticCheck(files);
        if (!errors.isEmpty()) {
            sink.check(false, errors);
            throw new GenerationException("CHECK_FAILED", String.join("；", errors));
        }
        sink.check(true, List.of());
    }

    private Map<String, String> generateFiles(Long taskId, GenerationPlan plan, String requirement,
                                              Map<String, String> previous, int progressBase,
                                              int progressSpan, GenerationSink sink,
                                              Usage usage) {
        Map<String, String> files = new LinkedHashMap<>();
        Set<String> planned = plan.files().stream().map(GenerationPlan.FileSpec::path)
                .collect(Collectors.toSet());
        int total = Math.max(1, plan.files().size());
        for (int index = 0; index < plan.files().size(); index++) {
            ensureNotCanceled(taskId);
            GenerationPlan.FileSpec spec = plan.files().get(index);
            String basePrompt = GenerationPrompts.fileUser(requirement, plan, spec, files, previous);
            String content = generateFile(spec.path(), basePrompt, planned, sink, usage);
            if (FilePaths.isHtml(spec.path())) {
                content = tailwindInjector.inject(content);
            }
            files.put(spec.path(), content);
            sink.file(spec.path(), content.getBytes(StandardCharsets.UTF_8).length);
            taskService.updateProgress(taskId, progressBase + (index + 1) * progressSpan / total);
        }
        return files;
    }

    private String generateFile(String path, String basePrompt, Set<String> planned,
                                GenerationSink sink, Usage usage) {
        int retries = Math.max(0, appProperties.generation().maxFileRetries());
        List<String> errors = List.of();
        for (int attempt = 0; attempt <= retries; attempt++) {
            String prompt = attempt == 0 ? basePrompt : GenerationPrompts.retryUser(basePrompt, errors);
            ModelGateway.ModelReply reply = modelGateway.stream(
                    GenerationPrompts.FILE_SYSTEM, prompt, ReasoningStage.GENERATE,
                    chunk -> sink.delta(path, chunk));
            usage.add(reply);
            if (reply.truncated()) {
                errors = List.of("输出达到模型上限，内容被截断；请精简代码或拆成更小的文件");
                sink.check(false, errors);
                if (attempt == retries) {
                    throw new GenerationException("OUTPUT_TRUNCATED",
                            path + " 的输出达到模型上限，已重试 " + retries + " 次");
                }
                continue;
            }
            try {
                String code = codeProtocol.extractCode(reply.content(), FilePaths.extension(path));
                errors = new ArrayList<>(staticChecker.checkFile(path, code));
                errors.addAll(staticChecker.checkReferences(path, code, planned));
                if (errors.isEmpty()) {
                    return code;
                }
            } catch (GenerationException ex) {
                errors = List.of(ex.getMessage());
            }
            if (attempt == retries) {
                sink.check(false, errors);
                throw new GenerationException("CHECK_FAILED",
                        path + " 未通过检查：" + String.join("；", errors)
                                + "（已自动重试 " + retries + " 次仍未通过，可以补充说明后再发一次）");
            }
            sink.check(false, errors);
            log.info("file check failed, retrying, path={}, errors={}", path, errors);
        }
        throw new GenerationException("CHECK_FAILED", path + " 未通过检查");
    }

    private String requirementOf(GenerationTask task, App app, boolean firstGeneration) {
        String original = app.effectiveRequirement();
        String instruction = chatService.requirementOf(task.getId());
        if (firstGeneration && app.getRequirementBrief() != null
                && !app.getRequirementBrief().isBlank()) {
            // 新建应用的第一版以确认过的简报为准，确认语本身不是需求
            return GenerationPrompts.requirement(original, null);
        }
        String requirement = GenerationPrompts.requirement(original,
                instruction,
                chatService.recentInstructions(app.getId(), task.getId(), 3));
        TaskPayload last = taskService.lastEditSelection(app.getId(), task.getId());
        if (last == null || last.selector() == null || last.selector().isBlank()) {
            return requirement;
        }
        return requirement + "\n\n上一次点选修改的元素：选择器=" + last.selector()
                + (last.pagePath() == null || last.pagePath().isBlank()
                ? "" : "，页面=" + last.pagePath())
                + "。如果用户是在说这次修改没生效，先检查当前文件里这个元素，再决定改哪里。";
    }

    /**
     * 重试时从被重试消息之前的版本开始，而不是当前文件树；
     * 普通生成与修改沿用当前文件树。
     */
    private Map<String, String> previousFilesFor(GenerationTask task, App app) {
        Integer baseVersionNo = payload(task).baseVersionNo();
        if (baseVersionNo != null) {
            if (baseVersionNo <= 0) {
                return Map.of();
            }
            AppVersion base = versionService.find(app.getId(), baseVersionNo);
            return base == null ? Map.of() : versionFiles(base, app);
        }
        if (!App.STATUS_READY.equals(app.getStatus())) {
            return Map.of();
        }
        // Vue 应用只取 source/，避免把几 MB 的 dist 读进内存再丢掉
        return App.GEN_TYPE_VUE.equals(app.getGenType())
                ? taskSupport.filesUnder(app.getId(), VueFiles.SOURCE_PREFIX)
                : taskSupport.files(app.getId());
    }

    private Map<String, String> versionFiles(AppVersion version, App app) {
        Map<String, String> files = versionService.snapshot(version);
        return App.GEN_TYPE_VUE.equals(app.getGenType())
                ? VueFiles.onlySources(files) : files;
    }

    private TaskPayload payload(GenerationTask task) {
        return TaskPayload.parse(task.getPayload(), objectMapper);
    }

    /**
     * 重试成功后，把这条消息及其之后的版本作废；失败时保持原样，用户还能继续用。
     */
    private void abandonRetried(GenerationTask task, Long appId, Integer newVersionNo) {
        Integer from = payload(task).abandonFromVersionNo();
        if (from == null) {
            return;
        }
        versionService.abandonBetween(appId, from, newVersionNo);
    }

    /**
     * 修改时沿用上一版的文件：重新规划的清单如果漏了某个旧文件，也把它补回来，避免保存时被删掉。
     */
    private GenerationPlan includeExisting(GenerationPlan plan, Map<String, String> previous) {
        if (previous.isEmpty()) {
            return plan;
        }
        Set<String> planned = plan.files().stream()
                .map(GenerationPlan.FileSpec::path)
                .collect(Collectors.toSet());
        List<GenerationPlan.FileSpec> files = new ArrayList<>(plan.files());
        for (String path : previous.keySet()) {
            if (planned.add(path)) {
                files.add(new GenerationPlan.FileSpec(path, "沿用上一版，按修改要求调整"));
            }
        }
        return new GenerationPlan(plan.mode(), files);
    }

    private Map<String, String> mergeUnplanned(Map<String, String> generated,
                                               Map<String, String> previous) {
        Map<String, String> merged = new LinkedHashMap<>(generated);
        for (Map.Entry<String, String> entry : previous.entrySet()) {
            merged.putIfAbsent(entry.getKey(), entry.getValue());
        }
        return merged;
    }

    private void fail(GenerationTask task, GenerationSink sink, String code, String message,
                      Exception cause, Usage usage, int agentSteps, int repairRounds) {
        Long taskId = task.getId();
        Long appId = task.getAppId();
        if (cause instanceof GenerationException) {
            log.warn("generation failed, taskId={}, code={}, message={}", taskId, code, message);
        } else {
            log.error("generation crashed, taskId={}", taskId, cause);
        }
        taskSupport.addAssistant(appId, task.getUserId(),
                cause instanceof GenerationException ? "生成失败：" + message : message, taskId);
        taskSupport.restoreAppStatus(appId);
        emitError(sink, code, message);
        taskService.recordExecution(taskId, usage.model, agentSteps, repairRounds);
        // 失败也记录已消耗的 token，成本统计才完整
        taskService.markFailed(taskId, message, usage.promptTokens, usage.completionTokens);
    }

    private GenerationPlan plan(String requirement, Set<String> existingPaths,
                                GenerationSink sink, Usage usage) {
        ModelGateway.ModelReply reply = modelGateway.stream(
                GenerationPrompts.PLAN_SYSTEM,
                GenerationPrompts.planUser(requirement, existingPaths),
                ReasoningStage.PLAN,
                chunk -> sink.delta("plan", chunk));
        usage.add(reply);
        if (reply.truncated()) {
            throw new GenerationException("OUTPUT_TRUNCATED",
                    "规划输出达到模型上限，请补充说明后重试");
        }
        try {
            return codeProtocol.parsePlan(reply.content(), GenerationPlan.MODE_STATIC);
        } catch (GenerationException first) {
            ModelGateway.ModelReply repaired = modelGateway.stream(
                    GenerationPrompts.PLAN_SYSTEM,
                    GenerationPrompts.planRepair(reply.content()),
                    ReasoningStage.PLAN,
                    chunk -> sink.delta("plan", chunk));
            usage.add(repaired);
            return codeProtocol.parsePlan(repaired.content(), GenerationPlan.MODE_STATIC);
        }
    }

    private String runtimeMessage(RuntimeReport runtime, int rounds) {
        return "页面运行检查未通过：" + String.join("；", runtime.errors())
                + "（已自动修复 " + rounds + " 轮仍未通过，可以补充说明后再发一次）";
    }

    private void emitError(GenerationSink sink, String code, String message) {
        sink.error(code, message);
    }
}
