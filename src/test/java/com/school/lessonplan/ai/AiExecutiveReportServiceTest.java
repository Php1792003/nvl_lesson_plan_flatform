package com.school.lessonplan.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.lessonplan.ai.client.AiClient;
import com.school.lessonplan.ai.report.AiExecutiveReportService;
import com.school.lessonplan.ai.report.ExecutiveReportRequest;
import com.school.lessonplan.ai.report.ExecutiveReportResponse;
import com.school.lessonplan.audit.AuditService;
import com.school.lessonplan.department.Department;
import com.school.lessonplan.department.DepartmentGroupService;
import com.school.lessonplan.department.DepartmentRepository;
import com.school.lessonplan.evaluation.Evaluation;
import com.school.lessonplan.evaluation.EvaluationRepository;
import com.school.lessonplan.lessonplan.LessonPlan;
import com.school.lessonplan.lessonplan.LessonPlanRepository;
import com.school.lessonplan.user.User;
import com.school.lessonplan.user.UserRepository;
import com.school.lessonplan.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiExecutiveReportServiceTest {

    @Mock private LessonPlanRepository lessonPlanRepository;
    @Mock private EvaluationRepository evaluationRepository;
    @Mock private UserRepository userRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private AiClient aiClient;
    @Mock private AuditService auditService;

    private AiExecutiveReportService reportService;

    @BeforeEach
    void setUp() {
        DepartmentGroupService groupService = new DepartmentGroupService(departmentRepository, userRepository);
        reportService = new AiExecutiveReportService(
                lessonPlanRepository, evaluationRepository, userRepository,
                groupService, aiClient, new ObjectMapper(), auditService
        );
    }

    private LessonPlan makePlan(Long id, String title, String deptName, Long ownerId, boolean fav) {
        Department d = new Department();
        d.setId(id);
        d.setName(deptName);

        User owner = new User();
        owner.setId(ownerId);
        owner.setLastName("Nguyễn");
        owner.setGivenName("An");
        owner.setDepartment(d);

        LessonPlan p = new LessonPlan();
        p.setId(id);
        p.setTitle(title);
        p.setDepartment(d);
        p.setOwner(owner);
        p.setGrade("8");
        p.setSchoolYear("2026-2027");
        p.setSemester(1);
        p.setFavorite(fav);
        p.setCreatedAt(Instant.now());
        return p;
    }

    @Test
    @DisplayName("Tổng hợp báo cáo chuyên môn AI phân nhóm đúng 5 tổ và xuất file Word hợp lệ")
    void generateReportWithAiAndExportDocx() throws Exception {
        LessonPlan p1 = makePlan(1L, "Bài 1: Hàm số bậc nhất", "Toán học", 10L, true);
        LessonPlan p2 = makePlan(2L, "Bài 2: Thí nghiệm áp suất", "KHTN1", 11L, false);

        Evaluation e1 = new Evaluation();
        e1.setId(100L);
        e1.setPlan(p1);
        e1.setReviewerNameSnapshot("Cô Hằng");
        e1.setContent("Giáo án trình bày rõ mục tiêu, cần bổ sung tiêu chí đánh giá hoạt động vận dụng.");
        e1.setCreatedAt(Instant.now());

        when(lessonPlanRepository.findWithDetailsByCreatedAtBetween(any(), any())).thenReturn(List.of(p1, p2));
        when(evaluationRepository.findByCreatedAtBetweenWithDetails(any(), any())).thenReturn(List.of(e1));
        when(userRepository.findByStatusWithDepartmentAndRoles(UserStatus.ACTIVE)).thenReturn(List.of(p1.getOwner(), p2.getOwner()));
        when(aiClient.isConfigured()).thenReturn(true);
        when(aiClient.complete(anyString(), anyString())).thenReturn("""
                {
                  "executive_summary": "Toàn trường duy trì nề nếp nộp giáo án ổn định với tỷ lệ thẩm định đạt 50%.",
                  "trend_analysis": "Số lượng nộp bài tăng đều trong 2 tuần gần đây.",
                  "top_performing_groups": ["Tổ Toán - Tin đạt tỷ lệ duyệt 100% và có 1 giáo án mẫu."],
                  "group_highlights": {"TOAN_TIN": "Dẫn đầu tiến độ thẩm định.", "KHTN": "Cần đẩy nhanh nhận xét."},
                  "top_limitations": [
                    {
                      "title": "Thiếu rubric đánh giá hoạt động vận dụng",
                      "description": "Một số bài chưa nêu rõ tiêu chí đánh giá sản phẩm học tập.",
                      "affected_groups": "Tổ Toán - Tin",
                      "severity": "TRUNG_BINH",
                      "suggested_action": "Bổ sung bảng kiểm đánh giá cuối hoạt động 4."
                    }
                  ],
                  "action_items": ["Biểu dương Tổ Toán - Tin trong họp giao ban.", "Đôn đốc Tổ KHTN hoàn tất duyệt bài."]
                }
                """);

        ExecutiveReportRequest req = new ExecutiveReportRequest();
        req.setPeriodType("WEEK");
        req.setForceRefresh(true);

        ExecutiveReportResponse resp = reportService.generateReport(req);

        assertTrue(resp.isAiPowered());
        assertEquals(2, resp.getMetrics().getTotalPlans());
        assertEquals(1, resp.getMetrics().getEvaluatedPlansCount());
        assertEquals(50.0, resp.getMetrics().getEvaluatedPlanRate());
        assertEquals(1, resp.getTopLimitations().size());
        assertEquals(2, resp.getActionItems().size());

        byte[] docx = reportService.exportReportToDocx(resp);
        assertNotNull(docx);
        assertTrue(docx.length > 1000, "File Word xuất ra phải có dữ liệu hợp lệ");
    }

    @Test
    @DisplayName("Fallback sang tổng hợp thống kê khi AI chưa cấu hình API key")
    void fallbackStatisticalSummaryWhenAiNotConfigured() {
        LessonPlan p1 = makePlan(1L, "Bài 1: Văn bản nghị luận", "Ngữ văn", 20L, false);

        when(lessonPlanRepository.findWithDetailsByCreatedAtBetween(any(), any())).thenReturn(List.of(p1));
        when(evaluationRepository.findByCreatedAtBetweenWithDetails(any(), any())).thenReturn(List.of());
        when(userRepository.findByStatusWithDepartmentAndRoles(UserStatus.ACTIVE)).thenReturn(List.of(p1.getOwner()));
        when(aiClient.isConfigured()).thenReturn(false);

        ExecutiveReportRequest req = new ExecutiveReportRequest();
        req.setPeriodType("MONTH");
        req.setForceRefresh(true);

        ExecutiveReportResponse resp = reportService.generateReport(req);

        assertFalse(resp.isAiPowered());
        assertNotNull(resp.getAiNotice());
        assertNotNull(resp.getExecutiveSummary());
        assertFalse(resp.getActionItems().isEmpty());
    }
}
