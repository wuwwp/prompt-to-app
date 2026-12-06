package com.onetoall.generation.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * @deps/ 是模型查第三方 API 的唯一事实来源：读到的必须是这个版本真实的类型声明。
 */
class DependencyDocsTest {

    @TempDir
    Path nodeModules;

    private DependencyDocs docs() {
        return new DependencyDocs(nodeModules, 40_000, 20, 2);
    }

    @Test
    void readsTypeDeclarationsThroughTheDepsPrefix() throws IOException {
        write("@arco-design/web-vue/es/icon/index.d.ts", "export { default as IconEdit } from './edit';");

        assertThat(docs().read("@deps/@arco-design/web-vue/es/icon/index.d.ts"))
                .contains("IconEdit");
    }

    @Test
    void searchReportsFileAndLineSoTheModelCanReadTheDeclaration() throws IOException {
        write("@arco-design/web-vue/es/table/interface.d.ts",
                "export interface TableColumnData {\n  dataIndex?: string;\n  title?: string;\n}");
        write("@arco-design/web-vue/es/icon/index.d.ts", "export { default as IconEdit } from './edit';");

        assertThat(docs().search("TableColumnData", "@deps/@arco-design/web-vue/es"))
                .contains("@deps/@arco-design/web-vue/es/table/interface.d.ts:1:")
                .contains("dataIndex");
    }

    @Test
    void searchCanBeScopedToAPackageInsteadOfTheWholeTree() throws IOException {
        write("@arco-design/web-vue/es/icon/index.d.ts", "export { default as IconEdit } from './edit';");
        write("echarts/types/dist/echarts.d.ts", "export declare function init(el: HTMLElement): ECharts;");

        assertThat(docs().search("IconEdit", "@deps/@arco-design/web-vue"))
                .contains("IconEdit")
                .doesNotContain("echarts");
    }

    @Test
    void refusesPathsThatEscapeInstalledPackages() {
        assertThat(docs().read("@deps/../../etc/passwd")).contains("路径不允许穿越");
    }

    @Test
    void reportsWhenTheProjectHasNoInstalledDependencies() {
        DependencyDocs missing = new DependencyDocs(nodeModules.resolve("nope"), 40_000, 20, 2);

        assertThat(missing.available()).isFalse();
        assertThat(missing.search("IconEdit", "@deps")).contains("没有可查的依赖声明");
    }

    private void write(String path, String content) throws IOException {
        Path target = nodeModules.resolve(path);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }
}
