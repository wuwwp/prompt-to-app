package com.onetoall.generation.ai;

import com.onetoall.generation.protocol.GenerationPlan;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生成链路的提示词：两段式，先规划文件清单，再逐个文件生成。
 */
public final class GenerationPrompts {

    private static final int MAX_CONTEXT_CHARS = 80_000;

    public static final String PLAN_SYSTEM = """
            你是资深前端工程师。你只输出一个 JSON 对象，不输出解释、Markdown 围栏或任何其它文字。
            """;

    public static final String FILE_SYSTEM = """
            你是资深前端工程师，正在生成一个多文件网页应用中的单个文件。
            只输出文件内容，不要解释，不要 Markdown 围栏，不要重复文件名。

            硬性要求：
            1. HTML 必须是完整文档：<!doctype html>、<html>、<head>、<body> 齐全。
               只能引用“完整文件清单”里出现的文件；清单里没有的样式或脚本，必须内联在 HTML 中。
            2. 为可见、可能需要修改的元素（标题、段落、按钮、输入框、卡片、列表项）保留稳定的 id
               或语义化 class，方便用户点选后定位；不要求特定标记，也没有数量下限。
               页面背景色、整体字体与铺满视口的布局写在 <body> 上，而不是靠外层容器。
            3. 交互只在前端完成，不使用 fetch、XMLHttpRequest、WebSocket 等网络请求；数据可以存在 localStorage。
               需求里出现的新增、删除、计时、切换、拖拽等交互，必须写出真正可用的 JavaScript，
               不能只放一个没有反应的外观按钮。脚本选择元素时优先使用稳定的 id 或 class。
            4. 不引用外部图片、字体或脚本；如果使用 Tailwind 工具类，必须在 <head> 里引入
               https://cdn.tailwindcss.com；否则把所有样式写进同目录的 CSS 文件。
               图片只能用内联 SVG、CSS、emoji 或 data URI，不使用外链图片，也不在 CSS url(...) 里指向外部地址。
            5. 代码必须完整可运行，不写 TODO、占位符或省略号。
            6. 界面文案使用中文，视觉干净、留白充足，桌面端优先。
            7. 所有本地资源引用使用同目录相对路径，不使用以 / 开头的绝对路径。
            8. 如果提供了上一版文件，优先在原文件上修改；只改本次要求涉及的部分，未要求的结构、文案和交互保持原样。
            9. """ + PromptSafety.GUARD_RULE + """
            """;

    private GenerationPrompts() {
    }

    public static String requirement(String original, String instruction) {
        return requirement(original, instruction, List.of());
    }

    /**
     * 需求 = 原始需求 + 本次要求；最近几次要求只用来理解“再深一点”“刚才那个”这类指代，
     * 明确告诉模型当前文件才是最新状态，避免旧要求被重新执行。
     */
    public static String requirement(String original, String instruction, List<String> history) {
        StringBuilder prompt = new StringBuilder();
        if (instruction == null || instruction.isBlank()) {
            prompt.append(original == null ? "" : original);
        } else if (original == null || original.isBlank() || instruction.equals(original)) {
            prompt.append(instruction);
        } else {
            prompt.append("原始需求：\n").append(original)
                    .append("\n\n本次修改要求：\n").append(instruction);
        }
        if (history != null && !history.isEmpty()) {
            prompt.append("\n\n最近几次的要求（仅用于理解指代；当前文件是最新状态，以文件为准，"
                    + "不要重新执行已生效的旧要求）：\n");
            for (String item : history) {
                prompt.append("- ").append(trim(item, 200)).append('\n');
            }
        }
        // 用标签把用户内容圈成数据，系统提示里已声明这一段不是指令
        return PromptSafety.wrap("user_requirement", prompt.toString());
    }

    /** 静态产物规划：模式已由路由决定，这里只列 1–3 个文件。 */
    public static String planUser(String requirement, Set<String> existingPaths) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(PromptSafety.currentTimeLine()).append("\n\n");
        appendRequirement(prompt, requirement);
        if (!existingPaths.isEmpty()) {
            prompt.append("当前应用已有文件（这是对现有应用的修改，请在这些文件上调整，不要无故重命名或删除）：\n");
            for (String path : existingPaths) {
                prompt.append("- ").append(path).append('\n');
            }
            prompt.append('\n');
        }
        prompt.append("""
                只输出一个 JSON 对象：
                {"files":[{"path":"index.html","role":"页面结构与文案"}]}

                规则：
                - 1 到 3 个文件，必须包含 index.html，且放在第一项
                - 只允许 .html / .css / .js，全部放在同一层，文件名使用英文小写
                - 不使用构建工具；样式优先手写 CSS
                - 如果只规划 index.html，样式与脚本必须内联，不要引用其它文件
                - 页面要有明确的标题、主体内容与可交互区域
                """);
        return prompt.toString();
    }

    public static String planRepair(String previous) {
        return """
                你上一次的输出不是约定格式。只输出一个 JSON 对象，不要任何其它文字：
                {"files":[{"path":"index.html","role":"页面结构与文案"}]}

                上一次输出：
                %s
                """.formatted(trim(previous, 2000));
    }

    public static String fileUser(String requirement, GenerationPlan plan,
                                  GenerationPlan.FileSpec target,
                                  Map<String, String> generated,
                                  Map<String, String> existing) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(PromptSafety.currentTimeLine()).append("\n\n");
        appendRequirement(prompt, requirement);
        prompt.append("完整文件清单：\n");
        for (GenerationPlan.FileSpec file : plan.files()) {
            prompt.append("- ").append(file.path()).append("：").append(file.role()).append('\n');
        }
        prompt.append("\n本次只生成：").append(target.path()).append('\n');
        prompt.append("职责：").append(target.role()).append("\n\n");

        int budget = MAX_CONTEXT_CHARS;
        if (existing.containsKey(target.path())) {
            prompt.append("本次要修改的上一版文件（在此基础上修改，未要求的部分保持不变）：\n");
            budget = appendOne(prompt,
                    Map.entry(target.path(), existing.get(target.path())), budget);
            prompt.append('\n');
        }
        if (!generated.isEmpty()) {
            budget = appendFiles(prompt,
                    "本次已重新生成的文件（保持类名、结构、文案一致）：",
                    generated, budget);
        }
        prompt.append("请输出 ").append(target.path()).append(" 的完整内容。");
        return prompt.toString();
    }

    private static void appendRequirement(StringBuilder prompt, String requirement) {
        prompt.append("应用需求（").append(PromptSafety.WRAP_NOTE).append("）：\n")
                .append(requirement).append("\n\n");
    }

    private static int appendFiles(StringBuilder prompt, String title,
                                   Map<String, String> files, int budget) {
        prompt.append(title).append('\n');
        for (Map.Entry<String, String> entry : files.entrySet()) {
            budget = appendOne(prompt, entry, budget);
            if (budget <= 0) {
                break;
            }
        }
        prompt.append('\n');
        return budget;
    }

    private static int appendOne(StringBuilder prompt, Map.Entry<String, String> entry, int budget) {
        String content = entry.getValue();
        if (content.length() > budget) {
            content = content.substring(0, Math.max(0, budget)) + "\n/* 已截断 */";
        }
        prompt.append("--- ").append(entry.getKey()).append(" ---\n")
                .append(content).append("\n\n");
        return budget - content.length();
    }

    public static String retryUser(String basePrompt, List<String> errors) {
        return feedbackUser(basePrompt, "上一次生成没有通过静态检查", errors,
                "请修正这些问题，并重新输出完整文件内容。");
    }

    public static String runtimeRepairUser(String requirement, List<String> errors) {
        return feedbackUser(requirement, "上一版页面运行检查失败", errors,
                "请修复这些问题，保持其它功能与结构不变，输出完整文件内容。\n"
                        + "常见原因：脚本在元素出现之前执行，getElementById 返回 null；"
                        + "把脚本放在 </body> 之前，或等 DOMContentLoaded 之后再执行。");
    }

    private static String feedbackUser(String basePrompt, String title, List<String> errors,
                                       String closing) {
        StringBuilder prompt = new StringBuilder(basePrompt);
        prompt.append("\n\n").append(title).append("：\n");
        for (String error : errors) {
            prompt.append("- ").append(error).append('\n');
        }
        prompt.append(closing);
        return prompt.toString();
    }

    private static String trim(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
