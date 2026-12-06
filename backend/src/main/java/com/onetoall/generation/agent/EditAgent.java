package com.onetoall.generation.agent;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.EditPrompts;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.ai.ReasoningStage;
import com.onetoall.generation.ai.VueProjectPrompts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * 编辑工具循环：模型每一步返回一个动作，平台在内存工作区执行，再把结果交回模型。
 * 步数与总时长都有硬上限；模型不 finish 或不合法都视为未完成。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EditAgent {

    private final ModelGateway modelGateway;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;

    public record Request(String instruction, String selector, String tag, String text,
                          String pagePath, Map<String, String> files, List<String> history,
                          BooleanSupplier canceled) {
    }

    public record Result(Map<String, String> files, List<String> changedFiles, int steps,
                         int promptTokens, int completionTokens, String stopReason,
                         List<String> errors, String model) {
    }

    public Result run(Request request, Function<Map<String, String>, List<String>> check,
                      IntConsumer onProgress) {
        return run(request, EditPrompts.SYSTEM, check, onProgress);
    }

    public Result run(Request request, String systemPrompt,
                      Function<Map<String, String>, List<String>> check,
                      IntConsumer onProgress) {
        return loop(systemPrompt, request.files(), request.canceled(), check, onProgress,
                (transcript) -> EditPrompts.user(request.instruction(),
                        request.selector(), request.tag(), request.text(), request.pagePath(),
                        request.history(), transcript, properties.edit().maxTranscriptChars()));
    }

    /**
     * 运行检查失败后的修复：同一套工具循环，提示词换成“带错误复现并修好”。
     * 每轮修复单独计时与计步，避免把生成和修复的预算混在一起。
     */
    public Result runRepair(String requirement, Map<String, String> files, List<String> errors,
                            BooleanSupplier canceled,
                            Function<Map<String, String>, List<String>> check,
                            IntConsumer onProgress) {
        return runRepair(requirement, files, errors, canceled, check, onProgress,
                EditPrompts.SYSTEM);
    }

    public Result runRepair(String requirement, Map<String, String> files, List<String> errors,
                            BooleanSupplier canceled,
                            Function<Map<String, String>, List<String>> check,
                            IntConsumer onProgress, String systemPrompt) {
        return loop(systemPrompt, files, canceled, check, onProgress,
                (transcript) -> EditPrompts.repairUser(requirement, errors, transcript,
                        properties.edit().maxTranscriptChars()));
    }

    /**
     * 新建 Vue 工程：模型在工具循环里自己读模板、写页面，然后交给构建流程检查。
     * 与逐文件文本生成不同，模型能看到整个 src/ 树，写完再统一构建。
     */
    public Result generateVue(String requirement, Map<String, String> files,
                              BooleanSupplier canceled,
                              Function<Map<String, String>, List<String>> check,
                              IntConsumer onProgress) {
        int maxSteps = Math.max(1, properties.vue().generationSteps());
        int maxSeconds = Math.max(30, properties.vue().generationSeconds());
        return loop(VueProjectPrompts.SYSTEM, files, canceled, check, onProgress,
                transcript -> VueProjectPrompts.user(requirement, files.keySet(), transcript,
                        properties.edit().maxTranscriptChars()),
                maxSteps, maxSeconds);
    }

    /** Vue 类型检查/构建失败后的修复；提示词明确列出不能改的模板文件。 */
    public Result runVueRepair(String requirement, Map<String, String> files, List<String> errors,
                               BooleanSupplier canceled,
                               Function<Map<String, String>, List<String>> check,
                               IntConsumer onProgress) {
        return loop(VueProjectPrompts.SYSTEM, files, canceled, check, onProgress,
                transcript -> VueProjectPrompts.repairUser(requirement, errors, transcript,
                        properties.edit().maxTranscriptChars()));
    }

    /** 已有 Vue 应用的文字修改：只改现有源码，不走重新生成。 */
    public Result modifyVue(String instruction, Map<String, String> files, List<String> history,
                            BooleanSupplier canceled,
                            Function<Map<String, String>, List<String>> check,
                            IntConsumer onProgress) {
        return loop(EditPrompts.VUE_SYSTEM, files, canceled, check, onProgress,
                transcript -> EditPrompts.user(instruction, null, null, null, null, history,
                        transcript, properties.edit().maxTranscriptChars()),
                properties.edit().maxSteps(), properties.edit().maxSeconds());
    }

    private Result loop(String system, Map<String, String> initialFiles,
                        BooleanSupplier canceled,
                        Function<Map<String, String>, List<String>> check,
                        IntConsumer onProgress, PromptBuilder promptBuilder) {
        return loop(system, initialFiles, canceled, check, onProgress, promptBuilder,
                properties.edit().maxSteps(), properties.edit().maxSeconds());
    }

    private Result loop(String system, Map<String, String> initialFiles,
                        BooleanSupplier canceled,
                        Function<Map<String, String>, List<String>> check,
                        IntConsumer onProgress, PromptBuilder promptBuilder,
                        int maxSteps, int maxSeconds) {
        EditWorkspace workspace = new EditWorkspace(initialFiles, properties.edit());
        StringBuilder transcript = new StringBuilder();
        int steps = 0;
        int promptTokens = 0;
        int completionTokens = 0;
        String model = "";
        long deadline = System.currentTimeMillis() + maxSeconds * 1000L;
        maxSteps = Math.max(1, maxSteps);
        String stopReason = "steps";
        List<String> checkErrors = List.of();
        boolean repaired = false;

        while (steps < maxSteps && System.currentTimeMillis() < deadline) {
            if (canceled != null && canceled.getAsBoolean()) {
                stopReason = "canceled";
                break;
            }
            steps++;
            String user = promptBuilder.build(transcript.toString());
            ModelGateway.ModelReply reply = modelGateway.complete(system, user,
                    ReasoningStage.REPAIR);
            promptTokens += reply.promptTokens();
            completionTokens += reply.completionTokens();
            if (reply.model() != null && !reply.model().isBlank()) {
                model = reply.model();
            }

            EditAction action;
            try {
                action = EditActionParser.parse(reply.content(), objectMapper);
            } catch (RuntimeException ex) {
                transcript.append("\n第 ").append(steps).append(" 步\n")
                        .append("动作不合法：").append(ex.getMessage()).append('\n');
                onProgress.accept(steps);
                continue;
            }

            String observation = execute(workspace, action);
            log.info("edit step {} action={}", steps, action.action());
            log.debug("edit step detail: action={} observation={}", action,
                    clip(observation, 160));
            transcript.append("\n第 ").append(steps).append(" 步\n")
                    .append("动作：").append(describe(action)).append('\n')
                    .append("结果：").append(clip(observation,
                            properties.edit().maxObservationChars())).append('\n');
            onProgress.accept(steps);

            if (EditAction.FINISH.equals(action.action())) {
                checkErrors = check.apply(workspace.files());
                if (checkErrors.isEmpty()) {
                    stopReason = "finish";
                    break;
                }
                if (repaired) {
                    stopReason = "check_failed";
                    break;
                }
                repaired = true;
                transcript.append("\n检查未通过：")
                        .append(clip(String.join("；", checkErrors),
                                properties.edit().maxObservationChars()))
                        .append("\n请修复后再次调用 finish。\n");
            }
        }
        if (!"finish".equals(stopReason) && System.currentTimeMillis() >= deadline) {
            stopReason = "timeout";
        }
        return new Result(workspace.files(), workspace.changedFiles(), steps,
                promptTokens, completionTokens, stopReason, checkErrors, model);
    }

    private interface PromptBuilder {
        String build(String transcript);
    }

    private String execute(EditWorkspace workspace, EditAction action) {
        return switch (action.action()) {
            case EditAction.LIST_FILES -> workspace.list(action.dir());
            case EditAction.READ_FILE -> workspace.read(action.path());
            case EditAction.SEARCH -> workspace.search(action.path(), action.dir(), action.query());
            case EditAction.REPLACE_IN_FILE -> workspace.replace(action.path(), action.search(),
                    action.replace());
            case EditAction.WRITE_FILE -> workspace.write(action.path(), action.content());
            case EditAction.FINISH -> workspace.finish();
            default -> "未知动作：" + action.action();
        };
    }

    /** 只记动作要点；write_file 的完整内容不进对话，否则会挤掉前面的观察结果。 */
    private static String describe(EditAction action) {
        return switch (action.action()) {
            case EditAction.LIST_FILES -> "list_files dir=" + nullToEmpty(action.dir());
            case EditAction.READ_FILE -> "read_file path=" + action.path();
            case EditAction.SEARCH -> "search query=" + action.query()
                    + " path=" + nullToEmpty(action.path()) + " dir=" + nullToEmpty(action.dir());
            case EditAction.REPLACE_IN_FILE -> "replace_in_file path=" + action.path()
                    + " search=" + clip(action.search(), 200)
                    + " replace=" + clip(action.replace(), 200);
            case EditAction.WRITE_FILE -> "write_file path=" + action.path()
                    + " content=" + (action.content() == null ? 0 : action.content().length())
                    + " 字符";
            default -> action.action();
        };
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }
}
