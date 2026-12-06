package com.onetoall.generation.vue;

import com.onetoall.support.TestAppProperties;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class VueBuildServiceTest {

    @Test
    void buildsSourceFilesIntoPreviewableDistAndKeepsSources() {
        Path template = Path.of("vue-template").toAbsolutePath();
        assumeTrue(Files.isDirectory(template.resolve("node_modules")),
                "Vue 模板依赖未安装，跳过构建测试");

        VueBuildService service = new VueBuildService(
                TestAppProperties.withVue(true, template.toString()));
        Map<String, String> sources = Map.of(
                "src/App.vue", """
                        <script setup lang="ts">
                        </script>

                        <template>
                          <router-view />
                        </template>
                        """,
                "src/router/index.ts", """
                        import { createRouter, createWebHashHistory } from 'vue-router'
                        import Home from '../views/Home.vue'

                        const router = createRouter({
                          history: createWebHashHistory(),
                          routes: [{ path: '/', component: Home }],
                        })

                        export default router
                        """,
                "src/views/Home.vue", """
                        <script setup lang="ts">
                        const title: string = '你好'
                        </script>

                        <template>
                          <h1>{{ title }}</h1>
                        </template>
                        """);

        VueBuildService.BuildResult result = service.build(sources);

        assertThat(result.dist()).containsKey("index.html");
        assertThat(result.dist().keySet()).anyMatch(path -> path.startsWith("assets/"));
        assertThat(result.sources()).containsKeys(
                "source/src/App.vue",
                "source/src/main.ts",
                "source/src/router/index.ts",
                "source/src/views/Home.vue",
                "source/package.json",
                "source/vite.config.ts");
        assertThat(result.dist().get("index.html")).contains("./assets/");
    }
}
