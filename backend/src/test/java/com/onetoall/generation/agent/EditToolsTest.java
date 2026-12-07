package com.onetoall.generation.agent;

import com.onetoall.generation.ai.ModelGateway;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 工具声明就是模型看到的契约：顺序、可见性和适用范围都不能悄悄变。
 */
class EditToolsTest {

    private static List<String> names(boolean withCheck) {
        return EditTools.descriptors(withCheck).stream().map(ModelGateway.ToolDescriptor::name).toList();
    }

    @Test
    void checkIsOnlyOfferedWhenThePlatformCanRunTypecheck() {
        assertThat(names(false)).doesNotContain("check");
        assertThat(names(true)).contains("check");
    }

    @Test
    void planComesFirstAndFinishLast() {
        List<String> names = names(true);

        assertThat(names.get(0)).isEqualTo("plan");
        assertThat(names.get(names.size() - 1)).isEqualTo("finish");
        assertThat(names.indexOf("check")).isLessThan(names.indexOf("finish"));
    }

    @Test
    void checkCoversTheWholeProjectBecauseThatIsWhatActuallyRuns() {
        assertThat(EditTools.descriptors(true)).anySatisfy(tool -> {
            if (tool.name().equals("check")) {
                assertThat(tool.description()).contains("整个工程");
            }
        });
    }

    @Test
    void readFilePointsAtDependencyTypings() {
        assertThat(EditTools.descriptors(false))
                .filteredOn(tool -> tool.name().equals("read_file"))
                .singleElement()
                .extracting(ModelGateway.ToolDescriptor::description)
                .asString()
                .contains("@deps");
    }
}
