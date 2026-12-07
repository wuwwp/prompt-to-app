package com.onetoall.generation.ai;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 同一份 SYSTEM 同时用于首次生成与修复：每轮才做的事（先 plan、按错误修）必须留在 user 消息里。
 * 工具清单也不写进提示词——写死了就会和真实声明打架。
 */
class VueProjectPromptsTest {

    @Test
    void systemLeavesTheToolListToTheDeclarations() {
        assertThat(VueProjectPrompts.SYSTEM)
                .doesNotContain("plan、list_files", "write_files、check");
    }

    @Test
    void systemDoesNotTellRepairRoundsToPlanFirst() {
        assertThat(VueProjectPrompts.SYSTEM).doesNotContain("第一步必须调用 plan");
    }

    @Test
    void firstGenerationAsksForThePlanBeforeWritingFiles() {
        String prompt = VueProjectPrompts.user("旅行计划", Set.of("src/main.ts", "src/App.vue"));

        assertThat(prompt).contains("第一步必须调用 plan", "写完 plan 之前不要写文件", "最后调用 finish");
    }

    @Test
    void repairAsksToFixTheReportedErrorsInsteadOfPlanning() {
        String prompt = VueProjectPrompts.repairUser("旅行计划", List.of("src/views/Home.vue:3:1 TS2322"));

        assertThat(prompt).doesNotContain("第一步必须调用 plan");
        assertThat(prompt).contains("@deps/", "src/views/Home.vue:3:1 TS2322");
    }

    @Test
    void checkScopeInThePromptMatchesTheToolDescription() {
        assertThat(VueProjectPrompts.SYSTEM).contains("check 会在整个工程的源码上");
    }
}
