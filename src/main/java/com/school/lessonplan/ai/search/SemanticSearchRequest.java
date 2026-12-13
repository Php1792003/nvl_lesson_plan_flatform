package com.school.lessonplan.ai.search;

/**
 * Yêu cầu tìm kiếm ngữ nghĩa bằng ngôn ngữ tự nhiên trong kho giáo án.
 */
public class SemanticSearchRequest {

    /**
     * Câu hỏi / mô tả bằng ngôn ngữ tự nhiên (VD: "Tìm các giáo án KHTN lớp 8 có thí nghiệm thực hành hoặc tích hợp STEM")
     */
    private String query;

    /**
     * Phạm vi tìm kiếm: FAVORITES (kho giáo án mẫu / yêu thích ⭐ - mặc định) hoặc ALL (tất cả giáo án được phép xem)
     */
    private String scope = "FAVORITES";

    /**
     * Lọc phụ theo bộ môn (tùy chọn)
     */
    private Long departmentId;

    /**
     * Lọc phụ theo khối lớp (tùy chọn, VD: "6", "7", "8", "9")
     */
    private String grade;

    /**
     * Số kết quả tối đa trả về (mặc định 10, tối đa 20)
     */
    private int maxResults = 10;

    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }

    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }

    public Long getDepartmentId() { return departmentId; }
    public void setDepartmentId(Long departmentId) { this.departmentId = departmentId; }

    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }

    public int getMaxResults() { return maxResults; }
    public void setMaxResults(int maxResults) { this.maxResults = maxResults; }
}
