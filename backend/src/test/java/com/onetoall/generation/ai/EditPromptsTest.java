package com.onetoall.generation.ai;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EditPromptsTest {

    @Test
    void acceptsShortUserInstructions() {
        assertThat(EditPrompts.SYSTEM)
                .contains("改成测试成功")
                .contains("短句")
                .contains("不要要求用户补充技术细节");
    }

    @Test
    void asksTheModelToSearchOldTextAfterEditing() {
        assertThat(EditPrompts.SYSTEM)
                .contains("search 一下旧文字")
                .contains("打字机")
                .contains("页脚")
                .contains("只改选中元素本身");
    }
}
