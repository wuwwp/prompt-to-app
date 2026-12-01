package com.onetoall.generation.preview;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行检查用的临时产物：还没写版本，先让浏览器通过 8081 打开这份草稿。
 * 令牌随机、十分钟过期，检查结束后由调用方删除。
 */
@Component
public class DraftPreviewStore {

    public static final String PATH_PREFIX = "/draft/";

    private static final Duration TTL = Duration.ofMinutes(10);

    private final Map<String, Draft> drafts = new ConcurrentHashMap<>();

    public String put(Map<String, String> files) {
        cleanup();
        String token = UUID.randomUUID().toString().replace("-", "");
        drafts.put(token, new Draft(Map.copyOf(files), Instant.now().plus(TTL)));
        return token;
    }

    public Map<String, String> get(String token) {
        Draft draft = drafts.get(token);
        if (draft == null) {
            return null;
        }
        if (draft.expiresAt().isBefore(Instant.now())) {
            drafts.remove(token);
            return null;
        }
        return draft.files();
    }

    public void remove(String token) {
        drafts.remove(token);
    }

    public String url(String baseUrl, String token) {
        return baseUrl + PATH_PREFIX + token + "/";
    }

    private void cleanup() {
        Instant now = Instant.now();
        drafts.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
    }

    private record Draft(Map<String, String> files, Instant expiresAt) {
    }
}
