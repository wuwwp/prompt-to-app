package com.onetoall.generation.vue;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BuildDiagnosticsTest {

    @Test
    void collapsesTheSameRootCauseIntoOneDiagnostic() {
        String log = """
                src/views/Home.vue:12:5 - error TS2322: Type 'string' is not assignable to type 'number'.
                src/views/Home.vue:40:5 - error TS2322: Type 'string' is not assignable to type 'number'.
                """;

        List<String> errors = BuildDiagnostics.normalize(log);

        assertThat(errors).hasSize(1);
        assertThat(errors.getFirst())
                .contains("src/views/Home.vue:12:5")
                .contains("TS2322")
                .contains("出现 2 次")
                .contains("提示：");
    }

    @Test
    void parsesTscAndEsbuildFormats() {
        String log = """
                src/router/index.ts(3,15): error TS2307: Cannot find module '../views/Missing.vue'.
                src/App.vue:10:20: ERROR: Expected identifier but found "}"
                """;

        List<BuildDiagnostics.Diagnostic> diagnostics = BuildDiagnostics.parse(log);

        assertThat(diagnostics).hasSize(2);
        assertThat(diagnostics.get(0).file()).isEqualTo("src/router/index.ts");
        assertThat(diagnostics.get(0).line()).isEqualTo(3);
        assertThat(diagnostics.get(0).column()).isEqualTo(15);
        assertThat(diagnostics.get(1).code()).isEqualTo("ESBUILD");
    }

    @Test
    void parsesRollupResolveFailuresWithTheImportingFile() {
        List<BuildDiagnostics.Diagnostic> diagnostics = BuildDiagnostics.parse("""
                [vite]: Rollup failed to resolve import "@/views/Home.vue" from "src/router/index.ts".
                This is most likely unintended because it can break your application at runtime.
                """);

        assertThat(diagnostics).hasSize(1);
        assertThat(diagnostics.getFirst().file()).isEqualTo("src/router/index.ts");
        assertThat(diagnostics.getFirst().message()).contains("@/views/Home.vue");
        assertThat(diagnostics.getFirst().code()).isEqualTo("VITE_RESOLVE");
    }

    @Test
    void dropsNoiseFromDependenciesAndKeepsModelFiles() {
        String log = """
                node_modules/@arco-design/web-vue/es/button/index.d.ts:1:1 - error TS2322: nope
                src/views/Home.vue:7:9 - error TS2339: Property 'x' does not exist on type 'Y'.
                """;

        List<BuildDiagnostics.Diagnostic> diagnostics = BuildDiagnostics.parse(log);

        assertThat(diagnostics).hasSize(1);
        assertThat(diagnostics.getFirst().file()).isEqualTo("src/views/Home.vue");
    }

    @Test
    void fallsBackToTheRawTailWhenNothingCanBeParsed() {
        String log = "some unexpected tool chain failure\nwith details";

        assertThat(BuildDiagnostics.normalize(log)).containsExactly(log);
        assertThat(BuildDiagnostics.normalize("")).isEmpty();
    }

    @Test
    void capsTheNumberOfDiagnostics() {
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            log.append("src/views/Page").append(i)
                    .append(".vue:1:1 - error TS2304: Cannot find name 'x").append(i)
                    .append("'.\n");
        }

        assertThat(BuildDiagnostics.normalize(log.toString())).hasSize(20);
    }
}
