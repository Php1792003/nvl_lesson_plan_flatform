package com.school.lessonplan.ai.search;

import java.util.ArrayList;
import java.util.List;

/**
 * Kết quả AI Tìm kiếm ngữ nghĩa trong kho Giáo án mẫu / Yêu thích.
 */
public class SemanticSearchResponse {

    private String query;
    private String scope;
    private boolean aiPowered;
    private String aiNotice;
    private String aiAnswer;
    private int totalCandidatesScanned;
    private List<SemanticSearchResult> results = new ArrayList<>();

    public static class SemanticSearchResult {
        private Long planId;
        private String title;
        private String departmentName;
        private String grade;
        private String schoolYear;
        private int semester;
        private String weekText;
        private String ownerName;
        private boolean favorite;
        private int currentVersionNo;
        private int relevanceScore; // 0 - 100
        private String matchReason;
        private List<String> matchedHighlights = new ArrayList<>();
        private String contentExcerpt;

        public Long getPlanId() { return planId; }
        public void setPlanId(Long planId) { this.planId = planId; }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getDepartmentName() { return departmentName; }
        public void setDepartmentName(String departmentName) { this.departmentName = departmentName; }

        public String getGrade() { return grade; }
        public void setGrade(String grade) { this.grade = grade; }

        public String getSchoolYear() { return schoolYear; }
        public void setSchoolYear(String schoolYear) { this.schoolYear = schoolYear; }

        public int getSemester() { return semester; }
        public void setSemester(int semester) { this.semester = semester; }

        public String getWeekText() { return weekText; }
        public void setWeekText(String weekText) { this.weekText = weekText; }

        public String getOwnerName() { return ownerName; }
        public void setOwnerName(String ownerName) { this.ownerName = ownerName; }

        public boolean isFavorite() { return favorite; }
        public void setFavorite(boolean favorite) { this.favorite = favorite; }

        public int getCurrentVersionNo() { return currentVersionNo; }
        public void setCurrentVersionNo(int currentVersionNo) { this.currentVersionNo = currentVersionNo; }

        public int getRelevanceScore() { return relevanceScore; }
        public void setRelevanceScore(int relevanceScore) { this.relevanceScore = relevanceScore; }

        public String getMatchReason() { return matchReason; }
        public void setMatchReason(String matchReason) { this.matchReason = matchReason; }

        public List<String> getMatchedHighlights() { return matchedHighlights; }
        public void setMatchedHighlights(List<String> matchedHighlights) { this.matchedHighlights = matchedHighlights; }

        public String getContentExcerpt() { return contentExcerpt; }
        public void setContentExcerpt(String contentExcerpt) { this.contentExcerpt = contentExcerpt; }
    }

    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }

    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }

    public boolean isAiPowered() { return aiPowered; }
    public void setAiPowered(boolean aiPowered) { this.aiPowered = aiPowered; }

    public String getAiNotice() { return aiNotice; }
    public void setAiNotice(String aiNotice) { this.aiNotice = aiNotice; }

    public String getAiAnswer() { return aiAnswer; }
    public void setAiAnswer(String aiAnswer) { this.aiAnswer = aiAnswer; }

    public int getTotalCandidatesScanned() { return totalCandidatesScanned; }
    public void setTotalCandidatesScanned(int totalCandidatesScanned) { this.totalCandidatesScanned = totalCandidatesScanned; }

    public List<SemanticSearchResult> getResults() { return results; }
    public void setResults(List<SemanticSearchResult> results) { this.results = results; }
}
