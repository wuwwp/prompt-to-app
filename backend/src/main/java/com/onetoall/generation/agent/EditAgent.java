package com.onetoall.generation.agent;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.EditPrompts;
import com.onetoall.generation.ai.ModelGateway;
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

    /** 观察结果要装得下常见生成文件（多为 1–10KB），否则模型看不到要改的位置。 */
    private static final int MAX_OBSERVATION_CHARS = 20_000;

    private final ModelGateway modelGateway;
    private final ObjectMapper objectMapper;
    private final AppProperties properties;

    public record Request(String instruction, String selector, String tag, String text,
                          String pagePath, Map<String, String> files, List<String> history,
                          BooleanSupplier canceled) {
    }

    public record Result(Map<String, String> files, List<String> changedFiles, int steps,
                         int promptTokens, int completionTokens, String stopReason,
                         List<String> errors) {
    }

    public Result run(Request request, Function<Map<String, String>, List<String>> check,
                      IntConsumer onProgress) {
        EditWorkspace workspace = new EditWorkspace(request.files());
        StringBuilder transcript = new StringBuilder();
        int steps = 0;
        int promptTokens = 0;
        int completionTokens = 0;
        long deadline = System.currentTimeMillis() + properties.edit().maxSeconds() * 1000L;
        int maxSteps = Math.max(1, properties.edit().maxSteps());
        String stopReason = "steps";
        List<String> checkErrors = List.of();
        boolean repaired = false;

        while (steps < maxSteps && System.currentTimeMillis() < deadline) {
            if (request.canceled() != null && request.canceled().getAsBoolean()) {
                stopReason = "canceled";
                break;
            }
            steps++;
            String user = EditPrompts.user(request.instruction(), request.selector(),
                    request.tag(), request.text(), request.pagePath(), request.history(),
                    transcript.toString());
            ModelGateway.ModelReply reply = modelGateway.complete(EditPrompts.SYSTEM, user);
            promptTokens += reply.promptTokens();
            completionTokens += reply.completionTokens();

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
                    .append("结果：").append(trim(observation)).append('\n');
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
                transcript.append("\n检查未通过：").append(trim(String.join("；", checkErrors)))
                        .append("\n请修复后再次调用 finish。\n");
            }
        }
        if (!"finish".equals(stopReason) && System.currentTimeMillis() >= deadline) {
            stopReason = "timeout";
        }
        return new Result(workspace.files(), workspace.changedFiles(), steps,
                promptTokens, completionTokens, stopReason, checkErrors);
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

    private static String trim(String text) {
        return clip(text, MAX_OBSERVATION_CHARS);
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }
}
