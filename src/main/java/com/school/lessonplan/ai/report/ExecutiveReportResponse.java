package com.school.lessonplan.ai.report;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Kết quả Báo cáo tổng hợp chuyên môn định kỳ do AI biên soạn cho cuộc họp giao ban BGH.
 */
public class ExecutiveReportResponse {

    private String reportTitle;
    private String periodType;
    private String periodLabel;
    private Instant generatedAt;
    private boolean aiPowered;
    private String aiNotice;
    private boolean cached;

    private ReportMetrics metrics = new ReportMetrics();
    private List<GroupPerformanceStat> groupStats = new ArrayList<>();
    private List<WeeklyTrendPoint> weeklyTrend = new ArrayList<>();

    private String executiveSummary;
    private String trendAnalysis;
    private List<String> topPerformingGroups = new ArrayList<>();
    private List<CommonLimitation> topLimitations = new ArrayList<>();
    private List<String> actionItems = new ArrayList<>();

    public static class ReportMetrics {
        private int totalPlans;
        private int totalEvaluations;
        private int evaluatedPlansCount;
        private double evaluatedPlanRate;
        private int favoritePlansCount;
        private int revisedPlansCount;
        private int activeSubmittingTeachers;
        private int totalActiveTeachers;

        public int getTotalPlans() { return totalPlans; }
        public void setTotalPlans(int totalPlans) { this.totalPlans = totalPlans; }

        public int getTotalEvaluations() { return totalEvaluations; }
        public void setTotalEvaluations(int totalEvaluations) { this.totalEvaluations = totalEvaluations; }

        public int getEvaluatedPlansCount() { return evaluatedPlansCount; }
        public void setEvaluatedPlansCount(int evaluatedPlansCount) { this.evaluatedPlansCount = evaluatedPlansCount; }

        public double getEvaluatedPlanRate() { return evaluatedPlanRate; }
        public void setEvaluatedPlanRate(double evaluatedPlanRate) { this.evaluatedPlanRate = evaluatedPlanRate; }

        public int getFavoritePlansCount() { return favoritePlansCount; }
        public void setFavoritePlansCount(int favoritePlansCount) { this.favoritePlansCount = favoritePlansCount; }

        public int getRevisedPlansCount() { return revisedPlansCount; }
        public void setRevisedPlansCount(int revisedPlansCount) { this.revisedPlansCount = revisedPlansCount; }

        public int getActiveSubmittingTeachers() { return activeSubmittingTeachers; }
        public void setActiveSubmittingTeachers(int activeSubmittingTeachers) { this.activeSubmittingTeachers = activeSubmittingTeachers; }

        public int getTotalActiveTeachers() { return totalActiveTeachers; }
        public void setTotalActiveTeachers(int totalActiveTeachers) { this.totalActiveTeachers = totalActiveTeachers; }
    }

    public static class GroupPerformanceStat {
        private String groupKey;
        private String groupName;
        private int planCount;
        private int evaluatedPlanCount;
        private int evaluationCount;
        private double evaluatedRate;
        private int favoriteCount;
        private int revisedCount;
        private int submittingTeachers;
        private int totalTeachers;
        private String ratingLevel; // XUAT_SAC, TOT, CAN_CAI_THIEN, CHUA_CO_DU_LIEU
        private String aiHighlight;

        public String getGroupKey() { return groupKey; }
        public void setGroupKey(String groupKey) { this.groupKey = groupKey; }

        public String getGroupName() { return groupName; }
        public void setGroupName(String groupName) { this.groupName = groupName; }

        public int getPlanCount() { return planCount; }
        public void setPlanCount(int planCount) { this.planCount = planCount; }

        public int getEvaluatedPlanCount() { return evaluatedPlanCount; }
        public void setEvaluatedPlanCount(int evaluatedPlanCount) { this.evaluatedPlanCount = evaluatedPlanCount; }

        public int getEvaluationCount() { return evaluationCount; }
        public void setEvaluationCount(int evaluationCount) { this.evaluationCount = evaluationCount; }

        public double getEvaluatedRate() { return evaluatedRate; }
        public void setEvaluatedRate(double evaluatedRate) { this.evaluatedRate = evaluatedRate; }

        public int getFavoriteCount() { return favoriteCount; }
        public void setFavoriteCount(int favoriteCount) { this.favoriteCount = favoriteCount; }

        public int getRevisedCount() { return revisedCount; }
        public void setRevisedCount(int revisedCount) { this.revisedCount = revisedCount; }

        public int getSubmittingTeachers() { return submittingTeachers; }
        public void setSubmittingTeachers(int submittingTeachers) { this.submittingTeachers = submittingTeachers; }

        public int getTotalTeachers() { return totalTeachers; }
        public void setTotalTeachers(int totalTeachers) { this.totalTeachers = totalTeachers; }

        public String getRatingLevel() { return ratingLevel; }
        public void setRatingLevel(String ratingLevel) { this.ratingLevel = ratingLevel; }

        public String getAiHighlight() { return aiHighlight; }
        public void setAiHighlight(String aiHighlight) { this.aiHighlight = aiHighlight; }
    }

    public static class WeeklyTrendPoint {
        private String label;
        private int planCount;
        private int evaluationCount;

        public WeeklyTrendPoint() {}

        public WeeklyTrendPoint(String label, int planCount, int evaluationCount) {
            this.label = label;
            this.planCount = planCount;
            this.evaluationCount = evaluationCount;
        }

        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }

        public int getPlanCount() { return planCount; }
        public void setPlanCount(int planCount) { this.planCount = planCount; }

        public int getEvaluationCount() { return evaluationCount; }
        public void setEvaluationCount(int evaluationCount) { this.evaluationCount = evaluationCount; }
    }

    public static class CommonLimitation {
        private String title;
        private String description;
        private String affectedGroups;
        private String severity; // CAO, TRUNG_BINH, THAP
        private String suggestedAction;

        public CommonLimitation() {}

        public CommonLimitation(String title, String description, String affectedGroups, String severity, String suggestedAction) {
            this.title = title;
            this.description = description;
            this.affectedGroups = affectedGroups;
            this.severity = severity;
            this.suggestedAction = suggestedAction;
        }

        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }

        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }

        public String getAffectedGroups() { return affectedGroups; }
        public void setAffectedGroups(String affectedGroups) { this.affectedGroups = affectedGroups; }

        public String getSeverity() { return severity; }
        public void setSeverity(String severity) { this.severity = severity; }

        public String getSuggestedAction() { return suggestedAction; }
        public void setSuggestedAction(String suggestedAction) { this.suggestedAction = suggestedAction; }
    }

    // === Getters & Setters ===
    public String getReportTitle() { return reportTitle; }
    public void setReportTitle(String reportTitle) { this.reportTitle = reportTitle; }

    public String getPeriodType() { return periodType; }
    public void setPeriodType(String periodType) { this.periodType = periodType; }

    public String getPeriodLabel() { return periodLabel; }
    public void setPeriodLabel(String periodLabel) { this.periodLabel = periodLabel; }

    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }

    public boolean isAiPowered() { return aiPowered; }
    public void setAiPowered(boolean aiPowered) { this.aiPowered = aiPowered; }

    public String getAiNotice() { return aiNotice; }
    public void setAiNotice(String aiNotice) { this.aiNotice = aiNotice; }

    public boolean isCached() { return cached; }
    public void setCached(boolean cached) { this.cached = cached; }

    public ReportMetrics getMetrics() { return metrics; }
    public void setMetrics(ReportMetrics metrics) { this.metrics = metrics; }

    public List<GroupPerformanceStat> getGroupStats() { return groupStats; }
    public void setGroupStats(List<GroupPerformanceStat> groupStats) { this.groupStats = groupStats; }

    public List<WeeklyTrendPoint> getWeeklyTrend() { return weeklyTrend; }
    public void setWeeklyTrend(List<WeeklyTrendPoint> weeklyTrend) { this.weeklyTrend = weeklyTrend; }

    public String getExecutiveSummary() { return executiveSummary; }
    public void setExecutiveSummary(String executiveSummary) { this.executiveSummary = executiveSummary; }

    public String getTrendAnalysis() { return trendAnalysis; }
    public void setTrendAnalysis(String trendAnalysis) { this.trendAnalysis = trendAnalysis; }

    public List<String> getTopPerformingGroups() { return topPerformingGroups; }
    public void setTopPerformingGroups(List<String> topPerformingGroups) { this.topPerformingGroups = topPerformingGroups; }

    public List<CommonLimitation> getTopLimitations() { return topLimitations; }
    public void setTopLimitations(List<CommonLimitation> topLimitations) { this.topLimitations = topLimitations; }

    public List<String> getActionItems() { return actionItems; }
    public void setActionItems(List<String> actionItems) { this.actionItems = actionItems; }
}
