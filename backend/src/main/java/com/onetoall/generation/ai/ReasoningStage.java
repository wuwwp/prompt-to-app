package com.onetoall.generation.ai;

/**
 * 一次模型调用属于哪个阶段，决定思考强度。
 * 讨论和修复要想清楚；规划只需要轻量判断；生成代码不需要思考，思考 token 也计费。
 */
public enum ReasoningStage {

    DISCUSSION("medium"),
    PLAN("low"),
    GENERATE("none"),
    VERIFY("none"),
    REPAIR("medium");

    private final String effort;

    ReasoningStage(String effort) {
        this.effort = effort;
    }

    public String effort() {
        return effort;
    }

    public boolean thinkingEnabled() {
        return !"none".equals(effort);
    }
}
