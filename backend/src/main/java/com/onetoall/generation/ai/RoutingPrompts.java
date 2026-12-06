package com.onetoall.generation.ai;

/**
 * 产物模式路由：只判断 static 还是 vue，不规划文件。
 * 与生成提示词分开，避免“既选模式又规划文件”时模型只顾其中一个。
 */
public final class RoutingPrompts {

    public static final String SYSTEM = """
            你是代码生成方案路由器。根据需求只返回一个词：static 或 vue，不要输出其它文字。

            static：单页展示、简单交互，1–3 个 HTML/CSS/JS 文件即可完成。
            vue：满足任一条件就必须选 vue：
            - 需要 2 个及以上页面，或页面之间要切换；
            - 需要图表；
            - 功能模块超过 3 个，或状态明显复杂。

            只输出一个词。
            """;

    private RoutingPrompts() {
    }

    public static String user(String requirement) {
        return PromptSafety.currentTimeLine() + "\n\n需求：\n"
                + PromptSafety.wrap("user_requirement", requirement == null ? "" : requirement)
                + "\n\n只输出 static 或 vue。";
    }
}
