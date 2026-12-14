package com.school.lessonplan.department;

import com.school.lessonplan.campus.Campus;
import com.school.lessonplan.common.exception.ResourceNotFoundException;
import com.school.lessonplan.evaluation.Evaluation;
import com.school.lessonplan.evaluation.EvaluationRepository;
import com.school.lessonplan.lessonplan.LessonPlan;
import com.school.lessonplan.lessonplan.LessonPlanRepository;
import com.school.lessonplan.lessonplan.LessonPlanVersion;
import com.school.lessonplan.role.Role;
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
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DepartmentHeadMonitorServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private LessonPlanRepository lessonPlanRepository;
    @Mock private EvaluationRepository evaluationRepository;

    private DepartmentGroupService departmentGroupService;
    private DepartmentHeadMonitorService monitorService;

    @BeforeEach
    void setUp() {
        departmentGroupService = new DepartmentGroupService(departmentRepository, userRepository);
        monitorService = new DepartmentHeadMonitorService(
            userRepository, departmentRepository, departmentGroupService, lessonPlanRepository, evaluationRepository
        );
    }

    @Test
    @DisplayName("Phân loại chính xác 5 mức độ tích cực duyệt giáo án của Tổ trưởng chuyên môn")
    void classifyActivityCoversAllLevels() {
        assertEquals(DepartmentHeadMonitorService.ActivityLevel.NO_PLANS,
            DepartmentHeadMonitorService.classifyActivity(0, 0, 0, 0, null));

        assertEquals(DepartmentHeadMonitorService.ActivityLevel.VERY_ACTIVE,
            DepartmentHeadMonitorService.classifyActivity(10, 2, 8, 80, 2L));

        assertEquals(DepartmentHeadMonitorService.ActivityLevel.ACTIVE,
            DepartmentHeadMonitorService.classifyActivity(10, 5, 5, 50, 10L));

        assertEquals(DepartmentHeadMonitorService.ActivityLevel.NEEDS_REMINDER,
            DepartmentHeadMonitorService.classifyActivity(10, 8, 2, 20, 3L));

        assertEquals(DepartmentHeadMonitorService.ActivityLevel.NEEDS_REMINDER,
            DepartmentHeadMonitorService.classifyActivity(10, 2, 8, 80, 20L));

        assertEquals(DepartmentHeadMonitorService.ActivityLevel.INACTIVE,
            DepartmentHeadMonitorService.classifyActivity(6, 4, 0, 0, null));
    }

    @Test
    @DisplayName("Tổng hợp đúng danh sách Tổ trưởng chuyên môn, loại trừ BGH và tính đúng tỷ lệ review theo tổ hợp môn")
    void getOverviewComputesSubjectGroupCoverageCorrectly() {
        Department toan = dept(1L, "Toán học");
        Department tin = dept(2L, "Tin học");
        Department anh = dept(3L, "Tiếng Anh");
        Campus mainCampus = new Campus();
        mainCampus.setId(1L);
        mainCampus.setName("Điểm trường chính");

        Role adminRole = role(1L, "ADMIN", "Ban Giám Hiệu");
        Role headRole = role(2L, "TO_TRUONG", "Tổ trưởng chuyên môn");
        Role teacherRole = role(3L, "TEACHER", "Giáo viên");

        User bgh = user(1L, "Ban", "Giám Hiệu", "bgh@school.edu.vn", toan, mainCampus, Set.of(adminRole));
        User headToan = user(2L, "Nguyễn Thị", "Hằng", "hang@school.edu.vn", toan, mainCampus, Set.of(headRole));
        User headAnh = user(3L, "Trần Thị", "Liên", "lien@school.edu.vn", anh, mainCampus, Set.of(headRole));
        User gvTin = user(4L, "Lê", "Nam", "nam@school.edu.vn", tin, mainCampus, Set.of(teacherRole));

        Instant now = Instant.now();
        LessonPlan pToan = plan(101L, "Đại số 8", toan, headToan, now.minus(2, ChronoUnit.DAYS));
        LessonPlan pTin = plan(102L, "Thuật toán 8", tin, gvTin, now.minus(1, ChronoUnit.DAYS));
        LessonPlan pAnh = plan(103L, "Unit 5 English 9", anh, headAnh, now.minus(3, ChronoUnit.DAYS));

        Evaluation e1 = eval(1001L, pToan, headToan, "Giáo án thiết kế hoạt động rõ ràng, đúng mục tiêu.", now.minus(1, ChronoUnit.DAYS));
        Evaluation e2 = eval(1002L, pTin, headToan, "Bổ sung thêm phiếu học tập phần luyện tập.", now.minus(6, ChronoUnit.HOURS));

        when(userRepository.findAllWithRolesPermissionsAndOrg()).thenReturn(List.of(bgh, headToan, headAnh, gvTin));
        when(departmentRepository.findAll()).thenReturn(List.of(toan, tin, anh));
        when(lessonPlanRepository.findAllWithDetailsSince(any())).thenReturn(List.of(pToan, pTin, pAnh));
        when(evaluationRepository.findEvaluatedPlanIdsByPlanCreatedSince(any())).thenReturn(Set.of(101L, 102L));
        when(evaluationRepository.findByReviewerIdsSince(anyCollection(), any())).thenReturn(List.of(e1, e2));
        when(evaluationRepository.findAllTimeStatsByReviewerIds(anyCollection())).thenReturn(
            Collections.singletonList(new Object[]{2L, e2.getCreatedAt(), 12L})
        );

        DepartmentHeadMonitorService.DepartmentHeadOverview overview =
            monitorService.getOverview("30d", null, null, null, "group");

        // Loại trừ BGH và GV thường -> còn đúng 2 Tổ trưởng chuyên môn
        assertEquals(2, overview.totalHeads());
        assertEquals(1, overview.activeOrVeryActiveCount());
        assertEquals(1, overview.needsAttentionCount());
        assertEquals(2, overview.coveredCoreGroupsCount());
        assertEquals(3, overview.unassignedGroupNames().size()); // KHTN, Văn-GDCD, LSĐL chưa gán

        DepartmentHeadMonitorService.DepartmentHeadSummary hangSummary = overview.heads().stream()
            .filter(h -> h.userId().equals(2L)).findFirst().orElseThrow();
        assertEquals("Tổ Toán - Tin", hangSummary.subjectGroupName());
        assertEquals(2L, hangSummary.totalPlansInGroup()); // gồm cả Toán + Tin
        assertEquals(2L, hangSummary.reviewedPlansByHead());
        assertEquals(0L, hangSummary.unreviewedPlansInGroup());
        assertEquals(100, hangSummary.reviewCoveragePercent());
        assertEquals(DepartmentHeadMonitorService.ActivityLevel.VERY_ACTIVE, hangSummary.activityLevel());

        DepartmentHeadMonitorService.DepartmentHeadSummary lienSummary = overview.heads().stream()
            .filter(h -> h.userId().equals(3L)).findFirst().orElseThrow();
        assertEquals("Tổ Tiếng Anh", lienSummary.subjectGroupName());
        assertEquals(1L, lienSummary.totalPlansInGroup());
        assertEquals(0L, lienSummary.reviewedPlansByHead());
        assertEquals(1L, lienSummary.unreviewedPlansInGroup());
        assertEquals(DepartmentHeadMonitorService.ActivityLevel.INACTIVE, lienSummary.activityLevel());
    }

    @Test
    @DisplayName("Trang chi tiết từ chối nếu user không phải Tổ trưởng chuyên môn")
    void getDetailRejectsNonDepartmentHead() {
        Role teacherRole = role(3L, "TEACHER", "Giáo viên");
        User teacher = user(99L, "Phạm", "Bình", "binh@school.edu.vn", dept(1L, "Toán học"), null, Set.of(teacherRole));
        when(userRepository.findByIdWithRolesAndPermissions(99L)).thenReturn(Optional.of(teacher));

        assertThrows(ResourceNotFoundException.class,
            () -> monitorService.getDepartmentHeadDetail(99L, "30d"));
    }

    private static Department dept(Long id, String name) {
        Department d = new Department();
        d.setId(id);
        d.setName(name);
        return d;
    }

    private static Role role(Long id, String code, String name) {
        Role r = new Role();
        r.setId(id);
        r.setCode(code);
        r.setName(name);
        return r;
    }

    private static User user(Long id, String lastName, String givenName, String email,
                             Department dept, Campus campus, Set<Role> roles) {
        User u = new User();
        u.setId(id);
        u.setLastName(lastName);
        u.setGivenName(givenName);
        u.setEmail(email);
        u.setDepartment(dept);
        u.setCampus(campus);
        u.setStatus(UserStatus.ACTIVE);
        u.setRoles(new HashSet<>(roles));
        return u;
    }

    private static LessonPlan plan(Long id, String title, Department dept, User owner, Instant createdAt) {
        LessonPlan lp = new LessonPlan();
        lp.setId(id);
        lp.setTitle(title);
        lp.setDepartment(dept);
        lp.setOwner(owner);
        lp.setCreatedAt(createdAt);
        lp.setGrade("8");
        return lp;
    }

    private static Evaluation eval(Long id, LessonPlan plan, User reviewer, String content, Instant createdAt) {
        Evaluation e = new Evaluation();
        e.setId(id);
        e.setPlan(plan);
        e.setReviewer(reviewer);
        e.setReviewerNameSnapshot(reviewer.getFullName());
        e.setContent(content);
        e.setCreatedAt(createdAt);
        LessonPlanVersion v = new LessonPlanVersion();
        v.setVersionNo(1);
        e.setVersion(v);
        return e;
    }
}
