package com.onetoall.support;

import com.onetoall.config.AppProperties;

/** 测试用的配置基线，避免每个测试类重复拼六个参数。 */
public final class TestAppProperties {

    private TestAppProperties() {
    }

    public static AppProperties defaults() {
        return new AppProperties(
                new AppProperties.Jwt("secret", 3600, "token", false),
                new AppProperties.Admin("", ""),
                new AppProperties.Generation(2, 180),
                new AppProperties.Edit(12, 120),
                new AppProperties.Preview(8081, "127.0.0.1", "http://127.0.0.1:8081"),
                new AppProperties.Deploy("./data/deploy-test", "http://127.0.0.1:8081"),
                new AppProperties.Quota(500, 20, 1000, 30, 20),
                new AppProperties.Queue(120, 3, 15, 1800),
                new AppProperties.Outbox(20, 60, 24));
    }

    public static AppProperties withJwtSecret(String secret) {
        AppProperties base = defaults();
        return new AppProperties(new AppProperties.Jwt(secret, 3600, "token", false),
                base.admin(), base.generation(), base.edit(), base.preview(), base.deploy(),
                base.quota(), base.queue(), base.outbox());
    }

    public static AppProperties withEdit(int maxSteps, int maxSeconds) {
        AppProperties base = defaults();
        return new AppProperties(base.jwt(), base.admin(), base.generation(),
                new AppProperties.Edit(maxSteps, maxSeconds), base.preview(), base.deploy(),
                base.quota(), base.queue(), base.outbox());
    }

    public static AppProperties withDeployRoot(String root) {
        AppProperties base = defaults();
        return new AppProperties(base.jwt(), base.admin(), base.generation(), base.edit(),
                base.preview(), new AppProperties.Deploy(root, "http://deploy.test"),
                base.quota(), base.queue(), base.outbox());
    }
}
