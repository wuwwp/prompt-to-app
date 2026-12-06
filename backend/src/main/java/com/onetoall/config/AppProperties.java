package com.onetoall.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Admin admin, Generation generation, Edit edit,
                            Preview preview, Deploy deploy, Quota quota, Queue queue,
                            Outbox outbox, RateLimit rateLimit, InputGuard inputGuard,
                            Metrics metrics, Ai ai, Discuss discuss, Vue vue) {

    public record Jwt(String secret, long ttlSeconds, String cookieName, boolean cookieSecure) {
    }

    public record Admin(String account, String password) {
    }

    public record Generation(int maxFileRetries) {
    }

    /**
     * 编辑工具循环的硬上限：步数、总时长与观察结果大小。
     * 这些值都可以调，但都要有上限，否则模型可以靠反复读文件把上下文撑爆。
     */
    public record Edit(int maxSteps, int maxSeconds, int maxReadChars, int maxWriteChars,
                       int maxSearchResults, int maxObservationChars, int maxTranscriptChars,
                       int searchContextLines) {

        public static Edit defaults(int maxSteps, int maxSeconds) {
            return new Edit(maxSteps, maxSeconds, 40_000, 200_000, 20, 20_000, 24_000, 2);
        }
    }

    public record Preview(int port, String address, String baseUrl) {
    }

    /**
     * 配额按 token 折算积分：1 积分 = tokensPerPoint 个 token；新建账户赠送 initialPoints。
     * 生成前按任务类型预扣，成功后按实际 token 结算，失败或取消全额退还。
     */
    public record Quota(int initialPoints, int dailyLimit, int tokensPerPoint,
                        int generateReserve, int editReserve, int discussReserve) {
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

    /**
     * 模型配置只接受已确认的模型：第一项是主模型，其余按顺序作为固定降级链。
     * 启动时校验名单，写错名字直接失败，避免线上才发现。
     */
    public record Ai(List<String> models, long maxOutputTokens, double temperature,
                     int timeoutSeconds) {
    }

    /** 对话式需求梳理：带上最近几条消息；输入长度统一由 InputGuard 控制。 */
    public record Discuss(int historyLimit) {
    }

    /**
     * Vue 产物：固定模板、构建超时与工具循环预算。
     * 首次生成和构建失败修复分开配置：修复要读文件、改多处、再自查，给的时间比普通编辑长。
     */
    public record Vue(String templateDir, int buildTimeoutSeconds, boolean enabled,
                      int generationSteps, int generationSeconds,
                      int repairSteps, int repairSeconds) {

        public static Vue defaults(String templateDir, boolean enabled) {
            return new Vue(templateDir, 180, enabled, 24, 600, 12, 300);
        }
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
