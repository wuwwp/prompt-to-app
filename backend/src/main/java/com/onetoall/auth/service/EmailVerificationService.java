package com.onetoall.auth.service;

import com.onetoall.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {
    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final Duration SEND_INTERVAL = Duration.ofSeconds(60);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;
    private final JavaMailSender mailSender;
    @Value("${spring.mail.username:}")
    private String sender;

    public void send(String rawEmail) {
        String email = normalize(rawEmail);
        String key = key(email);
        if (Boolean.TRUE.equals(redis.hasKey(key + ":cooldown"))) {
            throw new BusinessException(HttpStatus.TOO_MANY_REQUESTS, "VERIFICATION_TOO_FREQUENT", "验证码发送过于频繁，请稍后再试");
        }
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        redis.opsForValue().set(key, digest(code), CODE_TTL);
        redis.opsForValue().set(key + ":cooldown", "1", SEND_INTERVAL);
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            if (StringUtils.hasText(sender)) {
                message.setFrom(sender);
            }
            message.setTo(email);
            message.setSubject("OneToAll 注册验证码");
            message.setText("你的验证码是 " + code + "，10 分钟内有效。若非本人操作请忽略此邮件。");
            mailSender.send(message);
        } catch (RuntimeException ex) {
            log.warn("verification mail send failed, recipient={}", email, ex);
            redis.delete(key);
            redis.delete(key + ":cooldown");
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "MAIL_UNAVAILABLE", "验证码发送失败，请稍后重试");
        }
    }

    public void consume(String rawEmail, String code) {
        String email = normalize(rawEmail);
        String expected = redis.opsForValue().get(key(email));
        if (!StringUtils.hasText(expected) || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                digest(code).getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "VERIFICATION_INVALID", "验证码错误或已过期");
        }
        redis.delete(key(email));
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String key(String email) {
        return "onetoall:auth:email:" + digest(email);
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
