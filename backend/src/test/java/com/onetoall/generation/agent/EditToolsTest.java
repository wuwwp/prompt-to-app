package com.onetoall.generation.agent;

import com.onetoall.generation.ai.ModelGateway;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工具声明就是模型看到的契约：哪些工具在、按什么顺序、说明里怎么描述范围，都不能悄悄变。
 */
class EditToolsTest {

    private static List<ModelGateway.ToolDescriptor> tools(boolean withCheck, boolean withPlan) {
        return EditTools.descriptors(withCheck, withPlan);
    }

    private static List<String> names(boolean withCheck, boolean withPlan) {
        return tools(withCheck, withPlan).stream().map(ModelGateway.ToolDescriptor::name).toList();
    }

    private static String description(boolean withCheck, boolean withPlan, String name) {
        return tools(withCheck, withPlan).stream()
                .filter(tool -> tool.name().equals(name))
                .findFirst()
                .orElseThrow()
                .description();
    }

    @Test
    void checkIsOnlyOfferedWhenThePlatformCanRunTypecheck() {
        assertThat(names(false, false)).doesNotContain("check");
        assertThat(names(true, false)).contains("check");
    }

    @Test
    void firstGenerationPutsPlanFirstAndFinishLast() {
        List<String> names = names(true, true);

        assertThat(names.get(0)).isEqualTo("plan");
        assertThat(names.get(names.size() - 1)).isEqualTo("finish");
        assertThat(names.indexOf("check")).isLessThan(names.indexOf("finish"));
    }

    @Test
    void editLoopsSitWithoutPlanBecausePlanningIsFirstGenerationOnly() {
        List<String> names = names(true, false);

        assertThat(names).doesNotContain("plan");
        assertThat(names.get(0)).isEqualTo("list_files");
        assertThat(names.get(names.size() - 1)).isEqualTo("finish");
    }

    @Test
    void checkCoversTheWholeProjectBecauseThatIsWhatActuallyRuns() {
        assertThat(description(true, false, "check")).contains("整个工程");
    }

    @Test
    void readFilePointsAtDependencyTypings() {
        assertThat(description(false, false, "read_file")).contains("@deps");
    }
}
