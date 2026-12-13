package com.school.lessonplan.ai.feedback;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Kết quả AI Phân tích, Phân loại và Gom nhóm trùng lặp Hòm thư Góp ý (/admin/feedbacks).
 */
public class FeedbackInboxAnalysisResponse {

    private boolean aiPowered;
    private String aiNotice;
    private boolean cached;
    private Instant generatedAt;
    private int totalAnalyzed;
    private String overviewSummary;

    private List<UrgentAlert> urgentAlerts = new ArrayList<>();
    private List<DuplicateGroup> duplicateGroups = new ArrayList<>();
    private List<FeedbackClassification> classifications = new ArrayList<>();

    public static class UrgentAlert {
        private Long feedbackId;
        private String title;
        private String senderName;
        private String reason;
        private String suggestedAction;

        public UrgentAlert() {}

        public UrgentAlert(Long feedbackId, String title, String senderName, String reason, String suggestedAction) {
            this.feedbackId = feedbackId;
            this.title = title;
            this.senderName = senderName;
            this.reason = reason;
            this.suggestedAction = suggestedAction;
        }

        public Long getFeedbackId() { return feedbackId; }
        public void setFeedbackId(Long feedbackId) { this.feedbackId = feedbackId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getSenderName() { return senderName; }
        public void setSenderName(String senderName) { this.senderName = senderName; }

        public String getReason() { return reason; }
        public void setReason(String reason) { this.reason = reason; }

        public String getSuggestedAction() { return suggestedAction; }
        public void setSuggestedAction(String suggestedAction) { this.suggestedAction = suggestedAction; }
    }

    public static class DuplicateGroup {
        private String topic;
        private String summary;
        private List<Long> feedbackIds = new ArrayList<>();
        private String recommendedResolution;

        public DuplicateGroup() {}

        public DuplicateGroup(String topic, String summary, List<Long> feedbackIds, String recommendedResolution) {
            this.topic = topic;
            this.summary = summary;
            this.feedbackIds = feedbackIds;
            this.recommendedResolution = recommendedResolution;
        }

        public String getTopic() { return topic; }
        public void setTopic(String topic) { this.topic = topic; }

        public String getSummary() { return summary; }
        public void setSummary(String summary) { this.summary = summary; }

        public List<Long> getFeedbackIds() { return feedbackIds; }
        public void setFeedbackIds(List<Long> feedbackIds) { this.feedbackIds = feedbackIds; }

        public String getRecommendedResolution() { return recommendedResolution; }
        public void setRecommendedResolution(String recommendedResolution) { this.recommendedResolution = recommendedResolution; }
    }

    public static class FeedbackClassification {
        private Long feedbackId;
        private String title;
        private String aiLabel; // VD: "Lỗi hệ thống", "Góp ý quy trình", "Đề xuất tính năng", "Khẩn cấp"
        private String suggestedCategory; // FeedbackCategory enum name
        private String suggestedCategoryLabel;
        private String suggestedPriority; // FeedbackPriority enum name
        private String suggestedPriorityLabel;
        private String currentCategory;
        private String currentPriority;
        private boolean changed;
        private String shortSummary;

        public Long getFeedbackId() { return feedbackId; }
        public void setFeedbackId(Long feedbackId) { this.feedbackId = feedbackId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getAiLabel() { return aiLabel; }
        public void setAiLabel(String aiLabel) { this.aiLabel = aiLabel; }

        public String getSuggestedCategory() { return suggestedCategory; }
        public void setSuggestedCategory(String suggestedCategory) { this.suggestedCategory = suggestedCategory; }

        public String getSuggestedCategoryLabel() { return suggestedCategoryLabel; }
        public void setSuggestedCategoryLabel(String suggestedCategoryLabel) { this.suggestedCategoryLabel = suggestedCategoryLabel; }

        public String getSuggestedPriority() { return suggestedPriority; }
        public void setSuggestedPriority(String suggestedPriority) { this.suggestedPriority = suggestedPriority; }

        public String getSuggestedPriorityLabel() { return suggestedPriorityLabel; }
        public void setSuggestedPriorityLabel(String suggestedPriorityLabel) { this.suggestedPriorityLabel = suggestedPriorityLabel; }

        public String getCurrentCategory() { return currentCategory; }
        public void setCurrentCategory(String currentCategory) { this.currentCategory = currentCategory; }

        public String getCurrentPriority() { return currentPriority; }
        public void setCurrentPriority(String currentPriority) { this.currentPriority = currentPriority; }

        public boolean isChanged() { return changed; }
        public void setChanged(boolean changed) { this.changed = changed; }

        public String getShortSummary() { return shortSummary; }
        public void setShortSummary(String shortSummary) { this.shortSummary = shortSummary; }
    }

    public boolean isAiPowered() { return aiPowered; }
    public void setAiPowered(boolean aiPowered) { this.aiPowered = aiPowered; }

    public String getAiNotice() { return aiNotice; }
    public void setAiNotice(String aiNotice) { this.aiNotice = aiNotice; }

    public boolean isCached() { return cached; }
    public void setCached(boolean cached) { this.cached = cached; }

    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }

    public int getTotalAnalyzed() { return totalAnalyzed; }
    public void setTotalAnalyzed(int totalAnalyzed) { this.totalAnalyzed = totalAnalyzed; }

    public String getOverviewSummary() { return overviewSummary; }
    public void setOverviewSummary(String overviewSummary) { this.overviewSummary = overviewSummary; }

    public List<UrgentAlert> getUrgentAlerts() { return urgentAlerts; }
    public void setUrgentAlerts(List<UrgentAlert> urgentAlerts) { this.urgentAlerts = urgentAlerts; }

    public List<DuplicateGroup> getDuplicateGroups() { return duplicateGroups; }
    public void setDuplicateGroups(List<DuplicateGroup> duplicateGroups) { this.duplicateGroups = duplicateGroups; }

    public List<FeedbackClassification> getClassifications() { return classifications; }
    public void setClassifications(List<FeedbackClassification> classifications) { this.classifications = classifications; }
}
