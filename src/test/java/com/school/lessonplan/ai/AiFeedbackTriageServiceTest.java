package com.school.lessonplan.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.lessonplan.ai.client.AiClient;
import com.school.lessonplan.ai.feedback.AiFeedbackTriageService;
import com.school.lessonplan.ai.feedback.FeedbackInboxAnalysisResponse;
import com.school.lessonplan.ai.feedback.FeedbackReplySuggestionResponse;
import com.school.lessonplan.feedback.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiFeedbackTriageServiceTest {

    @Mock private FeedbackRepository feedbackRepository;
    @Mock private AiClient aiClient;

    private AiFeedbackTriageService triageService;

    @BeforeEach
    void setUp() {
        triageService = new AiFeedbackTriageService(feedbackRepository, aiClient, new ObjectMapper());
    }

    private Feedback makeFeedback(Long id, String title, String content, FeedbackCategory cat, FeedbackPriority pri) {
        Feedback f = new Feedback();
        f.setId(id);
        f.setTitle(title);
        f.setContent(content);
        f.setCategory(cat);
        f.setPriority(pri);
        f.setStatus(FeedbackStatus.PENDING);
        f.setSenderName("Cô Lan");
        f.setSenderEmail("lan@school.edu.vn");
        f.setDepartmentName("Toán học");
        return f;
    }

    @Test
    @DisplayName("AI Phân tích hòm thư phân loại, cảnh báo khẩn cấp và gom nhóm trùng lặp chính xác")
    void analyzeInboxWithAiDetectsUrgentAndDuplicates() {
        Feedback f1 = makeFeedback(1L, "Không tải lên được giáo án file DOCX 20MB", "Bấm tải lên bị lỗi 413 khẩn cấp sắp lên lớp.", FeedbackCategory.KHAC, FeedbackPriority.NORMAL);
        Feedback f2 = makeFeedback(2L, "Lỗi không upload được file giáo án dung lượng lớn", "Em nộp giáo án 18MB hệ thống báo lỗi không tải lên được.", FeedbackCategory.HE_THONG, FeedbackPriority.HIGH);

        when(feedbackRepository.findAllByOrderByCreatedAtDesc(any())).thenReturn(List.of(f1, f2));
        when(aiClient.isConfigured()).thenReturn(true);
        when(aiClient.complete(anyString(), anyString())).thenReturn("""
                {
                  "overview_summary": "Có 2 phản ánh trùng lặp về lỗi tải file giáo án dung lượng lớn cần kiểm tra cấu hình giới hạn upload.",
                  "urgent_alerts": [
                    {
                      "feedback_id": 1,
                      "reason": "Giáo viên không nộp được giáo án sát giờ lên lớp.",
                      "suggested_action": "Kiểm tra cấu hình giới hạn kích thước tệp trên reverse proxy / server."
                    }
                  ],
                  "duplicate_groups": [
                    {
                      "topic": "Lỗi tải lên tệp giáo án dung lượng lớn",
                      "summary": "Cả 2 giáo viên đều báo lỗi không upload được tệp ~18-20MB.",
                      "feedback_ids": [1, 2],
                      "recommended_resolution": "Kiểm tra cấu hình giới hạn upload 25MB và thông báo chung tới giáo viên."
                    }
                  ],
                  "classifications": [
                    {
                      "feedback_id": 1,
                      "ai_label": "Khẩn cấp · Lỗi hệ thống",
                      "suggested_category": "HE_THONG",
                      "suggested_priority": "URGENT",
                      "short_summary": "Lỗi 413 khi tải file DOCX 20MB."
                    }
                  ]
                }
                """);

        FeedbackInboxAnalysisResponse resp = triageService.analyzeInbox(false, true);

        assertTrue(resp.isAiPowered());
        assertEquals(2, resp.getTotalAnalyzed());
        assertEquals(1, resp.getUrgentAlerts().size());
        assertEquals(1, resp.getDuplicateGroups().size());
        assertEquals(List.of(1L, 2L), resp.getDuplicateGroups().get(0).getFeedbackIds());
        assertEquals(2, resp.getClassifications().size());
        assertTrue(resp.getClassifications().get(0).isChanged());
        assertEquals("HE_THONG", resp.getClassifications().get(0).getSuggestedCategory());
        assertEquals("URGENT", resp.getClassifications().get(0).getSuggestedPriority());
    }

    @Test
    @DisplayName("Gợi ý mẫu phản hồi nhanh bằng fallback khi AI chưa cấu hình")
    void suggestQuickReplyFallbackReturnsOfficialDraft() {
        Feedback f1 = makeFeedback(5L, "Lỗi không tải lên được giáo án PDF", "Hệ thống báo lỗi khi upload file PDF.", FeedbackCategory.HE_THONG, FeedbackPriority.HIGH);
        when(feedbackRepository.findById(5L)).thenReturn(Optional.of(f1));
        when(feedbackRepository.findAllByOrderByCreatedAtDesc(any())).thenReturn(List.of(f1));
        when(aiClient.isConfigured()).thenReturn(false);

        FeedbackReplySuggestionResponse resp = triageService.suggestQuickReply(5L);

        assertFalse(resp.isAiPowered());
        assertEquals(5L, resp.getFeedbackId());
        assertNotNull(resp.getDraftReply());
        assertTrue(resp.getDraftReply().contains("Ban Giám Hiệu"));
        assertEquals("IN_PROGRESS", resp.getSuggestedStatus());
    }
}
