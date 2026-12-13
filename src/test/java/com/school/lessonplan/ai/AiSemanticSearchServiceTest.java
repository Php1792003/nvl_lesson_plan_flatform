package com.school.lessonplan.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.lessonplan.ai.client.AiClient;
import com.school.lessonplan.ai.dto.ExtractedPlanText;
import com.school.lessonplan.ai.search.AiSemanticSearchService;
import com.school.lessonplan.ai.search.SemanticSearchRequest;
import com.school.lessonplan.ai.search.SemanticSearchResponse;
import com.school.lessonplan.department.Department;
import com.school.lessonplan.department.DepartmentGroupService;
import com.school.lessonplan.lessonplan.*;
import com.school.lessonplan.security.CurrentUser;
import com.school.lessonplan.user.User;
import com.school.lessonplan.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiSemanticSearchServiceTest {

    @Mock private LessonPlanRepository lessonPlanRepository;
    @Mock private LessonPlanVersionRepository versionRepository;
    @Mock private LessonPlanAccessService accessService;
    @Mock private DepartmentGroupService departmentGroupService;
    @Mock private PlanTextExtractor planTextExtractor;
    @Mock private AiClient aiClient;

    private AiSemanticSearchService searchService;

    @BeforeEach
    void setUp() {
        searchService = new AiSemanticSearchService(
                lessonPlanRepository, versionRepository, accessService,
                departmentGroupService, planTextExtractor, aiClient, new ObjectMapper()
        );
    }

    private CurrentUser makeAdmin() {
        User u = new User();
        u.setId(1L);
        u.setEmail("admin@school.edu.vn");
        u.setStatus(UserStatus.ACTIVE);
        return new CurrentUser(u, Set.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    private LessonPlan makePlan(Long id, String title, String deptName, String grade, boolean fav) {
        Department d = new Department();
        d.setId(id);
        d.setName(deptName);
        LessonPlan p = new LessonPlan();
        p.setId(id);
        p.setTitle(title);
        p.setDepartment(d);
        p.setGrade(grade);
        p.setSchoolYear("2026-2027");
        p.setSemester(1);
        p.setFavorite(fav);
        p.setOwnerSnapshotName("Cô Trinh");
        return p;
    }

    @Test
    @DisplayName("AI Semantic Search trả về đúng giáo án KHTN lớp 8 tích hợp STEM theo nội dung file")
    void semanticSearchMatchesByExtractedContentAndAiRanking() {
        CurrentUser admin = makeAdmin();
        LessonPlan stemPlan = makePlan(10L, "Chủ đề Khối lượng riêng", "KHTN1", "8", true);
        LessonPlan litPlan = makePlan(11L, "Truyện ngắn Lão Hạc", "Ngữ văn", "8", true);

        LessonPlanVersion v1 = new LessonPlanVersion();
        v1.setId(101L);
        v1.setSha256("abc123");
        v1.setOriginalFilename("khtn8_stem.docx");

        when(lessonPlanRepository.findAllFavoritesWithDetails(any())).thenReturn(List.of(stemPlan, litPlan));
        when(accessService.canView(admin, stemPlan)).thenReturn(true);
        when(accessService.canView(admin, litPlan)).thenReturn(true);
        when(versionRepository.findCurrentVersion(10L)).thenReturn(Optional.of(v1));
        when(versionRepository.findCurrentVersion(11L)).thenReturn(Optional.empty());
        when(versionRepository.findByPlanIdOrderByVersionNoDesc(11L)).thenReturn(List.of());
        when(planTextExtractor.extract(v1)).thenReturn(new ExtractedPlanText(
                "Hoạt động 3: Học sinh thực hành thí nghiệm đo khối lượng riêng và thiết kế mô hình tàu ngầm mini theo quy trình STEM.",
                118, 4, "khtn8_stem.docx", "docx"
        ));

        when(aiClient.isConfigured()).thenReturn(true);
        when(aiClient.complete(anyString(), anyString())).thenReturn("""
                {
                  "ai_answer": "Tìm thấy 1 giáo án mẫu KHTN lớp 8 có thí nghiệm thực hành và tích hợp STEM.",
                  "matches": [
                    {
                      "plan_id": 10,
                      "relevance_score": 95,
                      "match_reason": "Giáo án KHTN1 khối 8 có hoạt động thí nghiệm đo khối lượng riêng kết hợp chế tạo mô hình STEM.",
                      "matched_highlights": ["KHTN lớp 8", "Thí nghiệm thực hành", "STEM"]
                    }
                  ]
                }
                """);

        SemanticSearchRequest req = new SemanticSearchRequest();
        req.setQuery("Tìm các giáo án KHTN lớp 8 có thí nghiệm thực hành hoặc tích hợp STEM");
        req.setScope("FAVORITES");

        SemanticSearchResponse resp = searchService.search(req, admin);

        assertTrue(resp.isAiPowered());
        assertEquals(2, resp.getTotalCandidatesScanned());
        assertEquals(1, resp.getResults().size());
        assertEquals(10L, resp.getResults().get(0).getPlanId());
        assertEquals(95, resp.getResults().get(0).getRelevanceScore());
    }

    @Test
    @DisplayName("Fallback cục bộ vẫn tìm đúng giáo án STEM KHTN lớp 8 bằng mở rộng từ đồng nghĩa khi AI tắt")
    void localFallbackMatchesStemAndRespectsAccessControl() {
        CurrentUser admin = makeAdmin();
        LessonPlan allowedPlan = makePlan(20L, "Thực hành thí nghiệm áp suất chất lỏng", "KHTN", "8", true);
        LessonPlan blockedPlan = makePlan(21L, "Thí nghiệm STEM bí mật", "KHTN", "8", true);

        when(lessonPlanRepository.findAllFavoritesWithDetails(any())).thenReturn(List.of(allowedPlan, blockedPlan));
        when(accessService.canView(admin, allowedPlan)).thenReturn(true);
        when(accessService.canView(admin, blockedPlan)).thenReturn(false);
        when(versionRepository.findCurrentVersion(20L)).thenReturn(Optional.empty());
        when(versionRepository.findByPlanIdOrderByVersionNoDesc(20L)).thenReturn(List.of());
        when(aiClient.isConfigured()).thenReturn(false);

        SemanticSearchRequest req = new SemanticSearchRequest();
        req.setQuery("Giáo án KHTN lớp 8 thí nghiệm STEM");
        req.setScope("FAVORITES");

        SemanticSearchResponse resp = searchService.search(req, admin);

        assertFalse(resp.isAiPowered());
        assertEquals(1, resp.getTotalCandidatesScanned());
        assertEquals(1, resp.getResults().size());
        assertEquals(20L, resp.getResults().get(0).getPlanId());
    }
}
