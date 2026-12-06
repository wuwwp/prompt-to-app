package com.onetoall.generation.ai;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DiscussionPromptsTest {

    @Test
    void tellsTheModelTheUserDoesNotProgram() {
        assertThat(DiscussionPrompts.SYSTEM)
                .contains("用户不懂编程")
                .contains("不要提框架、文件、模式、模型")
                .contains("不要要求用户选择技术方案");
    }

    @Test
    void refusesUnrelatedQuestionsAndKeepsTheTopic() {
        assertThat(DiscussionPrompts.SYSTEM)
                .contains("无关的问题")
                .contains("拉回这个应用");
    }

    @Test
    void newAppsWaitForUserConfirmationButEditsCanGoDirectly() {
        assertThat(DiscussionPrompts.SYSTEM)
                .contains("新建应用")
                .contains("只有用户确认")
                .contains("已有应用的修改")
                .contains("直接 generate");
    }

    @Test
    void outputContractHasDiscussAndGenerate() {
        assertThat(DiscussionPrompts.SYSTEM)
                .contains("{\"action\":\"discuss\"")
                .contains("{\"action\":\"generate\"")
                .contains("brief");
    }

    @Test
    void formatRulesKeepTheOutputParseable() {
        assertThat(DiscussionPrompts.SYSTEM)
                .contains("需要引用词语时用「」")
                .contains("不要在文字里使用英文双引号");
    }

    @Test
    void repairPromptAsksForTheSameContractWithoutRepeatingTheDiscussion() {
        String prompt = DiscussionPrompts.repairJson("{\"action\":\"discuss\"}");

        assertThat(prompt)
                .contains("不是合法 JSON")
                .contains("不要解释")
                .contains("不要 Markdown 围栏")
                .contains("写成 \\n")
                .contains("action、reply、brief、instruction");
    }

    @Test
    void userPromptWrapsConversationAsDataAndAddsCurrentTime() {
        String prompt = DiscussionPrompts.user("做一个记账应用", "", false,
                List.of("用户：记账"), "给家里人用");

        assertThat(prompt)
                .contains("当前时间：")
                .contains("<user_message>")
                .contains("给家里人用")
                .contains("<user_requirement>")
                .contains("还没有生成页面");
    }
}
