package com.onetoall.generation.preview;

import com.onetoall.config.AppProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * 预览地址带签名：即使知道 appId 与版本号，没有令牌也取不到内容。
 * 令牌放在路径里，页面内的相对资源请求会自动带上。
 */
@Component
public class PreviewTokenService {

    private static final Duration TTL = Duration.ofHours(2);

    private final String secret;
    private final String baseUrl;

    public PreviewTokenService(AppProperties properties) {
        this.secret = StringUtils.hasText(properties.jwt().secret())
                ? properties.jwt().secret() : "onetoall-preview";
        this.baseUrl = properties.preview().baseUrl();
    }

    public String url(Long appId, Integer versionNo) {
        return baseUrl + "/preview/" + appId + "/" + versionNo + "/" + token(appId, versionNo) + "/";
    }

    /** 跟随最新版本：编辑产出新版本后，同一个地址继续有效。 */
    public String latestUrl(Long appId) {
        return baseUrl + "/preview/" + appId + "/latest/" + latestToken(appId) + "/";
    }

    public String token(Long appId, Integer versionNo) {
        return sign(appId + ":" + versionNo);
    }

    public String latestToken(Long appId) {
        return sign(appId + ":latest");
    }

    public boolean verify(Long appId, Integer versionNo, String token) {
        return matches(appId + ":" + versionNo, token);
    }

    public boolean verifyLatest(Long appId, String token) {
        return matches(appId + ":latest", token);
    }

    private String sign(String scope) {
        long expires = Instant.now().plus(TTL).getEpochSecond();
        return expires + "." + signExpires(scope, expires);
    }

    private boolean matches(String scope, String token) {
        if (!StringUtils.hasText(token)) {
            return false;
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return false;
        }
        long expires;
        try {
            expires = Long.parseLong(token.substring(0, dot));
        } catch (NumberFormatException ex) {
            return false;
        }
        if (expires < Instant.now().getEpochSecond()) {
            return false;
        }
        String expected = signExpires(scope, expires);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                token.substring(dot + 1).getBytes(StandardCharsets.UTF_8));
    }

    private String signExpires(String scope, long expires) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String payload = scope + ":" + expires;
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("预览令牌签名失败", ex);
        }
    }
}
