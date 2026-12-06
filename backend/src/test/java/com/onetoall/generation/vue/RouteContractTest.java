package com.onetoall.generation.vue;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RouteContractTest {

    private static final String ROUTER = """
            import { createRouter, createWebHashHistory } from 'vue-router'
            const routes = [
              { path: '/', name: 'home', component: () => import('../views/Home.vue') },
              { path: '/detail/:id', name: 'detail', component: () => import('../views/Detail.vue') },
            ]
            export default createRouter({ history: createWebHashHistory(), routes })
            """;

    private static Map<String, String> sources(String router, String... pathAndContent) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("src/router/index.ts", router);
        for (int i = 0; i + 1 < pathAndContent.length; i += 2) {
            files.put(pathAndContent[i], pathAndContent[i + 1]);
        }
        return files;
    }

    @Test
    void readsFlatRoutesAndNames() {
        assertThat(RouteContract.routePaths(sources(ROUTER))).containsExactly("/", "/detail/:id");
        assertThat(RouteContract.check(sources(ROUTER))).isEmpty();
    }

    @Test
    void acceptsNamedNavigationAndTemplatePaths() {
        Map<String, String> files = sources(ROUTER,
                "src/views/Home.vue", """
                        <router-link :to="{ name: 'detail', params: { id: 1 } }">详情</router-link>
                        router.push({ name: 'home' })
                        router.push(`/detail/${id}`)
                        """);

        assertThat(RouteContract.check(files)).isEmpty();
    }

    @Test
    void reportsALiteralPathThatIsNotInTheRouter() {
        Map<String, String> files = sources(ROUTER,
                "src/views/Home.vue", "<script setup lang=\"ts\">\nrouter.push('/missing')\n</script>");

        assertThat(RouteContract.check(files))
                .singleElement()
                .asString()
                .contains("src/views/Home.vue:2")
                .contains("/missing")
                .contains("现有路由：/、/detail/:id");
    }

    @Test
    void reportsAnUnknownRouteName() {
        Map<String, String> files = sources(ROUTER,
                "src/views/Home.vue", "<script setup lang=\"ts\">\nrouter.push({ name: 'nope' })\n</script>");

        assertThat(RouteContract.check(files))
                .singleElement()
                .asString()
                .contains("nope")
                .contains("现有 name：home、detail");
    }

    @Test
    void checksRouterLinksWithLiteralTargets() {
        Map<String, String> files = sources(ROUTER,
                "src/views/Home.vue", "<router-link to=\"/ghost\">去看看</router-link>");

        assertThat(RouteContract.check(files))
                .singleElement()
                .asString()
                .contains("/ghost");
    }

    @Test
    void complainsWhenTheRouterIsMissing() {
        Map<String, String> files = sources("const routes = []");

        assertThat(RouteContract.check(files))
                .singleElement()
                .asString()
                .contains("没有解析到任何路由声明");
    }
}
