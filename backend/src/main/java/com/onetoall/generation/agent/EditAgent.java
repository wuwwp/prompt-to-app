package com.onetoall.generation.agent;

import com.onetoall.config.AppProperties;
import com.onetoall.generation.ai.EditPrompts;
import com.onetoall.generation.ai.ModelGateway;
import com.onetoall.generation.ai.ModelGateway.ToolCall;
import com.onetoall.generation.ai.ModelGateway.ToolExchange;
import com.onetoall.generation.ai.ModelGateway.ToolReply;
import com.onetoall.generation.ai.ModelGateway.ToolResult;
import com.onetoall.generation.ai.VueProjectPrompts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * 编辑工具循环：模型用原生工具调用发动作，平台在内存工作区执行，再把结果按工具消息回传。
 * 步数与总时长都有硬上限；模型不调用 finish 或参数不合法都视为未完成。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EditAgent {

    /** 单次响应最多执行多少个工具调用，避免一次返回上百个动作绕过步数预算。 */
    private static final int MAX_CALLS_PER_TURN = 8;
    /** 历史超预算后，旧工具结果只保留这么多字符。 */
    private static final int TRIMMED_OBSERVATION_CHARS = 600;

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

    /**
     * 工具循环能用的平台能力：模型自己跑类型检查（typecheck），自己查依赖的真实 API（deps）。
     * 这两件事都交给模型按需调用，平台不必把它们写进提示词。
     */
    public record AgentTools(Function<Map<String, String>, List<String>> typecheck,
                             DependencyDocs deps) {

        public static AgentTools none() {
            return new AgentTools(null, null);
        }

        public boolean canCheck() {
            return typecheck != null;
        }
    }

    public Result run(Request request, Function<Map<String, String>, List<String>> check,
                      IntConsumer onProgress) {
        return run(request, EditPrompts.SYSTEM, check, onProgress);
    }

    public Result run(Request request, String systemPrompt,
                      Function<Map<String, String>, List<String>> check,
                      IntConsumer onProgress) {
        return loop(systemPrompt, request.files(), request.canceled(), check, onProgress,
                () -> EditPrompts.user(request.instruction(), request.selector(), request.tag(),
                        request.text(), request.pagePath(), request.history()));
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
                () -> EditPrompts.repairUser(requirement, errors));
    }

    /**
     * 新建 Vue 工程：模型在工具循环里自己读模板、写页面，然后交给构建流程检查。
     * 与逐文件文本生成不同，模型能看到整个 src/ 树，写完再统一构建。
     */
    public Result generateVue(String requirement, Map<String, String> files,
                              BooleanSupplier canceled,
                              Function<Map<String, String>, List<String>> check,
                              IntConsumer onProgress, AgentTools tools) {
        int maxSteps = Math.max(1, properties.vue().generationSteps());
        int maxSeconds = Math.max(30, properties.vue().generationSeconds());
        return loop(VueProjectPrompts.SYSTEM, files, canceled, check, onProgress,
                () -> VueProjectPrompts.user(requirement, files.keySet()), maxSteps, maxSeconds,
                tools, true);
    }

    /**
     * Vue 类型检查/构建失败后的修复；提示词明确列出不能改的模板文件。
     * 修复要读源码、改多处、再自查，用独立的步数与时长预算，不受普通编辑上限约束。
     */
    public Result runVueRepair(String requirement, Map<String, String> files, List<String> errors,
                               BooleanSupplier canceled,
                               Function<Map<String, String>, List<String>> check,
                               IntConsumer onProgress, AgentTools tools) {
        int maxSteps = Math.max(1, properties.vue().repairSteps());
        int maxSeconds = Math.max(30, properties.vue().repairSeconds());
        return loop(VueProjectPrompts.SYSTEM, files, canceled, check, onProgress,
                () -> VueProjectPrompts.repairUser(requirement, errors), maxSteps, maxSeconds,
                tools, false);
    }

    /** 已有 Vue 应用的文字修改：只改现有源码，不走重新生成。 */
    public Result modifyVue(String instruction, Map<String, String> files, List<String> history,
                            BooleanSupplier canceled,
                            Function<Map<String, String>, List<String>> check,
                            IntConsumer onProgress, AgentTools tools) {
        return loop(EditPrompts.VUE_SYSTEM, files, canceled, check, onProgress,
                () -> EditPrompts.user(instruction, null, null, null, null, history),
                properties.edit().maxSteps(), properties.edit().maxSeconds(), tools, false);
    }

    private Result loop(String system, Map<String, String> initialFiles,
                        BooleanSupplier canceled,
                        Function<Map<String, String>, List<String>> check,
                        IntConsumer onProgress, PromptBuilder promptBuilder) {
        return loop(system, initialFiles, canceled, check, onProgress, promptBuilder,
                properties.edit().maxSteps(), properties.edit().maxSeconds(),
                AgentTools.none(), false);
    }

    private Result loop(String system, Map<String, String> initialFiles,
                        BooleanSupplier canceled,
                        Function<Map<String, String>, List<String>> check,
                        IntConsumer onProgress, PromptBuilder promptBuilder,
                        int maxSteps, int maxSeconds, AgentTools tools, boolean withPlan) {
        EditWorkspace workspace = new EditWorkspace(initialFiles, properties.edit(), tools.deps());
        List<ModelGateway.ToolDescriptor> descriptors =
                EditTools.descriptors(tools.canCheck(), withPlan);
        String user = promptBuilder.build();
        List<ToolExchange> history = new ArrayList<>();
        int steps = 0;
        int promptTokens = 0;
        int completionTokens = 0;
        String model = "";
        long deadline = System.currentTimeMillis() + maxSeconds * 1000L;
        maxSteps = Math.max(1, maxSteps);
        String stopReason = "steps";
        List<String> checkErrors = List.of();
        boolean repaired = false;
        int maxObservation = properties.edit().maxObservationChars();

        while (steps < maxSteps && System.currentTimeMillis() < deadline) {
            if (canceled != null && canceled.getAsBoolean()) {
                stopReason = "canceled";
                break;
            }
            steps++;
            ToolReply reply = modelGateway.completeWithTools(system, user, history,
                    descriptors);
            if (reply == null) {
                stopReason = "error";
                break;
            }
            promptTokens += reply.promptTokens();
            completionTokens += reply.completionTokens();
            if (reply.model() != null && !reply.model().isBlank()) {
                model = reply.model();
            }

            List<ToolCall> calls = normalizedCalls(reply.toolCalls(), steps);
            if (calls.isEmpty()) {
                // 模型只回了文字：提示下一步必须调用工具，不把纯文本当动作
                history.add(new ToolExchange(reply.content(), List.of(), List.of(),
                        "请继续：使用工具完成修改，完成后调用 finish；不要用文字回答。"));
                trimHistory(history, properties.edit().maxTranscriptChars());
                onProgress.accept(steps);
                continue;
            }

            List<ToolResult> results = new ArrayList<>();
            boolean finishRequested = false;
            String contract = null;
            for (ToolCall call : calls) {
                if (results.size() >= MAX_CALLS_PER_TURN) {
                    results.add(new ToolResult(call.id(), call.name(),
                            "单次最多执行 " + MAX_CALLS_PER_TURN + " 个工具调用，剩余动作请下一步提交"));
                    continue;
                }
                if (finishRequested) {
                    results.add(new ToolResult(call.id(), call.name(),
                            "已收到 finish，本次动作未执行"));
                    continue;
                }
                EditAction action;
                try {
                    action = EditTools.toAction(call.name(), call.arguments(), objectMapper);
                } catch (RuntimeException ex) {
                    results.add(new ToolResult(call.id(), call.name(),
                            "动作不合法：" + ex.getMessage()));
                    continue;
                }
                String observation;
                if (EditAction.PLAN.equals(action.action()) && !withPlan) {
                    // 声明层已经藏掉 plan，这里挡住手滑硬调：编辑/修复循环不接受工程契约
                    observation = "当前流程不提供 plan；直接读文件开始实现";
                } else {
                    observation = execute(workspace, action, tools);
                }
                log.info("edit step {} tool={} action={}", steps, call.name(), action.action());
                log.debug("edit step detail: action={} observation={}", action,
                        clip(observation, 160));
                results.add(new ToolResult(call.id(), call.name(),
                        clip(observation, maxObservation)));
                if (withPlan && EditAction.PLAN.equals(action.action())) {
                    contract = action.content();
                }
                if (EditAction.FINISH.equals(action.action())) {
                    finishRequested = true;
                }
            }
            history.add(new ToolExchange(reply.content(), calls, results, null));
            if (contract != null) {
                // 契约单独再提醒一次：历史被截断时，模型仍能按既定路由与页面清单实现
                history.add(new ToolExchange(null, List.of(), List.of(),
                        "已确认的工程契约：\n" + contract
                                + "\n后续步骤必须严格按它实现，不得改路由名或路径。"));
            }
            trimHistory(history, properties.edit().maxTranscriptChars());
            // 观测：工具参数（写文件正文）与工具结果各占多少字符，决定下一步压哪一块
            log.info("edit step {} tokens={}/{} argsChars={} resultChars={} historyChars={}",
                    steps, reply.promptTokens(), reply.completionTokens(),
                    argumentsChars(calls), resultChars(results), size(history));
            onProgress.accept(steps);

            if (finishRequested) {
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
                history.add(new ToolExchange(null, List.of(), List.of(),
                        "检查未通过：" + clip(String.join("；", checkErrors), maxObservation)
                                + "\n请修复后再次调用 finish。"));
            }
        }
        if (!"finish".equals(stopReason) && System.currentTimeMillis() >= deadline) {
            stopReason = "timeout";
        }
        return new Result(workspace.files(), workspace.changedFiles(), steps,
                promptTokens, completionTokens, stopReason, checkErrors, model);
    }

    /** 补齐缺失的调用 id：部分兼容接口不返回 id，但工具结果必须与调用一一对应。 */
    private static List<ToolCall> normalizedCalls(List<ToolCall> calls, int step) {
        if (calls == null || calls.isEmpty()) {
            return List.of();
        }
        List<ToolCall> normalized = new ArrayList<>();
        for (int i = 0; i < calls.size(); i++) {
            ToolCall call = calls.get(i);
            String id = call.id() == null || call.id().isBlank()
                    ? "call-" + step + "-" + i : call.id();
            normalized.add(new ToolCall(id, call.name(), call.arguments()));
        }
        return normalized;
    }

    private void trimHistory(List<ToolExchange> history, int maxChars) {
        int budget = Math.max(4000, maxChars);
        int total = 0;
        for (ToolExchange exchange : history) {
            total += size(exchange);
        }
        for (int i = 0; i < history.size() && total > budget; i++) {
            ToolExchange exchange = history.get(i);
            List<ToolResult> trimmed = new ArrayList<>();
            boolean changed = false;
            for (ToolResult result : exchange.results()) {
                String output = result.output();
                if (output != null && output.length() > TRIMMED_OBSERVATION_CHARS) {
                    trimmed.add(new ToolResult(result.id(), result.name(),
                            clip(output, TRIMMED_OBSERVATION_CHARS)
                                    + "（更早的结果已截断）"));
                    changed = true;
                } else {
                    trimmed.add(result);
                }
            }
            if (changed) {
                total -= size(exchange);
                history.set(i, new ToolExchange(exchange.assistantContent(), exchange.calls(),
                        trimmed, exchange.userMessage()));
                total += size(history.get(i));
            }
        }
    }

    private static int size(ToolExchange exchange) {
        int size = length(exchange.assistantContent()) + length(exchange.userMessage());
        for (ToolResult result : exchange.results()) {
            size += length(result.output());
        }
        return size;
    }

    private static int size(List<ToolExchange> history) {
        int chars = 0;
        for (ToolExchange exchange : history) {
            chars += size(exchange) + argumentsChars(exchange.calls());
        }
        return chars;
    }

    private static int argumentsChars(List<ToolCall> calls) {
        int chars = 0;
        for (ToolCall call : calls) {
            chars += length(call.name()) + length(call.arguments());
        }
        return chars;
    }

    private static int resultChars(List<ToolResult> results) {
        int chars = 0;
        for (ToolResult result : results) {
            chars += length(result.output());
        }
        return chars;
    }

    private static int length(String text) {
        return text == null ? 0 : text.length();
    }

    /** 停止原因的人话版本：错误消息必须带上，用户才分得清是没走完还是没通过。 */
    public static String stopReasonText(String reason) {
        if (reason == null) {
            return "未知原因";
        }
        return switch (reason) {
            case "steps" -> "步数用尽";
            case "timeout" -> "超时";
            case "canceled" -> "已取消";
            case "check_failed" -> "检查未通过";
            case "error" -> "模型调用失败";
            case "invalid" -> "模型连续给出无法解析的动作";
            case "finish" -> "正常结束";
            default -> reason;
        };
    }

    /** 失败一句话：为什么停、走到第几步、平台最后反馈了什么。 */
    public static String failureText(Result result) {
        StringBuilder text = new StringBuilder(stopReasonText(result.stopReason()))
                .append("（第 ").append(result.steps()).append(" 步）");
        if (result.errors() != null && !result.errors().isEmpty()) {
            text.append("；最后反馈：").append(String.join("；", result.errors()));
        }
        return text.toString();
    }

    private interface PromptBuilder {
        String build();
    }

    private String execute(EditWorkspace workspace, EditAction action, AgentTools tools) {
        return switch (action.action()) {
            case EditAction.PLAN -> "计划已记录，后续步骤按此契约实现";
            case EditAction.LIST_FILES -> workspace.list(action.dir());
            case EditAction.READ_FILE -> workspace.read(action.path());
            case EditAction.SEARCH -> workspace.search(action.path(), action.dir(), action.query());
            case EditAction.REPLACE_IN_FILE -> workspace.replace(action.path(), action.search(),
                    action.replace());
            case EditAction.WRITE_FILE -> workspace.write(action.path(), action.content());
            case EditAction.WRITE_FILES -> workspace.writeAll(action.writes());
            case EditAction.CHECK -> typecheck(workspace.files(), tools);
            case EditAction.FINISH -> workspace.finish();
            default -> "未知动作：" + action.action();
        };
    }

    /**
     * 模型主动要一次类型检查的结果：它看到的就是平台看到的那份诊断，
     * 不必等 finish 之后被打回，也不会因为看不见错误而反复猜。
     */
    private String typecheck(Map<String, String> files, AgentTools tools) {
        if (!tools.canCheck()) {
            return "当前任务不能跑类型检查，请直接调用 finish 交给平台检查";
        }
        try {
            List<String> errors = tools.typecheck().apply(files);
            if (errors == null || errors.isEmpty()) {
                return "类型检查通过：没有发现错误";
            }
            return "类型检查未通过（" + errors.size() + " 条）：\n" + String.join("\n", errors);
        } catch (RuntimeException ex) {
            // 检查本身跑不起来（模板缺依赖、超时）不该让循环中断，模型可以继续改文件
            log.warn("typecheck tool failed: {}", ex.getMessage());
            return "类型检查没能执行：" + ex.getMessage();
        }
    }

    private static String clip(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }
}
