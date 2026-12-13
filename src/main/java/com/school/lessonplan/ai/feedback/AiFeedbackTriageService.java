package com.school.lessonplan.ai.feedback;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.lessonplan.ai.AiJsonUtils;
import com.school.lessonplan.ai.client.AiClient;
import com.school.lessonplan.common.exception.ResourceNotFoundException;
import com.school.lessonplan.feedback.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Dịch vụ AI Phân loại, Tóm tắt, Gom trùng lặp và Gợi ý Phản hồi nhanh cho Hòm thư Góp ý (/admin/feedbacks).
 */
@Service
public class AiFeedbackTriageService {

    private static final Logger log = LoggerFactory.getLogger(AiFeedbackTriageService.class);
    private static final int MAX_FEEDBACKS_ANALYZE = 50;
    private static final long CACHE_TTL_MILLIS = Duration.ofMinutes(10).toMillis();

    private final FeedbackRepository feedbackRepository;
    private final AiClient aiClient;
    private final ObjectMapper objectMapper;

    private final Map<String, CacheEntry> analysisCache = new ConcurrentHashMap<>();

    public AiFeedbackTriageService(FeedbackRepository feedbackRepository,
                                   AiClient aiClient,
                                   ObjectMapper objectMapper) {
        this.feedbackRepository = feedbackRepository;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public FeedbackInboxAnalysisResponse analyzeInbox(boolean openOnly, boolean forceRefresh) {
        List<Feedback> feedbacks = openOnly
                ? feedbackRepository.findByStatusInOrderByCreatedAtDesc(
                        List.of(FeedbackStatus.PENDING, FeedbackStatus.IN_PROGRESS),
                        PageRequest.of(0, MAX_FEEDBACKS_ANALYZE))
                : feedbackRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, MAX_FEEDBACKS_ANALYZE));

        String fingerprint = openOnly + "|" + feedbacks.stream()
                .map(f -> f.getId() + ":" + f.getStatus().name() + ":" + f.getCategory().name() + ":" + f.getPriority().name())
                .collect(Collectors.joining(","));

        if (!forceRefresh) {
            CacheEntry cached = analysisCache.get(fingerprint);
            if (cached != null && !cached.isExpired()) {
                cached.response.setCached(true);
                return cached.response;
            }
        }

        FeedbackInboxAnalysisResponse response = new FeedbackInboxAnalysisResponse();
        response.setGeneratedAt(Instant.now());
        response.setTotalAnalyzed(feedbacks.size());
        response.setCached(false);

        if (feedbacks.isEmpty()) {
            response.setAiPowered(false);
            response.setOverviewSummary(openOnly
                    ? "Tuyệt vời! Hiện không còn góp ý nào đang chờ tiếp nhận hoặc đang xử lý."
                    : "Hòm thư góp ý hiện chưa có ý kiến nào được gửi lên.");
            return response;
        }

        if (aiClient.isConfigured()) {
            try {
                String rawJson = aiClient.complete(buildInboxSystemPrompt(), buildInboxUserPrompt(feedbacks));
                applyAiInboxAnalysis(response, rawJson, feedbacks);
                response.setAiPowered(true);
                response.setAiNotice(null);
            } catch (Exception e) {
                log.warn("AI Feedback Inbox analysis fell back to heuristic classifier: {}", e.getMessage());
                applyHeuristicInboxAnalysis(response, feedbacks,
                        "Dịch vụ AI tạm thời gián đoạn (" + e.getMessage() + "). Hệ thống đã tự động phân loại và gom nhóm bằng bộ quy tắc ngữ nghĩa cục bộ.");
            }
        } else {
            applyHeuristicInboxAnalysis(response, feedbacks,
                    "Chưa cấu hình GEMINI_API_KEY. Đang hiển thị kết quả phân loại và gom trùng lặp tự động.");
        }

        analysisCache.put(fingerprint, new CacheEntry(response, System.currentTimeMillis() + CACHE_TTL_MILLIS));
        return response;
    }

    @Transactional(readOnly = true)
    public FeedbackReplySuggestionResponse suggestQuickReply(Long feedbackId) {
        Feedback target = feedbackRepository.findById(feedbackId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy ý kiến đóng góp #" + feedbackId));

        List<Feedback> recent = feedbackRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 30));
        List<Feedback> related = findLocallyRelatedFeedbacks(target, recent);

        FeedbackReplySuggestionResponse response = new FeedbackReplySuggestionResponse();
        response.setFeedbackId(target.getId());
        response.setRelatedFeedbackIds(related.stream().map(Feedback::getId).toList());

        if (aiClient.isConfigured()) {
            try {
                String rawJson = aiClient.complete(buildReplySystemPrompt(), buildReplyUserPrompt(target, related));
                applyAiReplySuggestion(response, rawJson, target);
                response.setAiPowered(true);
                response.setAiNotice(null);
                return response;
            } catch (Exception e) {
                log.warn("AI quick reply suggestion fell back to template for feedback #{}: {}", feedbackId, e.getMessage());
                applyHeuristicReplySuggestion(response, target, related,
                        "Dịch vụ AI tạm thời không phản hồi (" + e.getMessage() + "). Hệ thống gợi ý mẫu phản hồi chuẩn theo phân loại.");
                return response;
            }
        } else {
            applyHeuristicReplySuggestion(response, target, related,
                    "Chưa cấu hình GEMINI_API_KEY. Đang hiển thị mẫu phản hồi tiêu chuẩn theo nội dung ý kiến.");
            return response;
        }
    }

    public void invalidateCache() {
        analysisCache.clear();
    }

    private String buildInboxSystemPrompt() {
        return """
                Bạn là Trợ lý AI Phân loại & Điều phối Hòm thư Góp ý cho Ban Giám Hiệu Trường THCS Nguyễn Văn Linh.
                Nhiệm vụ của bạn là đọc danh sách góp ý/báo lỗi từ giáo viên và:
                1. Tự động gắn nhãn trực quan (ai_label): ưu tiên các nhãn rõ ràng như "Lỗi hệ thống", "Góp ý quy trình", "Đề xuất tính năng", "Cơ sở vật chất", "Khẩn cấp", "Ý kiến khác".
                2. Ánh xạ về đúng enum hệ thống:
                   - suggested_category ∈ {HE_THONG, CHUYEN_MON, TINH_NANG, CO_SO_VAT_CHAT, KHAC}
                   - suggested_priority ∈ {URGENT, HIGH, NORMAL, LOW}
                3. Nhận diện các phản ánh KHẨN CẤP (lỗi không đăng nhập được, không nộp được giáo án sát giờ lên lớp, lỗi bảo mật/dữ liệu, sự cố cản trở giảng dạy).
                4. Gom nhóm các phản ánh TRÙNG LẶP hoặc cùng chung một gốc rễ vấn đề (chỉ gom nhóm khi có >= 2 góp ý thực sự nói cùng vấn đề).
                5. Viết đoạn tóm tắt điều hành ngắn gọn (2–4 câu) cho BGH.

                Trả về DUY NHẤT một đối tượng JSON hợp lệ:
                {
                  "overview_summary": "Tóm tắt tổng quan tình hình hòm thư góp ý.",
                  "urgent_alerts": [
                    {
                      "feedback_id": 12,
                      "reason": "Lý do cần xử lý khẩn cấp",
                      "suggested_action": "Hành động xử lý ngay"
                    }
                  ],
                  "duplicate_groups": [
                    {
                      "topic": "Chủ đề trùng lặp ngắn gọn",
                      "summary": "Mô tả điểm chung của các ý kiến này",
                      "feedback_ids": [12, 15],
                      "recommended_resolution": "Phương án giải quyết chung một lần cho tất cả"
                    }
                  ],
                  "classifications": [
                    {
                      "feedback_id": 12,
                      "ai_label": "Lỗi hệ thống",
                      "suggested_category": "HE_THONG",
                      "suggested_priority": "URGENT",
                      "short_summary": "Tóm tắt 1 câu nội dung cốt lõi"
                    }
                  ]
                }
                """;
    }

    private String buildInboxUserPrompt(List<Feedback> feedbacks) {
        StringBuilder sb = new StringBuilder();
        sb.append("DANH SÁCH ").append(feedbacks.size()).append(" GÓP Ý / BÁO LỖI CẦN PHÂN TÍCH:\n");
        for (Feedback f : feedbacks) {
            sb.append(String.format(
                    "---\nID: %d | Người gửi: %s (%s) | Trạng thái: %s | Loại hiện tại: %s | Ưu tiên hiện tại: %s\nTiêu đề: %s\nNội dung: %s\n",
                    f.getId(),
                    safe(f.getSenderName()),
                    safe(f.getDepartmentName()),
                    f.getStatus().name(),
                    f.getCategory().name(),
                    f.getPriority().name(),
                    AiJsonUtils.truncate(f.getTitle(), 120),
                    AiJsonUtils.truncate(f.getContent(), 380)
            ));
        }
        return sb.toString();
    }

    private String buildReplySystemPrompt() {
        return """
                Bạn là Thư ký Chuyên môn giúp Ban Giám Hiệu Trường THCS Nguyễn Văn Linh soạn thảo phản hồi chính thức gửi tới Thầy/Cô giáo.
                Văn phong: Trân trọng, cầu thị, lịch sự, rõ ràng, sát thực tế giải quyết (xưng "Ban Giám Hiệu nhà trường", gọi "Thầy/Cô").

                Trả về DUY NHẤT một đối tượng JSON hợp lệ:
                {
                  "ai_label": "Lỗi hệ thống | Góp ý quy trình | Đề xuất tính năng | Cơ sở vật chất | Khẩn cấp | Ý kiến khác",
                  "suggested_category": "HE_THONG | CHUYEN_MON | TINH_NANG | CO_SO_VAT_CHAT | KHAC",
                  "suggested_priority": "URGENT | HIGH | NORMAL | LOW",
                  "suggested_status": "IN_PROGRESS | RESOLVED",
                  "draft_reply": "Nội dung phản hồi đầy đủ (3–6 câu) sẵn sàng gửi giáo viên, ghi rõ tiếp nhận vấn đề gì, hướng xử lý và lời cảm ơn.",
                  "internal_note": "Ghi chú nội bộ ngắn (1–2 câu) nhắc BGH cần kiểm tra / giao bộ phận nào trước khi bấm gửi."
                }
                """;
    }

    private String buildReplyUserPrompt(Feedback f, List<Feedback> related) {
        StringBuilder sb = new StringBuilder();
        sb.append("THÔNG TIN GÓP Ý CẦN SOẠN PHẢN HỒI:\n");
        sb.append("- Mã: #").append(f.getId()).append("\n");
        sb.append("- Người gửi: ").append(safe(f.getSenderName())).append(" (").append(safe(f.getDepartmentName())).append(")\n");
        sb.append("- Phân loại hiện tại: ").append(f.getCategory().getDisplayName()).append(" | Mức độ: ").append(f.getPriority().getDisplayName()).append("\n");
        sb.append("- Trạng thái hiện tại: ").append(f.getStatus().getDisplayName()).append("\n");
        sb.append("- Tiêu đề: ").append(safe(f.getTitle())).append("\n");
        sb.append("- Nội dung chi tiết:\n").append(AiJsonUtils.truncate(f.getContent(), 1500)).append("\n");

        if (!related.isEmpty()) {
            sb.append("\nCÁC GÓP Ý KHÁC CÓ NỘI DUNG TƯƠNG TỰ TRONG HÒM THƯ:\n");
            for (Feedback r : related) {
                sb.append(String.format("- #%d (%s): %s\n", r.getId(), safe(r.getSenderName()), AiJsonUtils.truncate(r.getTitle(), 100)));
            }
        }
        return sb.toString();
    }

    private void applyAiInboxAnalysis(FeedbackInboxAnalysisResponse response, String rawJson, List<Feedback> feedbacks) throws Exception {
        JsonNode root = AiJsonUtils.parseObject(objectMapper, rawJson);
        Map<Long, Feedback> byId = feedbacks.stream().collect(Collectors.toMap(Feedback::getId, f -> f, (a, b) -> a));

        response.setOverviewSummary(AiJsonUtils.text(root, "overview_summary", "overviewSummary",
                "Đã phân tích " + feedbacks.size() + " ý kiến trong hòm thư."));

        // Urgent alerts
        List<FeedbackInboxAnalysisResponse.UrgentAlert> alerts = new ArrayList<>();
        JsonNode alertArr = root.has("urgent_alerts") ? root.get("urgent_alerts") : root.get("urgentAlerts");
        if (alertArr != null && alertArr.isArray()) {
            for (JsonNode item : alertArr) {
                long fid = item.has("feedback_id") ? item.path("feedback_id").asLong(-1) : item.path("feedbackId").asLong(-1);
                Feedback fb = byId.get(fid);
                if (fb == null) continue;
                alerts.add(new FeedbackInboxAnalysisResponse.UrgentAlert(
                        fb.getId(),
                        fb.getTitle(),
                        fb.getSenderName(),
                        AiJsonUtils.text(item, "reason", null, "Cần BGH ưu tiên kiểm tra sớm."),
                        AiJsonUtils.text(item, "suggested_action", "suggestedAction", "Xem xét và phản hồi trực tiếp.")
                ));
            }
        }
        response.setUrgentAlerts(alerts);

        // Duplicate groups
        List<FeedbackInboxAnalysisResponse.DuplicateGroup> groups = new ArrayList<>();
        JsonNode dupArr = root.has("duplicate_groups") ? root.get("duplicate_groups") : root.get("duplicateGroups");
        if (dupArr != null && dupArr.isArray()) {
            for (JsonNode item : dupArr) {
                List<Long> ids = AiJsonUtils.longList(item, "feedback_ids", "feedbackIds").stream()
                        .filter(byId::containsKey)
                        .distinct()
                        .toList();
                if (ids.size() < 2) continue;
                groups.add(new FeedbackInboxAnalysisResponse.DuplicateGroup(
                        AiJsonUtils.text(item, "topic", null, "Nhóm ý kiến cùng chủ đề"),
                        AiJsonUtils.text(item, "summary", null, ""),
                        ids,
                        AiJsonUtils.text(item, "recommended_resolution", "recommendedResolution", "")
                ));
            }
        }
        response.setDuplicateGroups(groups);

        // Classifications
        List<FeedbackInboxAnalysisResponse.FeedbackClassification> classes = new ArrayList<>();
        Map<Long, FeedbackInboxAnalysisResponse.FeedbackClassification> mapped = new LinkedHashMap<>();
        JsonNode clsArr = root.get("classifications");
        if (clsArr != null && clsArr.isArray()) {
            for (JsonNode item : clsArr) {
                long fid = item.has("feedback_id") ? item.path("feedback_id").asLong(-1) : item.path("feedbackId").asLong(-1);
                Feedback fb = byId.get(fid);
                if (fb == null) continue;

                FeedbackCategory cat = parseCategory(AiJsonUtils.text(item, "suggested_category", "suggestedCategory", fb.getCategory().name()), fb.getCategory());
                FeedbackPriority pri = parsePriority(AiJsonUtils.text(item, "suggested_priority", "suggestedPriority", fb.getPriority().name()), fb.getPriority());
                String label = AiJsonUtils.text(item, "ai_label", "aiLabel", defaultLabel(cat, pri));
                String shortSum = AiJsonUtils.text(item, "short_summary", "shortSummary", AiJsonUtils.truncate(fb.getTitle(), 90));

                mapped.put(fid, buildClassificationDto(fb, label, cat, pri, shortSum));
            }
        }
        // Bảo đảm mọi feedback trong danh sách đều có nhãn
        for (Feedback fb : feedbacks) {
            classes.add(mapped.getOrDefault(fb.getId(), heuristicClassifySingle(fb)));
        }
        response.setClassifications(classes);
    }

    private void applyHeuristicInboxAnalysis(FeedbackInboxAnalysisResponse response, List<Feedback> feedbacks, String notice) {
        response.setAiPowered(false);
        response.setAiNotice(notice);

        List<FeedbackInboxAnalysisResponse.FeedbackClassification> classes = new ArrayList<>();
        List<FeedbackInboxAnalysisResponse.UrgentAlert> alerts = new ArrayList<>();

        Map<String, Integer> labelCounts = new LinkedHashMap<>();
        for (Feedback fb : feedbacks) {
            FeedbackInboxAnalysisResponse.FeedbackClassification cls = heuristicClassifySingle(fb);
            classes.add(cls);
            labelCounts.merge(cls.getAiLabel(), 1, Integer::sum);

            if ("URGENT".equals(cls.getSuggestedPriority()) || fb.getPriority() == FeedbackPriority.URGENT) {
                alerts.add(new FeedbackInboxAnalysisResponse.UrgentAlert(
                        fb.getId(), fb.getTitle(), fb.getSenderName(),
                        "Nội dung có dấu hiệu sự cố khẩn cấp hoặc mức ưu tiên cao.",
                        "BGH kiểm tra và phản hồi sớm cho giáo viên."
                ));
            }
        }

        // Gom trùng lặp cục bộ bằng độ tương đồng từ khóa (Jaccard >= 0.4)
        List<FeedbackInboxAnalysisResponse.DuplicateGroup> dupGroups = detectHeuristicDuplicates(feedbacks);

        response.setClassifications(classes);
        response.setUrgentAlerts(alerts);
        response.setDuplicateGroups(dupGroups);

        String topBreakdown = labelCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3)
                .map(e -> e.getKey() + " (" + e.getValue() + ")")
                .collect(Collectors.joining(", "));
        response.setOverviewSummary(String.format(
                "Đã quét %d ý kiến đóng góp: %s. Phát hiện %d mục cần xử lý ưu tiên/khẩn cấp và %d nhóm phản ánh có nội dung trùng lặp.",
                feedbacks.size(), topBreakdown, alerts.size(), dupGroups.size()));
    }

    private FeedbackInboxAnalysisResponse.FeedbackClassification heuristicClassifySingle(Feedback fb) {
        String norm = AiJsonUtils.normalizeVietnamese(safe(fb.getTitle()) + " " + safe(fb.getContent()));

        FeedbackCategory cat = fb.getCategory();
        FeedbackPriority pri = fb.getPriority();

        boolean isSystemBug = containsAny(norm, "loi", "404", "500", "khong dang nhap", "khong tai len", "upload", "khong mo duoc", "bi vang", "cham", "lag", "bug", "su co", "he thong");
        boolean isUrgent = containsAny(norm, "khan cap", "gap", "khong the nop", "sap den han", "bi khoa", "mat du lieu", "khong vao duoc");
        boolean isFeature = containsAny(norm, "de xuat", "them tinh nang", "bo sung", "mong muon", "nen co", "cai tien", "xuat excel", "xuat file");
        boolean isFacility = containsAny(norm, "may chieu", "phong hoc", "wifi", "mang", "thiet bi", "co so vat chat", "may tinh", "loa");
        boolean isProcess = containsAny(norm, "quy trinh", "thoi han", "duyet giao an", "to truong", "phan cong", "lich nop", "chuyen mon");

        String label;
        if (isSystemBug) {
            cat = FeedbackCategory.HE_THONG;
            label = isUrgent ? "Khẩn cấp · Lỗi hệ thống" : "Lỗi hệ thống";
            pri = isUrgent ? FeedbackPriority.URGENT : FeedbackPriority.HIGH;
        } else if (isProcess) {
            cat = FeedbackCategory.CHUYEN_MON;
            label = isUrgent ? "Khẩn cấp · Góp ý quy trình" : "Góp ý quy trình";
            pri = isUrgent ? FeedbackPriority.URGENT : pri;
        } else if (isFeature) {
            cat = FeedbackCategory.TINH_NANG;
            label = "Đề xuất tính năng";
        } else if (isFacility) {
            cat = FeedbackCategory.CO_SO_VAT_CHAT;
            label = "Cơ sở vật chất";
        } else {
            label = defaultLabel(cat, pri);
        }

        if (isUrgent && pri != FeedbackPriority.URGENT) {
            pri = FeedbackPriority.URGENT;
            label = "Khẩn cấp";
        }

        return buildClassificationDto(fb, label, cat, pri, AiJsonUtils.truncate(fb.getTitle(), 90));
    }

    private FeedbackInboxAnalysisResponse.FeedbackClassification buildClassificationDto(
            Feedback fb, String aiLabel, FeedbackCategory cat, FeedbackPriority pri, String shortSummary) {
        FeedbackInboxAnalysisResponse.FeedbackClassification dto = new FeedbackInboxAnalysisResponse.FeedbackClassification();
        dto.setFeedbackId(fb.getId());
        dto.setTitle(fb.getTitle());
        dto.setAiLabel(aiLabel);
        dto.setSuggestedCategory(cat.name());
        dto.setSuggestedCategoryLabel(cat.getDisplayName());
        dto.setSuggestedPriority(pri.name());
        dto.setSuggestedPriorityLabel(pri.getDisplayName());
        dto.setCurrentCategory(fb.getCategory().name());
        dto.setCurrentPriority(fb.getPriority().name());
        dto.setChanged(fb.getCategory() != cat || fb.getPriority() != pri);
        dto.setShortSummary(shortSummary);
        return dto;
    }

    private List<FeedbackInboxAnalysisResponse.DuplicateGroup> detectHeuristicDuplicates(List<Feedback> feedbacks) {
        List<FeedbackInboxAnalysisResponse.DuplicateGroup> groups = new ArrayList<>();
        Set<Long> visited = new HashSet<>();

        for (int i = 0; i < feedbacks.size(); i++) {
            Feedback base = feedbacks.get(i);
            if (visited.contains(base.getId())) continue;
            Set<String> baseTokens = tokenize(base.getTitle() + " " + base.getContent());
            if (baseTokens.size() < 3) continue;

            List<Feedback> cluster = new ArrayList<>();
            cluster.add(base);

            for (int j = i + 1; j < feedbacks.size(); j++) {
                Feedback other = feedbacks.get(j);
                if (visited.contains(other.getId())) continue;
                Set<String> otherTokens = tokenize(other.getTitle() + " " + other.getContent());
                if (jaccard(baseTokens, otherTokens) >= 0.38) {
                    cluster.add(other);
                }
            }

            if (cluster.size() >= 2) {
                for (Feedback c : cluster) visited.add(c.getId());
                groups.add(new FeedbackInboxAnalysisResponse.DuplicateGroup(
                        AiJsonUtils.truncate(base.getTitle(), 70),
                        "Có " + cluster.size() + " phản ánh cùng đề cập vấn đề tương tự nhau.",
                        cluster.stream().map(Feedback::getId).toList(),
                        "BGH có thể xử lý dứt điểm một lần và gửi thông báo chung tới các giáo viên liên quan."
                ));
            }
        }
        return groups;
    }

    private List<Feedback> findLocallyRelatedFeedbacks(Feedback target, List<Feedback> pool) {
        Set<String> baseTokens = tokenize(target.getTitle() + " " + target.getContent());
        if (baseTokens.isEmpty()) return List.of();
        List<Feedback> related = new ArrayList<>();
        for (Feedback f : pool) {
            if (f.getId().equals(target.getId())) continue;
            if (jaccard(baseTokens, tokenize(f.getTitle() + " " + f.getContent())) >= 0.35) {
                related.add(f);
            }
        }
        return related.stream().limit(5).toList();
    }

    private void applyAiReplySuggestion(FeedbackReplySuggestionResponse response, String rawJson, Feedback target) throws Exception {
        JsonNode root = AiJsonUtils.parseObject(objectMapper, rawJson);

        FeedbackCategory cat = parseCategory(AiJsonUtils.text(root, "suggested_category", "suggestedCategory", target.getCategory().name()), target.getCategory());
        FeedbackPriority pri = parsePriority(AiJsonUtils.text(root, "suggested_priority", "suggestedPriority", target.getPriority().name()), target.getPriority());
        FeedbackStatus st = parseStatus(AiJsonUtils.text(root, "suggested_status", "suggestedStatus", "IN_PROGRESS"), FeedbackStatus.IN_PROGRESS);

        response.setAiLabel(AiJsonUtils.text(root, "ai_label", "aiLabel", defaultLabel(cat, pri)));
        response.setSuggestedCategory(cat.name());
        response.setSuggestedCategoryLabel(cat.getDisplayName());
        response.setSuggestedPriority(pri.name());
        response.setSuggestedPriorityLabel(pri.getDisplayName());
        response.setSuggestedStatus(st.name());
        response.setSuggestedStatusLabel(st.getDisplayName());
        response.setDraftReply(AiJsonUtils.text(root, "draft_reply", "draftReply", ""));
        response.setInternalNote(AiJsonUtils.text(root, "internal_note", "internalNote", ""));
    }

    private void applyHeuristicReplySuggestion(FeedbackReplySuggestionResponse response, Feedback target,
                                               List<Feedback> related, String notice) {
        response.setAiPowered(false);
        response.setAiNotice(notice);

        FeedbackInboxAnalysisResponse.FeedbackClassification cls = heuristicClassifySingle(target);
        FeedbackCategory cat = parseCategory(cls.getSuggestedCategory(), target.getCategory());
        FeedbackPriority pri = parsePriority(cls.getSuggestedPriority(), target.getPriority());
        FeedbackStatus st = (cat == FeedbackCategory.HE_THONG || pri == FeedbackPriority.URGENT)
                ? FeedbackStatus.IN_PROGRESS : FeedbackStatus.RESOLVED;

        response.setAiLabel(cls.getAiLabel());
        response.setSuggestedCategory(cat.name());
        response.setSuggestedCategoryLabel(cat.getDisplayName());
        response.setSuggestedPriority(pri.name());
        response.setSuggestedPriorityLabel(pri.getDisplayName());
        response.setSuggestedStatus(st.name());
        response.setSuggestedStatusLabel(st.getDisplayName());

        String sender = target.getSenderName() != null && !target.getSenderName().isBlank() ? target.getSenderName() : "Thầy/Cô";
        String body = switch (cat) {
            case HE_THONG -> String.format(
                    "Kính chào Thầy/Cô %s,\n\nBan Giám Hiệu nhà trường đã tiếp nhận báo cáo sự cố về \"%s\". "
                            + "Hiện nhà trường đã chuyển thông tin cho bộ phận phụ trách kỹ thuật kiểm tra và khắc phục trong thời gian sớm nhất. "
                            + "Sau khi hoàn tất, hệ thống sẽ cập nhật trạng thái để Thầy/Cô tiếp tục thao tác thuận lợi.\n\nTrân trọng cảm ơn Thầy/Cô đã kịp thời phản ánh!",
                    sender, target.getTitle());
            case TINH_NANG -> String.format(
                    "Kính chào Thầy/Cô %s,\n\nBan Giám Hiệu nhà trường trân trọng cảm ơn đề xuất cải tiến về \"%s\". "
                            + "Đây là ý kiến rất thiết thực cho công tác quản lý giáo án điện tử; nhà trường đã ghi nhận vào kế hoạch nâng cấp hệ thống trong đợt cập nhật tới.\n\nTrân trọng cảm ơn sự đồng hành của Thầy/Cô!",
                    sender, target.getTitle());
            case CHUYEN_MON -> String.format(
                    "Kính chào Thầy/Cô %s,\n\nBan Giám Hiệu đã tiếp nhận ý kiến góp ý chuyên môn liên quan đến \"%s\". "
                            + "Ban Giám Hiệu sẽ trao đổi thống nhất cùng các Tổ trưởng chuyên môn trong phiên họp giao ban gần nhất và thông báo hướng dẫn cụ thể tới toàn thể giáo viên.\n\nTrân trọng cảm ơn Thầy/Cô!",
                    sender, target.getTitle());
            default -> String.format(
                    "Kính chào Thầy/Cô %s,\n\nBan Giám Hiệu Trường THCS Nguyễn Văn Linh đã tiếp nhận ý kiến \"%s\" của Thầy/Cô. "
                            + "Nhà trường đang xem xét phương án giải quyết phù hợp và sẽ thông tin phản hồi cụ thể trong thời gian sớm nhất.\n\nTrân trọng cảm ơn Thầy/Cô!",
                    sender, target.getTitle());
        };
        response.setDraftReply(body);

        String note = related.isEmpty()
                ? "Kiểm tra lại hướng xử lý cụ thể trước khi bấm Lưu & Gửi phản hồi."
                : "Lưu ý: Có " + related.size() + " góp ý tương tự khác (" + related.stream().map(f -> "#" + f.getId()).collect(Collectors.joining(", ")) + "), nên xử lý đồng bộ.";
        response.setInternalNote(note);
    }

    private Set<String> tokenize(String text) {
        Set<String> stop = Set.of("cua", "cho", "khi", "khong", "duoc", "nhu", "nay", "voi", "cac", "mot", "trong", "tai", "vao", "giao", "vien", "ban", "giam", "hieu");
        String norm = AiJsonUtils.normalizeVietnamese(text);
        Set<String> set = new HashSet<>();
        for (String w : norm.split("[^a-z0-9]+")) {
            if (w.length() >= 3 && !stop.contains(w)) {
                set.add(w);
            }
        }
        return set;
    }

    private double jaccard(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        long intersection = a.stream().filter(b::contains).count();
        long union = a.size() + b.size() - intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) return true;
        }
        return false;
    }

    private String defaultLabel(FeedbackCategory cat, FeedbackPriority pri) {
        if (pri == FeedbackPriority.URGENT) return "Khẩn cấp";
        return switch (cat) {
            case HE_THONG -> "Lỗi hệ thống";
            case CHUYEN_MON -> "Góp ý quy trình";
            case TINH_NANG -> "Đề xuất tính năng";
            case CO_SO_VAT_CHAT -> "Cơ sở vật chất";
            default -> "Ý kiến khác";
        };
    }

    private FeedbackCategory parseCategory(String raw, FeedbackCategory fallback) {
        if (raw == null) return fallback;
        try {
            return FeedbackCategory.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private FeedbackPriority parsePriority(String raw, FeedbackPriority fallback) {
        if (raw == null) return fallback;
        try {
            return FeedbackPriority.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private FeedbackStatus parseStatus(String raw, FeedbackStatus fallback) {
        if (raw == null) return fallback;
        try {
            return FeedbackStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private String safe(String s) {
        return s != null ? s : "";
    }

    private record CacheEntry(FeedbackInboxAnalysisResponse response, long expiresAtMillis) {
        boolean isExpired() {
            return System.currentTimeMillis() > expiresAtMillis;
        }
    }
}
