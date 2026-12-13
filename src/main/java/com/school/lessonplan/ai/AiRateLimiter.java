package com.school.lessonplan.ai;

import com.school.lessonplan.ai.config.AiReviewProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Bộ giới hạn tần suất gọi AI theo từng người dùng và phân hệ chức năng.
 */
@Component
public class AiRateLimiter {

    private final AiReviewProperties properties;
    private final Map<String, ConcurrentLinkedQueue<Instant>> history = new ConcurrentHashMap<>();

    public AiRateLimiter(AiReviewProperties properties) {
        this.properties = properties;
    }

    public boolean allow(String bucket, Long userId) {
        int maxPerMinute = Math.max(properties.getRateLimitPerMinute(), 10);
        String key = bucket + ":" + (userId != null ? userId : 0L);
        ConcurrentLinkedQueue<Instant> queue = history.computeIfAbsent(key, k -> new ConcurrentLinkedQueue<>());
        Instant now = Instant.now();
        Instant cutoff = now.minusSeconds(60);

        while (!queue.isEmpty() && queue.peek().isBefore(cutoff)) {
            queue.poll();
        }
        if (queue.size() >= maxPerMinute) {
            return false;
        }
        queue.offer(now);
        return true;
    }
}
