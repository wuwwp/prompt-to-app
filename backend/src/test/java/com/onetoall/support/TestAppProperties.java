package com.onetoall.support;

import com.onetoall.config.AppProperties;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 测试用的配置基线，避免每个测试类重复拼参数。 */
public final class TestAppProperties {

    private TestAppProperties() {
    }

    public static AppProperties defaults() {
        return new AppProperties(
                new AppProperties.Jwt("secret", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2),
                AppProperties.Edit.defaults(12, 120),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy("./data/deploy-test", "http://127.0.0.1:8081"),
                new AppProperties.Quota(500, 20, 1000, 30, 20, 3),
                new AppProperties.Queue(120, 3, 15, 1800),
                new AppProperties.Outbox(20, 60, 24),
                new AppProperties.RateLimit(true, Map.of(
                        "task", new AppProperties.RateLimit.Rule(10, 60),
                        "discuss", new AppProperties.RateLimit.Rule(20, 60),
                        "publish", new AppProperties.RateLimit.Rule(5, 60),
                        "auth", new AppProperties.RateLimit.Rule(10, 60))),
                new AppProperties.InputGuard(4000),
                new AppProperties.Metrics(new BigDecimal("0.001"), new BigDecimal("0.002")),
                new AppProperties.Ai(List.of("qwen3.8-flash", "qwen3.7-plus",
                        "qwen3.7-flash"), 131072, 0.4, 180),
                new AppProperties.Discuss(10),
                new AppProperties.Vue("./vue-template", 180, false, 24, 600));
    }

    public static AppProperties withJwtSecret(String secret) {
        AppProperties base = defaults();
        return new AppProperties(new AppProperties.Jwt(secret, 3600, "token", false),
                base.admin(), base.generation(), base.edit(), base.preview(), base.deploy(),
                base.quota(), base.queue(), base.outbox(), base.rateLimit(),
                base.inputGuard(), base.metrics(), base.ai(), base.discuss(), base.vue());
    }

    public static AppProperties withEdit(int maxSteps, int maxSeconds) {
        AppProperties base = defaults();
        return new AppProperties(base.jwt(), base.admin(), base.generation(),
                AppProperties.Edit.defaults(maxSteps, maxSeconds), base.preview(), base.deploy(),
                base.quota(), base.queue(), base.outbox(), base.rateLimit(),
                base.inputGuard(), base.metrics(), base.ai(), base.discuss(), base.vue());
    }

    public static AppProperties withAiModels(List<String> models) {
        AppProperties base = defaults();
        return new AppProperties(base.jwt(), base.admin(), base.generation(), base.edit(),
                base.preview(), base.deploy(), base.quota(), base.queue(), base.outbox(),
                base.rateLimit(), base.inputGuard(), base.metrics(),
                new AppProperties.Ai(models, 131072, 0.4, 180), base.discuss(), base.vue());
    }

    public static AppProperties withVue(boolean enabled, String templateDir) {
        AppProperties base = defaults();
        return new AppProperties(base.jwt(), base.admin(), base.generation(), base.edit(),
                base.preview(), base.deploy(), base.quota(), base.queue(), base.outbox(),
                base.rateLimit(), base.inputGuard(), base.metrics(), base.ai(), base.discuss(),
                new AppProperties.Vue(templateDir, 180, enabled, 24, 600));
    }

    public static AppProperties withDeployRoot(String root) {
        AppProperties base = defaults();
        return new AppProperties(base.jwt(), base.admin(), base.generation(), base.edit(),
                base.preview(), new AppProperties.Deploy(root, "http://deploy.test"),
                base.quota(), base.queue(), base.outbox(), base.rateLimit(),
                base.inputGuard(), base.metrics(), base.ai(), base.discuss(), base.vue());
    }
}
