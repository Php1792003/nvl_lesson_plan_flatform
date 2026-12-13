package com.school.lessonplan.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * Tiện ích xử lý JSON trả về từ LLM và chuẩn hóa tiếng Việt dùng chung cho các dịch vụ AI.
 */
public final class AiJsonUtils {

    private AiJsonUtils() {}

    /**
     * Loại bỏ markdown code fence (```json ... ```) và trích xuất khối JSON hợp lệ.
     */
    public static String stripMarkdownCodeBlocks(String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim();
        if (cleaned.startsWith("```json")) {
            cleaned = cleaned.substring(7);
        } else if (cleaned.startsWith("```")) {
            cleaned = cleaned.substring(3);
        }
        if (cleaned.endsWith("```")) {
            cleaned = cleaned.substring(0, cleaned.length() - 3);
        }
        cleaned = cleaned.trim();

        int firstBrace = cleaned.indexOf('{');
        int lastBrace = cleaned.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            return cleaned.substring(firstBrace, lastBrace + 1);
        }
        return cleaned;
    }

    public static JsonNode parseObject(ObjectMapper mapper, String raw) throws Exception {
        String clean = stripMarkdownCodeBlocks(raw);
        if (clean.isBlank()) {
            throw new IllegalArgumentException("Phản hồi JSON từ AI rỗng.");
        }
        return mapper.readTree(clean);
    }

    public static String text(JsonNode node, String primaryKey, String fallbackKey, String defaultValue) {
        if (node == null) return defaultValue;
        JsonNode v = node.has(primaryKey) ? node.get(primaryKey) : (fallbackKey != null ? node.get(fallbackKey) : null);
        if (v == null || v.isNull()) return defaultValue;
        String s = v.asText("").trim();
        return s.isBlank() ? defaultValue : s;
    }

    public static List<String> stringList(JsonNode node, String primaryKey, String fallbackKey) {
        List<String> result = new ArrayList<>();
        if (node == null) return result;
        JsonNode arr = node.has(primaryKey) ? node.get(primaryKey) : (fallbackKey != null ? node.get(fallbackKey) : null);
        if (arr != null && arr.isArray()) {
            for (JsonNode item : arr) {
                String val = item.asText("").trim();
                if (!val.isBlank()) {
                    result.add(val);
                }
            }
        }
        return result;
    }

    public static List<Long> longList(JsonNode node, String primaryKey, String fallbackKey) {
        List<Long> result = new ArrayList<>();
        if (node == null) return result;
        JsonNode arr = node.has(primaryKey) ? node.get(primaryKey) : (fallbackKey != null ? node.get(fallbackKey) : null);
        if (arr != null && arr.isArray()) {
            for (JsonNode item : arr) {
                if (item.isNumber()) {
                    result.add(item.asLong());
                } else {
                    try {
                        result.add(Long.parseLong(item.asText("").trim()));
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return result;
    }

    /**
     * Chuẩn hóa chuỗi tiếng Việt về chữ thường không dấu.
     */
    public static String normalizeVietnamese(String input) {
        if (input == null) return "";
        return Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase()
                .replace("đ", "d")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Cắt ngắn chuỗi an toàn để tối ưu token gửi lên AI.
     */
    public static String truncate(String text, int maxLen) {
        if (text == null) return "";
        String cleaned = text.replaceAll("\\s+", " ").trim();
        if (cleaned.length() <= maxLen) return cleaned;
        return cleaned.substring(0, Math.max(0, maxLen - 3)) + "...";
    }
}
