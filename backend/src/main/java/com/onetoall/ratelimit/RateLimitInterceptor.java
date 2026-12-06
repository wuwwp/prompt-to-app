package com.onetoall.ratelimit;

import com.onetoall.common.security.SecurityUtils;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.config.AppProperties;
import com.onetoall.metrics.OperationMetrics;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;
import java.util.UUID;

/**
 * Redis 滑动窗口：用一张“最近一次窗口内的请求时间表”计数，窗口边界不会像令牌桶那样攒令牌后突刺。
 * Redis 不可用时放行并记日志——限流是保护措施，不能反过来让主站不可用；成本仍由配额兜底。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private static final RedisScript<Long> SLIDING_WINDOW = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local window = tonumber(ARGV[1])
            local limit = tonumber(ARGV[2])
            local member = ARGV[3]
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            redis.call('ZREMRANGEBYSCORE', key, 0, now - window)
            local count = redis.call('ZCARD', key)
            if count < limit then
              redis.call('ZADD', key, now, member)
              redis.call('PEXPIRE', key, window)
              return 0
            end
            local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
            local wait = tonumber(oldest[2]) + window - now
            if wait < 1000 then wait = 1000 end
            return math.ceil(wait / 1000)
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final AppProperties properties;
    private final OperationMetrics metrics;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RateLimit annotation = method.getMethodAnnotation(RateLimit.class);
        if (annotation == null) {
            return true;
        }
        AppProperties.RateLimit config = properties.rateLimit();
        if (config == null || !config.enabled()) {
            return true;
        }
        AppProperties.RateLimit.Rule rule = config.rules() == null
                ? null : config.rules().get(annotation.value());
        if (rule == null || rule.limit() <= 0 || rule.windowSeconds() <= 0) {
            log.warn("no rate limit rule for group '{}', request allowed", annotation.value());
            return true;
        }
        long retryAfter = tryAcquire(annotation.value(), subject(request), rule);
        if (retryAfter > 0) {
            metrics.rateLimited(annotation.value());
            throw new RateLimitExceededException(annotation.value(), retryAfter);
        }
        return true;
    }

    /** @return 0 表示放行；大于 0 表示需要等待的秒数。 */
    private long tryAcquire(String group, String subject, AppProperties.RateLimit.Rule rule) {
        String key = "rate:" + group + ":" + subject;
        long windowMillis = rule.windowSeconds() * 1000;
        try {
            Long result = redisTemplate.execute(SLIDING_WINDOW, List.of(key),
                    String.valueOf(windowMillis),
                    String.valueOf(rule.limit()),
                    UUID.randomUUID().toString());
            if (result == null || result <= 0) {
                return 0;
            }
            return result;
        } catch (RuntimeException ex) {
            log.warn("rate limiter unavailable, request allowed: {}", ex.toString());
            return 0;
        }
    }

    private static String subject(HttpServletRequest request) {
        UserPrincipal user = SecurityUtils.currentOrNull();
        return user != null ? "user:" + user.id() : "ip:" + clientIp(request);
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            return forwarded.split(",")[0].trim();
        }
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr() == null ? "unknown" : request.getRemoteAddr();
    }
}
