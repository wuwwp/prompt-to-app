package com.onetoall.auth.security;

import com.onetoall.common.exception.BusinessException;
import com.onetoall.common.security.UserPrincipal;
import com.onetoall.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private static final String BLACKLIST_PREFIX = "jwt:blacklist:";

    private final SecretKey key;
    private final JwtParser parser;
    private final long ttlSeconds;
    private final StringRedisTemplate redis;

    public JwtService(AppProperties properties, StringRedisTemplate redis) {
        String secret = properties.jwt().secret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret 至少需要 32 字节，请在 .env.local 配置 ONETOALL_JWT_SECRET");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.parser = Jwts.parser().verifyWith(key).build();
        this.ttlSeconds = properties.jwt().ttlSeconds();
        this.redis = redis;
    }

    public String issue(UserPrincipal principal) {
        Instant now = Instant.now();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(principal.id()))
                .claim("account", principal.account())
                .claim("role", principal.role())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key)
                .compact();
    }

    public UserPrincipal parse(String token) {
        Claims claims = claims(token);
        if (isBlacklisted(claims.getId())) {
            throw BusinessException.unauthorized();
        }
        return new UserPrincipal(
                Long.valueOf(claims.getSubject()),
                claims.get("account", String.class),
                claims.get("role", String.class));
    }

    public void revoke(String token) {
        try {
            Claims claims = claims(token);
            long remainingMillis = claims.getExpiration().getTime() - System.currentTimeMillis();
            if (remainingMillis > 0) {
                redis.opsForValue().set(BLACKLIST_PREFIX + claims.getId(), "1",
                        Duration.ofMillis(remainingMillis));
            }
        } catch (JwtException | IllegalArgumentException ignored) {
            // 过期或非法令牌无需加入黑名单
        }
    }

    private Claims claims(String token) {
        return parser.parseSignedClaims(token).getPayload();
    }

    private boolean isBlacklisted(String jti) {
        return jti != null && Boolean.TRUE.equals(redis.hasKey(BLACKLIST_PREFIX + jti));
    }
}
