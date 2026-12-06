package com.onetoall.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Admin admin, Generation generation, Edit edit,
                            Preview preview, Deploy deploy, Quota quota, Queue queue,
                            Outbox outbox, RateLimit rateLimit, InputGuard inputGuard,
                            Metrics metrics) {

    public record Jwt(String secret, long ttlSeconds, String cookieName, boolean cookieSecure) {
    }

    public record Admin(String account, String password) {
    }

    public record Generation(int maxFileRetries, int timeoutSeconds) {
    }

    /** 编辑工具循环的硬上限：步数与总时长，防止模型反复读文件或跑飞。 */
    public record Edit(int maxSteps, int maxSeconds) {
    }

    public record Preview(int port, String address, String baseUrl) {
    }

    /**
     * 配额按 token 折算积分：1 积分 = tokensPerPoint 个 token；新建账户赠送 initialPoints。
     * 生成前按任务类型预扣，成功后按实际 token 结算，失败或取消全额退还。
     */
    public record Quota(int initialPoints, int dailyLimit, int tokensPerPoint,
                        int generateReserve, int editReserve) {
    }

    /**
     * 后台任务队列：消费并发、失联与排队超时阈值，以及失败后的重试次数与延迟。
     */
    public record Queue(long staleSeconds, int retryMaxAttempts,
                        long retryTtlSeconds, long queuedTimeoutSeconds) {
    }

    /** 本地消息表：每批数量、发送失败的退避上限与已发送记录的保留时长。 */
    public record Outbox(int batchSize, int maxBackoffSeconds, int retainHours) {
    }

    /**
     * 按接口分组的滑动窗口限流。键由“用户 + 接口组”组成，未登录请求按 IP。
     * 规则名对应控制器上的 @RateLimit("task")。
     */
    public record RateLimit(boolean enabled, Map<String, Rule> rules) {

        public record Rule(int limit, long windowSeconds) {
        }
    }

    /** 输入防护：只做长度上限；不维护注入词表，安全由模型能力边界与数据隔离保证。 */
    public record InputGuard(int maxChars) {
    }

    /** 业务看板的成本估算：单价单位为元 / 千 token，按服务商价目表配置。 */
    public record Metrics(BigDecimal inputPricePer1k, BigDecimal outputPricePer1k) {
    }

    /** 部署产物写到独立目录，由预览服务按 /apps/{key}/ 提供访问。 */
    public record Deploy(String root, String baseUrl) {

        public java.nio.file.Path resolvedRoot() {
            return java.nio.file.Paths.get(root).toAbsolutePath().normalize();
        }

        /** 没配部署域名时沿用预览源，两者本来就该是同一个独立源。 */
        public String resolvedBaseUrl(String previewBaseUrl) {
            String base = org.springframework.util.StringUtils.hasText(baseUrl)
                    ? baseUrl : previewBaseUrl;
            if (!org.springframework.util.StringUtils.hasText(base)) {
                return "";
            }
            return org.springframework.util.StringUtils.trimTrailingCharacter(
                    base.trim(), '/');
        }
    }
}
