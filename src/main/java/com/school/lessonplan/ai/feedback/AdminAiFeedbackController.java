package com.school.lessonplan.ai.feedback;

import com.school.lessonplan.ai.AiRateLimiter;
import com.school.lessonplan.ai.dto.ErrorResponse;
import com.school.lessonplan.common.exception.ResourceNotFoundException;
import com.school.lessonplan.feedback.FeedbackCategory;
import com.school.lessonplan.feedback.FeedbackPriority;
import com.school.lessonplan.feedback.FeedbackService;
import com.school.lessonplan.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST Controller cho AI Phân loại, Tóm tắt và Gợi ý Phản hồi nhanh Hòm thư Góp ý (Ban Giám Hiệu).
 */
@RestController
@RequestMapping("/api/admin/ai/feedbacks")
@PreAuthorize("hasRole('ADMIN')")
public class AdminAiFeedbackController {

    private static final Logger log = LoggerFactory.getLogger(AdminAiFeedbackController.class);

    private final AiFeedbackTriageService triageService;
    private final FeedbackService feedbackService;
    private final AiRateLimiter rateLimiter;

    public AdminAiFeedbackController(AiFeedbackTriageService triageService,
                                     FeedbackService feedbackService,
                                     AiRateLimiter rateLimiter) {
        this.triageService = triageService;
        this.feedbackService = feedbackService;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/analyze")
    public ResponseEntity<?> analyzeInbox(
            @RequestParam(name = "openOnly", defaultValue = "false") boolean openOnly,
            @RequestParam(name = "forceRefresh", defaultValue = "false") boolean forceRefresh,
            @AuthenticationPrincipal CurrentUser currentUser) {

        Long userId = currentUser != null ? currentUser.getId() : 0L;
        if (!rateLimiter.allow("ai-feedback-analyze", userId)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(new ErrorResponse("RATE_LIMIT_EXCEEDED",
                            "Bạn đã yêu cầu AI phân tích quá nhanh. Vui lòng chờ giây lát."));
        }

        try {
            return ResponseEntity.ok(triageService.analyzeInbox(openOnly, forceRefresh));
        } catch (Exception e) {
            log.error("AI feedback inbox analysis failed: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("AI_FEEDBACK_ERROR", "Không thể phân tích hòm thư góp ý: " + e.getMessage()));
        }
    }

    @PostMapping("/{id}/suggest-reply")
    public ResponseEntity<?> suggestReply(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal CurrentUser currentUser) {

        Long userId = currentUser != null ? currentUser.getId() : 0L;
        if (!rateLimiter.allow("ai-feedback-reply", userId)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(new ErrorResponse("RATE_LIMIT_EXCEEDED",
                            "Bạn đã yêu cầu AI gợi ý phản hồi quá nhanh. Vui lòng chờ giây lát."));
        }

        try {
            return ResponseEntity.ok(triageService.suggestQuickReply(id));
        } catch (ResourceNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ErrorResponse("NOT_FOUND", e.getMessage()));
        } catch (Exception e) {
            log.error("AI quick reply failed for feedback #{}: {}", id, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("AI_REPLY_ERROR", "Không thể tạo gợi ý phản hồi: " + e.getMessage()));
        }
    }

    public static class ApplyClassificationItem {
        private Long feedbackId;
        private String category;
        private String priority;

        public Long getFeedbackId() { return feedbackId; }
        public void setFeedbackId(Long feedbackId) { this.feedbackId = feedbackId; }

        public String getCategory() { return category; }
        public void setCategory(String category) { this.category = category; }

        public String getPriority() { return priority; }
        public void setPriority(String priority) { this.priority = priority; }
    }

    public static class ApplyClassificationRequest {
        private List<ApplyClassificationItem> items;

        public List<ApplyClassificationItem> getItems() { return items; }
        public void setItems(List<ApplyClassificationItem> items) { this.items = items; }
    }

    @PostMapping("/apply-classification")
    public ResponseEntity<?> applyClassification(
            @RequestBody ApplyClassificationRequest request,
            @AuthenticationPrincipal CurrentUser currentUser) {

        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(new ErrorResponse("EMPTY_ITEMS", "Không có mục phân loại nào để áp dụng."));
        }

        Long adminId = currentUser != null ? currentUser.getId() : null;
        int updated = 0;
        for (ApplyClassificationItem item : request.getItems()) {
            if (item.getFeedbackId() == null) continue;
            try {
                FeedbackCategory cat = (item.getCategory() != null && !item.getCategory().isBlank())
                        ? FeedbackCategory.valueOf(item.getCategory().trim().toUpperCase()) : null;
                FeedbackPriority pri = (item.getPriority() != null && !item.getPriority().isBlank())
                        ? FeedbackPriority.valueOf(item.getPriority().trim().toUpperCase()) : null;
                feedbackService.applyAiClassification(item.getFeedbackId(), cat, pri, adminId);
                updated++;
            } catch (Exception ex) {
                log.warn("Skipped invalid AI classification for feedback #{}: {}", item.getFeedbackId(), ex.getMessage());
            }
        }
        triageService.invalidateCache();

        return ResponseEntity.ok(Map.of(
                "updatedCount", updated,
                "message", "Đã áp dụng phân loại AI cho " + updated + " ý kiến đóng góp."
        ));
    }
}
