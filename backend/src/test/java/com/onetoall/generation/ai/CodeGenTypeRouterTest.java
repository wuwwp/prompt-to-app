package com.onetoall.generation.ai;

import com.onetoall.app.entity.App;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CodeGenTypeRouterTest {

    @Test
    void routesMultiPageAppsToVue() {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.complete(anyString(), anyString(), any()))
                .thenReturn(new ModelGateway.ModelReply("vue", 3, 1));
        CodeGenTypeRouter router = new CodeGenTypeRouter(gateway);

        assertThat(router.route("三个页面加图表").mode()).isEqualTo(App.GEN_TYPE_VUE);
    }

    @Test
    void defaultsToStaticWhenTheModelDoesNotAnswerWithAMode() {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.complete(anyString(), anyString(), any()))
                .thenReturn(new ModelGateway.ModelReply("我不确定", 3, 1));
        CodeGenTypeRouter router = new CodeGenTypeRouter(gateway);

        assertThat(router.route("做一个待办清单").mode()).isEqualTo(App.GEN_TYPE_STATIC);
    }

    @Test
    void keepsTokensAndModelForAccounting() {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.complete(anyString(), anyString(), any()))
                .thenReturn(new ModelGateway.ModelReply("static", 11, 2, "qwen3.7-flash", false));
        CodeGenTypeRouter router = new CodeGenTypeRouter(gateway);

        CodeGenTypeRouter.Route route = router.route("一个展示页");

        assertThat(route.promptTokens()).isEqualTo(11);
        assertThat(route.completionTokens()).isEqualTo(2);
        assertThat(route.model()).isEqualTo("qwen3.7-flash");
    }
}
