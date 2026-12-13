package com.school.lessonplan.ai.feedback;

import java.util.ArrayList;
import java.util.List;

/**
 * Kết quả AI gợi ý mẫu phản hồi nhanh & phân loại cho một góp ý cụ thể.
 */
public class FeedbackReplySuggestionResponse {

    private Long feedbackId;
    private boolean aiPowered;
    private String aiNotice;
    private String aiLabel;
    private String suggestedCategory;
    private String suggestedCategoryLabel;
    private String suggestedPriority;
    private String suggestedPriorityLabel;
    private String suggestedStatus;
    private String suggestedStatusLabel;
    private String draftReply;
    private String internalNote;
    private List<Long> relatedFeedbackIds = new ArrayList<>();

    public Long getFeedbackId() { return feedbackId; }
    public void setFeedbackId(Long feedbackId) { this.feedbackId = feedbackId; }

    public boolean isAiPowered() { return aiPowered; }
    public void setAiPowered(boolean aiPowered) { this.aiPowered = aiPowered; }

    public String getAiNotice() { return aiNotice; }
    public void setAiNotice(String aiNotice) { this.aiNotice = aiNotice; }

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

    public String getSuggestedStatus() { return suggestedStatus; }
    public void setSuggestedStatus(String suggestedStatus) { this.suggestedStatus = suggestedStatus; }

    public String getSuggestedStatusLabel() { return suggestedStatusLabel; }
    public void setSuggestedStatusLabel(String suggestedStatusLabel) { this.suggestedStatusLabel = suggestedStatusLabel; }

    public String getDraftReply() { return draftReply; }
    public void setDraftReply(String draftReply) { this.draftReply = draftReply; }

    public String getInternalNote() { return internalNote; }
    public void setInternalNote(String internalNote) { this.internalNote = internalNote; }

    public List<Long> getRelatedFeedbackIds() { return relatedFeedbackIds; }
    public void setRelatedFeedbackIds(List<Long> relatedFeedbackIds) { this.relatedFeedbackIds = relatedFeedbackIds; }
}
