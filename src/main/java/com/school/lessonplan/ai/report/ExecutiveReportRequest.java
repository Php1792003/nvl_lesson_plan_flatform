package com.school.lessonplan.ai.report;

/**
 * Tham số yêu cầu tổng hợp Báo cáo chuyên môn định kỳ bằng AI (dành cho Ban Giám Hiệu).
 */
public class ExecutiveReportRequest {

    /**
     * Kỳ báo cáo: WEEK (7 ngày qua), MONTH (30 ngày qua), SEMESTER (Học kỳ theo năm học)
     */
    private String periodType = "WEEK";

    /**
     * Năm học (áp dụng khi periodType = SEMESTER), ví dụ: "2026-2027"
     */
    private String schoolYear;

    /**
     * Học kỳ (1 hoặc 2; null = cả năm học)
     */
    private Integer semester;

    /**
     * Bỏ qua cache để yêu cầu AI phân tích lại mới nhất
     */
    private boolean forceRefresh = false;

    public String getPeriodType() { return periodType; }
    public void setPeriodType(String periodType) { this.periodType = periodType; }

    public String getSchoolYear() { return schoolYear; }
    public void setSchoolYear(String schoolYear) { this.schoolYear = schoolYear; }

    public Integer getSemester() { return semester; }
    public void setSemester(Integer semester) { this.semester = semester; }

    public boolean isForceRefresh() { return forceRefresh; }
    public void setForceRefresh(boolean forceRefresh) { this.forceRefresh = forceRefresh; }
}
