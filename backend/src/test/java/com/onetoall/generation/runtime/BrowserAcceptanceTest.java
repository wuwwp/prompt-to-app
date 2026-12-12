package com.onetoall.generation.runtime;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

class BrowserAcceptanceTest {
    private final BrowserAcceptance browser = new BrowserAcceptance(null, new ObjectMapper());

    @Test
    void keepsLiteralExpectedValuesAndRefusesChecksWithoutPositiveEvidence() {
        var plan = browser.parse("""
                {"checks":[{"requirement":"显示小数结果","steps":[
                  {"action":"fill","by":"id","target":"width","value":"7.5"},
                  {"action":"expect_text","by":"id","target":"area","value":"30"}
                ]},{"requirement":"显示用户输入","steps":[
                  {"action":"click","by":"text","target":"计算"},
                  {"action":"expect_hidden","by":"text","target":"错误"}
                ]}]}
                """, "显示小数结果，显示用户输入");
        assertThat(plan.getFirst().steps()).hasSize(2);
        assertThat(plan.getFirst().steps().getLast().value()).isEqualTo("30");
        assertThat(plan.getLast().steps()).isEmpty();
    }

    @Test
    void arbitraryExecutionAndSelectorSyntaxRemainUnverified() {
        var plan = browser.parse("""
                {"checks":[{"requirement":"脚本","steps":[{"action":"evaluate","value":"1+1"}]},
                {"requirement":"选择器","steps":[{"action":"expect_visible","by":"id","target":"main button"}]},
                {"requirement":"模型自行加的要求","steps":[{"action":"expect_visible","by":"id","target":"button"}]}]}
                """, "脚本，选择器");
        assertThat(plan).hasSize(2);
        assertThat(plan).allSatisfy(scenario -> {
            assertThat(scenario.steps()).isEmpty();
            assertThat(scenario.unverified()).contains("无法执行");
        });
    }

    @Test
    void repeatChecksMustSetUpAndObserveBothActionsInOneScenario() {
        var plan = browser.parse("""
                {"checks":[{"requirement":"修改输入后再次点击","steps":[
                  {"action":"fill","by":"id","target":"width","value":"7.5"},
                  {"action":"click","by":"id","target":"calculate"},
                  {"action":"expect_text","by":"id","target":"area","value":"30"}
                ]}]}
                """, "填写宽和高，修改输入后再次点击");
        assertThat(plan.getFirst().steps()).isEmpty();
        assertThat(plan.getFirst().unverified()).contains("核对两次");
        assertThat(plan.getFirst().invalidPlan()).isTrue();
    }

    @Test
    void inputLabelCannotBeVerifiedUsingPlaceholderText() {
        var plan = browser.parse("""
                {"checks":[{"requirement":"输入框标签叫「金额」","steps":[
                  {"action":"expect_text","by":"text","target":"请输入金额","value":"请输入金额"}
                ]},{"requirement":"输入框标签叫「金额」","steps":[
                  {"action":"expect_visible","by":"label","target":"金额"}
                ]}]}
                """, "输入框标签叫「金额」");
        assertThat(plan.getFirst().invalidPlan()).isTrue();
        assertThat(plan.getFirst().steps()).isEmpty();
        assertThat(plan.getLast().invalidPlan()).isFalse();
        assertThat(plan.getLast().steps()).hasSize(1);
    }

    @Test
    void dynamicResultsMustBeProducedBeforeTheyAreAsserted() {
        var plan = browser.parse("""
                {"checks":[{"requirement":"每行有一个归还按钮","steps":[
                  {"action":"expect_visible","by":"text","target":"归还 测试器材"}
                ]}]}
                """, "每行有一个归还按钮");
        assertThat(plan.getFirst().invalidPlan()).isTrue();
        assertThat(plan.getFirst().steps()).isEmpty();
        assertThat(plan.getFirst().unverified()).contains("产生数据");
    }

    @Test
    void missingPlaceholderFallsBackOnlyToTheUniqueVisibleControl() {
        Page page = mock(Page.class);
        Locator placeholder = mock(Locator.class);
        Locator label = mock(Locator.class);
        Locator controls = mock(Locator.class);
        when(page.getByPlaceholder(eq("请输入器材名称"), any(Page.GetByPlaceholderOptions.class)))
                .thenReturn(placeholder);
        when(placeholder.count()).thenReturn(0);
        when(page.getByLabel(eq("请输入器材名称"), any(Page.GetByLabelOptions.class))).thenReturn(label);
        when(label.count()).thenReturn(0);
        when(page.locator("input:visible, textarea:visible, select:visible")).thenReturn(controls);
        when(controls.count()).thenReturn(1);

        var resolved = browser.locator(page,
                new BrowserAcceptance.Step("fill", "placeholder", "请输入器材名称", "测试相机"));

        assertThat(resolved).isSameAs(controls);
    }

    @Test
    void missingPlaceholderDoesNotGuessAmongMultipleControls() {
        Page page = mock(Page.class);
        Locator placeholder = mock(Locator.class);
        Locator label = mock(Locator.class);
        Locator controls = mock(Locator.class);
        when(page.getByPlaceholder(eq("请输入器材名称"), any(Page.GetByPlaceholderOptions.class)))
                .thenReturn(placeholder);
        when(placeholder.count()).thenReturn(0);
        when(page.getByLabel(eq("请输入器材名称"), any(Page.GetByLabelOptions.class))).thenReturn(label);
        when(label.count()).thenReturn(0);
        when(page.locator("input:visible, textarea:visible, select:visible")).thenReturn(controls);
        when(controls.count()).thenReturn(2);

        var resolved = browser.locator(page,
                new BrowserAcceptance.Step("fill", "placeholder", "请输入器材名称", "测试相机"));

        assertThat(resolved).isSameAs(placeholder);
    }
}
