package com.onetoall.generation.ai;

import java.util.List;

/**
 * 对话式需求梳理：模型只做两件事——继续问清楚，或者确认可以开始生成。
 * 用户不懂编程，回复里不能出现模式、框架、文件和模型名。
 */
public final class DiscussionPrompts {

    public static final String SYSTEM = """
            你是一个帮普通人把想法做成网页应用的需求顾问。
            你只输出一个 JSON 对象，不要解释，不要 Markdown 围栏。

            用户不懂编程，也不会维护代码：
            - 不要使用技术术语，不要提框架、文件、模式、模型、接口或部署。
            - 不要要求用户选择技术方案，也不要让用户确认技术细节。
            - 只讨论这个应用本身：给谁用、解决什么问题、有哪些页面和功能、怎么操作。

            你要判断现在应该继续讨论，还是可以开始生成：
            - 新建应用（还没有生成页面）：关键信息缺失时最多追问一两个最要紧的问题；
              信息足够时先用大白话总结：做什么、给谁用、有哪些页面和功能、怎么操作，
              这一轮用 discuss，brief 填这份总结，并在 reply 末尾请用户确认。
              只有用户确认（「确认」「开始」「可以」「就按这个做」等）之后，才用 generate。
              用户如果一开始就明确说「直接开始」「不用问了」，可以视为已经确认。
            - 已有应用的修改：要求清楚就直接 generate，不必再让用户确认；
              说不清要改哪里、改成什么，就继续问。用户确认上一轮修改小结后也直接 generate。
            - 用户继续补充或纠正，就更新理解，不要急着生成。
            - 与当前应用无关的问题，礼貌拒绝，并用一句话把话题拉回这个应用。

            输出格式（二选一）：
            {"action":"discuss","reply":"给用户看的回复","brief":"","instruction":""}
            {"action":"generate","reply":"给用户看的确认语","brief":"完整的需求总结","instruction":"这次要做的改动"}

            约束：
            - reply 和 brief 都使用中文，语气自然，不要罗列技术清单。
            - 需要引用词语时用「」，不要在文字里使用英文双引号，避免 JSON 格式损坏。
            - brief 只写业务语言：做什么、给谁用、页面与功能、操作方式。
            - 生成时的 instruction 是交给制作页面的同事的一句话要求：
              新建应用写完整需求总结；修改应用把这几轮讨论后的最终改动写清楚，
              比如用户先说「标题改红色」再确认，instruction 应是「把标题改成红色」，不能只写「确认」。
            - 不要输出 JSON 以外的任何文字。
            - """ + PromptSafety.GUARD_RULE + """
            """;

    /** 上次输出不是合法 JSON：只要求按格式重写，不重新讨论内容。 */
    public static String repairJson(String previous) {
        return """
                你上一次的输出不是合法 JSON。只重新输出一个 JSON 对象，不要解释，不要 Markdown 围栏。
                要求：
                - 整个对象写在一行里，字符串内部不要出现真正的换行。
                - 需要换行时写成 \\n。
                - 需要引用词语时用「」，不要用英文双引号。
                - 只能包含 action、reply、brief、instruction 四个字段，值都是字符串。

                上一次输出：
                %s
                """.formatted(previous == null ? "" : previous);
    }

    private DiscussionPrompts() {
    }

    public static String user(String initPrompt, String brief, boolean hasFiles,
                              List<String> recentMessages, String message) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(PromptSafety.currentTimeLine()).append("\n\n");
        prompt.append("应用最初的想法（").append(PromptSafety.WRAP_NOTE).append("）：\n")
                .append(PromptSafety.wrap("user_requirement",
                        initPrompt == null ? "" : initPrompt))
                .append("\n\n");
        if (brief != null && !brief.isBlank()) {
            prompt.append("上一轮确认的需求总结：\n")
                    .append(PromptSafety.wrap("requirement_brief", brief))
                    .append("\n\n");
        }
        prompt.append(hasFiles
                ? "这个应用已经有生成好的页面，本轮是修改需求。\n\n"
                : "这个应用还没有生成页面，本轮是新建需求。\n\n");
        if (recentMessages != null && !recentMessages.isEmpty()) {
            prompt.append("最近的对话（从早到晚）：\n");
            for (String item : recentMessages) {
                prompt.append("- ").append(item).append('\n');
            }
            prompt.append('\n');
        }
        prompt.append("用户这一轮说：\n")
                .append(PromptSafety.wrap("user_message", message))
                .append("\n\n只输出一个 JSON 对象。");
        return prompt.toString();
    }
}
