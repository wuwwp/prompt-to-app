package com.onetoall.generation.sse;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 任务事件落在 Redis 列表里：同一个任务断线重连后按 Last-Event-ID 回放。
 */
@Component
@RequiredArgsConstructor
public class TaskEventStore {

    private static final Duration TTL = Duration.ofDays(1);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public TaskEvent append(Long taskId, String type, Map<String, Object> data) {
        String seqKey = seqKey(taskId);
        String listKey = listKey(taskId);
        Long rawSeq = redis.opsForValue().increment(seqKey);
        int seq = rawSeq == null ? 1 : rawSeq.intValue();
        String json = objectMapper.writeValueAsString(Map.of(
                "seq", seq, "type", type, "data", data));
        redis.opsForList().rightPush(listKey, json);
        redis.expire(seqKey, TTL);
        redis.expire(listKey, TTL);
        return new TaskEvent(seq, type, objectMapper.writeValueAsString(data));
    }

    public List<TaskEvent> after(Long taskId, int lastSeq) {
        List<String> rows = redis.opsForList().range(listKey(taskId), 0, -1);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<TaskEvent> events = new ArrayList<>(rows.size());
        for (String row : rows) {
            JsonNode node = objectMapper.readTree(row);
            int seq = node.path("seq").asInt();
            if (seq <= lastSeq) {
                continue;
            }
            events.add(new TaskEvent(seq, node.path("type").asString(""),
                    node.path("data").toString()));
        }
        return events;
    }

    private static String seqKey(Long taskId) {
        return "task:seq:" + taskId;
    }

    private static String listKey(Long taskId) {
        return "task:events:" + taskId;
    }
}
