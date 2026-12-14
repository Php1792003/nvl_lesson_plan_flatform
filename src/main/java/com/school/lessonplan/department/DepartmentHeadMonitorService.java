package com.school.lessonplan.department;

import com.school.lessonplan.common.exception.ResourceNotFoundException;
import com.school.lessonplan.evaluation.Evaluation;
import com.school.lessonplan.evaluation.EvaluationRepository;
import com.school.lessonplan.lessonplan.LessonPlan;
import com.school.lessonplan.lessonplan.LessonPlanRepository;
import com.school.lessonplan.user.User;
import com.school.lessonplan.user.UserRepository;
import com.school.lessonplan.user.UserStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class DepartmentHeadMonitorService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    public static final List<DepartmentGroupService.SubjectGroup> CORE_GROUPS = List.of(
        DepartmentGroupService.SubjectGroup.TOAN_TIN,
        DepartmentGroupService.SubjectGroup.KHTN,
        DepartmentGroupService.SubjectGroup.VAN_GDCD,
        DepartmentGroupService.SubjectGroup.LSDL,
        DepartmentGroupService.SubjectGroup.TIENG_ANH
    );

    public enum ActivityLevel {
        VERY_ACTIVE("Rất tích cực", "very-active", 1,
            "Tỷ lệ duyệt ≥ 70% (hoặc ≥ 15 lượt trong kỳ) và có hoạt động trong 7 ngày gần nhất."),
        ACTIVE("Tích cực", "active", 2,
            "Tỷ lệ duyệt 40% – 69% (hoặc ≥ 5 lượt trong kỳ) và có hoạt động trong 14 ngày gần nhất."),
        NEEDS_REMINDER("Cần nhắc nhở", "needs-reminder", 3,
            "Tỷ lệ duyệt dưới 40% hoặc đã quá 14 ngày chưa có nhận xét mới."),
        INACTIVE("Chưa tích cực", "inactive", 4,
            "Chưa có lượt nhận xét nào trong kỳ dù tổ có giáo án chưa được duyệt."),
        NO_PLANS("Chưa phát sinh giáo án", "no-plans", 5,
            "Trong khoảng thời gian chọn, tổ chưa phát sinh giáo án mới cần duyệt.");

        private final String label;
        private final String cssClass;
        private final int rank;
        private final String description;

        ActivityLevel(String label, String cssClass, int rank, String description) {
            this.label = label;
            this.cssClass = cssClass;
            this.rank = rank;
            this.description = description;
        }

        public String getLabel() { return label; }
        public String getCssClass() { return cssClass; }
        public int getRank() { return rank; }
        public String getDescription() { return description; }
    }

    public record DepartmentHeadSummary(
        Long userId,
        String fullName,
        String email,
        UserStatus status,
        String subjectGroupCode,
        String subjectGroupName,
        String departmentName,
        String campusName,
        List<String> managedDepartmentNames,
        long teacherCountInGroup,
        long totalPlansInGroup,
        long reviewedPlansByHead,
        long unreviewedPlansInGroup,
        long totalEvaluationsInPeriod,
        int reviewCoveragePercent,
        int activeReviewDays,
        int avgReviewLength,
        long totalEvaluationsAllTime,
        Instant lastReviewedAt,
        Long daysSinceLastReview,
        String lastReviewedText,
        ActivityLevel activityLevel
    ) {}

    public record GroupCoverageSummary(
        String groupCode,
        String groupName,
        List<String> headNames,
        int headCount,
        long totalPlansInPeriod,
        long unreviewedPlansInPeriod,
        boolean hasAssignedHead
    ) {}

    public record DepartmentHeadOverview(
        String period,
        String periodLabel,
        int totalHeads,
        int activeOrVeryActiveCount,
        int needsAttentionCount,
        int coveredCoreGroupsCount,
        int totalCoreGroups,
        long totalEvaluationsByHeads,
        int avgCoveragePercent,
        List<DepartmentHeadSummary> heads,
        List<GroupCoverageSummary> groupSummaries,
        List<String> unassignedGroupNames
    ) {}

    public record ReviewHistoryItem(
        Long evaluationId,
        Long planId,
        String planTitle,
        String teacherName,
        String departmentName,
        Integer versionNo,
        String contentExcerpt,
        String contentFull,
        Instant createdAt,
        boolean edited
    ) {}

    public record PendingPlanItem(
        Long planId,
        String title,
        String teacherName,
        String departmentName,
        String grade,
        String weekRange,
        Instant createdAt,
        long daysWaiting
    ) {}

    public record DepartmentHeadDetail(
        DepartmentHeadSummary summary,
        String period,
        String periodLabel,
        List<ReviewHistoryItem> recentReviews,
        List<PendingPlanItem> pendingPlans
    ) {}

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final DepartmentGroupService departmentGroupService;
    private final LessonPlanRepository lessonPlanRepository;
    private final EvaluationRepository evaluationRepository;

    public DepartmentHeadMonitorService(UserRepository userRepository,
                                        DepartmentRepository departmentRepository,
                                        DepartmentGroupService departmentGroupService,
                                        LessonPlanRepository lessonPlanRepository,
                                        EvaluationRepository evaluationRepository) {
        this.userRepository = userRepository;
        this.departmentRepository = departmentRepository;
        this.departmentGroupService = departmentGroupService;
        this.lessonPlanRepository = lessonPlanRepository;
        this.evaluationRepository = evaluationRepository;
    }

    @Transactional(readOnly = true)
    public DepartmentHeadOverview getOverview(String periodParam,
                                              String groupFilter,
                                              String levelFilter,
                                              String search,
                                              String sortBy) {
        String period = normalizePeriod(periodParam);
        String periodLabel = getPeriodLabel(period);
        Instant now = Instant.now();
        Instant since = resolveSince(period, now);

        List<User> allUsers = userRepository.findAllWithRolesPermissionsAndOrg();
        List<Department> allDepartments = departmentRepository.findAll();

        // Lọc ra tất cả Tổ trưởng chuyên môn (không bao gồm Ban Giám Hiệu)
        List<User> headUsers = allUsers.stream()
            .filter(departmentGroupService::isDepartmentHead)
            .toList();

        // Đếm số giáo viên đang hoạt động theo từng bộ môn (để tính quy mô mỗi tổ)
        Map<Long, Long> activeUsersByDeptId = allUsers.stream()
            .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.getDepartment() != null)
            .collect(Collectors.groupingBy(u -> u.getDepartment().getId(), Collectors.counting()));

        // Tải toàn bộ giáo án trong kỳ + tập planId đã có nhận xét (an toàn với giới hạn 2100 tham số SQL Server)
        List<LessonPlan> plansInPeriod = lessonPlanRepository.findAllWithDetailsSince(since);
        Set<Long> evaluatedPlanIds = evaluationRepository.findEvaluatedPlanIdsByPlanCreatedSince(since);

        // Tải toàn bộ nhận xét của đội ngũ Tổ trưởng trong kỳ & thống kê all-time
        List<Long> headIds = headUsers.stream().map(User::getId).toList();
        Map<Long, List<Evaluation>> evalsByHeadId = new HashMap<>();
        Map<Long, Instant> lastReviewedByHeadId = new HashMap<>();
        Map<Long, Long> allTimeCountByHeadId = new HashMap<>();

        if (!headIds.isEmpty()) {
            List<Evaluation> evalsInPeriod = evaluationRepository.findByReviewerIdsSince(headIds, since);
            for (Evaluation e : evalsInPeriod) {
                if (e.getReviewer() != null) {
                    evalsByHeadId.computeIfAbsent(e.getReviewer().getId(), k -> new ArrayList<>()).add(e);
                }
            }

            List<Object[]> allTimeStats = evaluationRepository.findAllTimeStatsByReviewerIds(headIds);
            for (Object[] row : allTimeStats) {
                Long reviewerId = ((Number) row[0]).longValue();
                Instant lastAt = (Instant) row[1];
                long totalCount = row[2] != null ? ((Number) row[2]).longValue() : 0L;
                lastReviewedByHeadId.put(reviewerId, lastAt);
                allTimeCountByHeadId.put(reviewerId, totalCount);
            }
        }

        // Tính chỉ số chi tiết cho từng Tổ trưởng
        List<DepartmentHeadSummary> allSummaries = new ArrayList<>();
        for (User head : headUsers) {
            allSummaries.add(buildSummary(
                head,
                allDepartments,
                activeUsersByDeptId,
                plansInPeriod,
                evaluatedPlanIds,
                evalsByHeadId.getOrDefault(head.getId(), Collections.emptyList()),
                lastReviewedByHeadId.get(head.getId()),
                allTimeCountByHeadId.getOrDefault(head.getId(), 0L),
                now
            ));
        }

        // Thống kê độ phủ 5 Tổ chuyên môn chuẩn
        List<GroupCoverageSummary> groupSummaries = new ArrayList<>();
        List<String> unassignedGroupNames = new ArrayList<>();
        int coveredCoreGroups = 0;

        for (DepartmentGroupService.SubjectGroup coreGroup : CORE_GROUPS) {
            Set<Long> groupDeptIds = allDepartments.stream()
                .filter(d -> departmentGroupService.resolveGroup(d.getName()) == coreGroup)
                .map(Department::getId)
                .collect(Collectors.toSet());

            List<String> assignedNames = allSummaries.stream()
                .filter(s -> coreGroup.name().equals(s.subjectGroupCode()))
                .map(DepartmentHeadSummary::fullName)
                .toList();

            long groupPlans = plansInPeriod.stream()
                .filter(p -> p.getDepartment() != null && groupDeptIds.contains(p.getDepartment().getId()))
                .count();
            long groupUnreviewed = plansInPeriod.stream()
                .filter(p -> p.getDepartment() != null && groupDeptIds.contains(p.getDepartment().getId()))
                .filter(p -> !evaluatedPlanIds.contains(p.getId()))
                .count();

            boolean hasHead = !assignedNames.isEmpty();
            if (hasHead) {
                coveredCoreGroups++;
            } else {
                unassignedGroupNames.add(coreGroup.getDisplayName());
            }

            groupSummaries.add(new GroupCoverageSummary(
                coreGroup.name(),
                coreGroup.getDisplayName(),
                assignedNames,
                assignedNames.size(),
                groupPlans,
                groupUnreviewed,
                hasHead
            ));
        }

        // KPI tổng hợp trên toàn bộ đội ngũ TTCM (trước khi lọc UI)
        int totalHeads = allSummaries.size();
        int activeOrVeryActive = (int) allSummaries.stream()
            .filter(s -> s.activityLevel() == ActivityLevel.VERY_ACTIVE || s.activityLevel() == ActivityLevel.ACTIVE)
            .count();
        int needsAttention = (int) allSummaries.stream()
            .filter(s -> s.activityLevel() == ActivityLevel.NEEDS_REMINDER || s.activityLevel() == ActivityLevel.INACTIVE)
            .count();
        long totalEvalsByHeads = allSummaries.stream()
            .mapToLong(DepartmentHeadSummary::totalEvaluationsInPeriod)
            .sum();

        List<DepartmentHeadSummary> headsWithPlans = allSummaries.stream()
            .filter(s -> s.totalPlansInGroup() > 0)
            .toList();
        int avgCoverage = headsWithPlans.isEmpty() ? 0 : (int) Math.round(
            headsWithPlans.stream().mapToInt(DepartmentHeadSummary::reviewCoveragePercent).average().orElse(0)
        );

        // Áp dụng bộ lọc & sắp xếp hiển thị
        String normSearch = search != null ? departmentGroupService.normalize(search) : "";
        List<DepartmentHeadSummary> filtered = allSummaries.stream()
            .filter(s -> groupFilter == null || groupFilter.isBlank() || groupFilter.equalsIgnoreCase(s.subjectGroupCode()))
            .filter(s -> levelFilter == null || levelFilter.isBlank() || levelFilter.equalsIgnoreCase(s.activityLevel().name()))
            .filter(s -> normSearch.isEmpty()
                || departmentGroupService.normalize(s.fullName()).contains(normSearch)
                || departmentGroupService.normalize(s.email()).contains(normSearch)
                || departmentGroupService.normalize(s.subjectGroupName()).contains(normSearch)
                || departmentGroupService.normalize(s.departmentName()).contains(normSearch))
            .sorted(resolveComparator(sortBy))
            .toList();

        return new DepartmentHeadOverview(
            period,
            periodLabel,
            totalHeads,
            activeOrVeryActive,
            needsAttention,
            coveredCoreGroups,
            CORE_GROUPS.size(),
            totalEvalsByHeads,
            avgCoverage,
            filtered,
            groupSummaries,
            unassignedGroupNames
        );
    }

    @Transactional(readOnly = true)
    public DepartmentHeadDetail getDepartmentHeadDetail(Long userId, String periodParam) {
        User head = userRepository.findByIdWithRolesAndPermissions(userId)
            .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy Tổ trưởng chuyên môn."));

        if (!departmentGroupService.isDepartmentHead(head)) {
            throw new ResourceNotFoundException("Tài khoản này không thuộc danh sách Tổ trưởng chuyên môn.");
        }

        String period = normalizePeriod(periodParam);
        String periodLabel = getPeriodLabel(period);
        Instant now = Instant.now();
        Instant since = resolveSince(period, now);

        List<User> allUsers = userRepository.findAllWithRolesPermissionsAndOrg();
        List<Department> allDepartments = departmentRepository.findAll();

        Map<Long, Long> activeUsersByDeptId = allUsers.stream()
            .filter(u -> u.getStatus() == UserStatus.ACTIVE && u.getDepartment() != null)
            .collect(Collectors.groupingBy(u -> u.getDepartment().getId(), Collectors.counting()));

        List<LessonPlan> plansInPeriod = lessonPlanRepository.findAllWithDetailsSince(since);
        Set<Long> evaluatedPlanIds = evaluationRepository.findEvaluatedPlanIdsByPlanCreatedSince(since);

        List<Evaluation> evalsInPeriod = evaluationRepository.findByReviewerIdsSince(List.of(userId), since);
        List<Object[]> allTimeStats = evaluationRepository.findAllTimeStatsByReviewerIds(List.of(userId));
        Instant lastReviewedAt = null;
        long allTimeCount = 0L;
        if (!allTimeStats.isEmpty()) {
            lastReviewedAt = (Instant) allTimeStats.get(0)[1];
            allTimeCount = allTimeStats.get(0)[2] != null ? ((Number) allTimeStats.get(0)[2]).longValue() : 0L;
        }

        DepartmentHeadSummary summary = buildSummary(
            head,
            allDepartments,
            activeUsersByDeptId,
            plansInPeriod,
            evaluatedPlanIds,
            evalsInPeriod,
            lastReviewedAt,
            allTimeCount,
            now
        );

        // Lịch sử nhận xét gần đây (tối đa 50 mục)
        List<ReviewHistoryItem> recentReviews = evalsInPeriod.stream()
            .limit(50)
            .map(e -> {
                LessonPlan p = e.getPlan();
                String teacherName = p != null ? p.getDisplayOwnerName() : "—";
                String deptName = (p != null && p.getDepartment() != null) ? p.getDepartment().getName() : "—";
                Integer verNo = e.getVersion() != null ? e.getVersion().getVersionNo() : null;
                String full = e.getContent() != null ? e.getContent().trim() : "";
                String excerpt = full.length() > 180 ? full.substring(0, 177) + "..." : full;
                return new ReviewHistoryItem(
                    e.getId(),
                    p != null ? p.getId() : null,
                    p != null ? p.getTitle() : "Giáo án không xác định",
                    teacherName,
                    deptName,
                    verNo,
                    excerpt,
                    full,
                    e.getCreatedAt(),
                    e.isEdited()
                );
            })
            .toList();

        // Giáo án trong tổ CHƯA có nhận xét nào trong kỳ (tối đa 50 mục)
        Set<Long> managedDeptIds = resolveManagedDepartmentIds(head, allDepartments);
        List<PendingPlanItem> pendingPlans = plansInPeriod.stream()
            .filter(p -> p.getDepartment() != null && managedDeptIds.contains(p.getDepartment().getId()))
            .filter(p -> !evaluatedPlanIds.contains(p.getId()))
            .limit(50)
            .map(p -> {
                long daysWaiting = p.getCreatedAt() != null
                    ? Math.max(0L, Duration.between(p.getCreatedAt(), now).toDays())
                    : 0L;
                String weekText = p.getDisplayWeekText() != null ? p.getDisplayWeekText() : "—";
                return new PendingPlanItem(
                    p.getId(),
                    p.getTitle(),
                    p.getDisplayOwnerName(),
                    p.getDepartment() != null ? p.getDepartment().getName() : "—",
                    p.getGrade(),
                    weekText,
                    p.getCreatedAt(),
                    daysWaiting
                );
            })
            .toList();

        return new DepartmentHeadDetail(summary, period, periodLabel, recentReviews, pendingPlans);
    }

    private DepartmentHeadSummary buildSummary(User head,
                                               List<Department> allDepartments,
                                               Map<Long, Long> activeUsersByDeptId,
                                               List<LessonPlan> plansInPeriod,
                                               Set<Long> evaluatedPlanIds,
                                               List<Evaluation> evalsInPeriod,
                                               Instant lastReviewedAt,
                                               long allTimeEvaluations,
                                               Instant now) {
        String deptName = head.getDepartment() != null ? head.getDepartment().getName() : "Chưa phân công";
        String campusName = head.getCampus() != null ? head.getCampus().getName() : "Chưa phân công";

        DepartmentGroupService.SubjectGroup group = head.getDepartment() != null
            ? departmentGroupService.resolveGroup(head.getDepartment().getName())
            : DepartmentGroupService.SubjectGroup.OTHER;
        String groupName = group != DepartmentGroupService.SubjectGroup.OTHER
            ? group.getDisplayName()
            : (head.getDepartment() != null ? "Tổ " + head.getDepartment().getName() : "Chưa gán môn");

        List<Department> managedDepts = resolveManagedDepartments(head, allDepartments);
        Set<Long> managedDeptIds = managedDepts.stream().map(Department::getId).collect(Collectors.toSet());
        List<String> managedDeptNames = managedDepts.stream().map(Department::getName).sorted().toList();

        long teacherCount = managedDeptIds.stream()
            .mapToLong(id -> activeUsersByDeptId.getOrDefault(id, 0L))
            .sum();

        List<LessonPlan> groupPlans = plansInPeriod.stream()
            .filter(p -> p.getDepartment() != null && managedDeptIds.contains(p.getDepartment().getId()))
            .toList();
        Set<Long> groupPlanIds = groupPlans.stream().map(LessonPlan::getId).collect(Collectors.toSet());

        long totalPlansInGroup = groupPlans.size();
        long unreviewedInGroup = groupPlans.stream()
            .filter(p -> !evaluatedPlanIds.contains(p.getId()))
            .count();

        // Số giáo án thuộc tổ đã được chính Tổ trưởng này nhận xét trong kỳ
        long reviewedPlansByHead = evalsInPeriod.stream()
            .filter(e -> e.getPlan() != null && groupPlanIds.contains(e.getPlan().getId()))
            .map(e -> e.getPlan().getId())
            .distinct()
            .count();

        long totalEvalsInPeriod = evalsInPeriod.size();
        int coveragePercent = totalPlansInGroup > 0
            ? (int) Math.min(100, Math.round((reviewedPlansByHead * 100.0) / totalPlansInGroup))
            : (totalEvalsInPeriod > 0 ? 100 : 0);

        int activeReviewDays = (int) evalsInPeriod.stream()
            .map(Evaluation::getCreatedAt)
            .filter(Objects::nonNull)
            .map(ts -> ts.atZone(VN_ZONE).toLocalDate())
            .distinct()
            .count();

        int avgReviewLength = evalsInPeriod.isEmpty() ? 0 : (int) Math.round(
            evalsInPeriod.stream()
                .map(Evaluation::getContent)
                .filter(Objects::nonNull)
                .mapToInt(s -> s.trim().length())
                .average()
                .orElse(0)
        );

        Long daysSinceLast = lastReviewedAt != null
            ? Math.max(0L, Duration.between(lastReviewedAt, now).toDays())
            : null;
        String lastReviewedText = formatLastReviewed(lastReviewedAt, now);

        ActivityLevel level = classifyActivity(
            totalPlansInGroup,
            unreviewedInGroup,
            totalEvalsInPeriod,
            coveragePercent,
            daysSinceLast
        );

        return new DepartmentHeadSummary(
            head.getId(),
            head.getFullName(),
            head.getEmail(),
            head.getStatus(),
            group.name(),
            groupName,
            deptName,
            campusName,
            managedDeptNames,
            teacherCount,
            totalPlansInGroup,
            reviewedPlansByHead,
            unreviewedInGroup,
            totalEvalsInPeriod,
            coveragePercent,
            activeReviewDays,
            avgReviewLength,
            allTimeEvaluations,
            lastReviewedAt,
            daysSinceLast,
            lastReviewedText,
            level
        );
    }

    /**
     * Phân loại mức độ tích cực duyệt giáo án minh bạch & công bằng cho từng Tổ trưởng chuyên môn.
     */
    public static ActivityLevel classifyActivity(long totalPlansInGroup,
                                                 long unreviewedPlansInGroup,
                                                 long totalEvaluationsInPeriod,
                                                 int reviewCoveragePercent,
                                                 Long daysSinceLastReview) {
        if (totalPlansInGroup == 0 && totalEvaluationsInPeriod == 0) {
            return ActivityLevel.NO_PLANS;
        }
        if (totalEvaluationsInPeriod == 0) {
            return unreviewedPlansInGroup > 0 ? ActivityLevel.INACTIVE : ActivityLevel.NEEDS_REMINDER;
        }
        boolean recent7Days = daysSinceLastReview != null && daysSinceLastReview <= 7;
        boolean recent14Days = daysSinceLastReview != null && daysSinceLastReview <= 14;

        if ((reviewCoveragePercent >= 70 || totalEvaluationsInPeriod >= 15) && recent7Days) {
            return ActivityLevel.VERY_ACTIVE;
        }
        if ((reviewCoveragePercent >= 40 || totalEvaluationsInPeriod >= 5) && recent14Days) {
            return ActivityLevel.ACTIVE;
        }
        return ActivityLevel.NEEDS_REMINDER;
    }

    public static String formatLastReviewed(Instant lastReviewedAt, Instant now) {
        if (lastReviewedAt == null) {
            return "Chưa từng nhận xét";
        }
        long minutes = Math.max(0L, Duration.between(lastReviewedAt, now).toMinutes());
        if (minutes < 60) {
            return minutes <= 1 ? "Vừa xong" : minutes + " phút trước";
        }
        long hours = minutes / 60;
        if (hours < 24) {
            return hours + " giờ trước";
        }
        LocalDate lastDate = lastReviewedAt.atZone(VN_ZONE).toLocalDate();
        LocalDate today = now.atZone(VN_ZONE).toLocalDate();
        long days = ChronoUnit.DAYS.between(lastDate, today);
        if (days <= 0) {
            return "Hôm nay";
        }
        if (days == 1) {
            return "Hôm qua";
        }
        return days + " ngày trước";
    }

    private List<Department> resolveManagedDepartments(User head, List<Department> allDepartments) {
        if (head.getDepartment() == null) {
            return Collections.emptyList();
        }
        String deptName = head.getDepartment().getName();
        DepartmentGroupService.SubjectGroup group = departmentGroupService.resolveGroup(deptName);
        if (group == DepartmentGroupService.SubjectGroup.OTHER) {
            return allDepartments.stream()
                .filter(d -> d.getName().equalsIgnoreCase(deptName))
                .toList();
        }
        return allDepartments.stream()
            .filter(d -> departmentGroupService.resolveGroup(d.getName()) == group)
            .toList();
    }

    private Set<Long> resolveManagedDepartmentIds(User head, List<Department> allDepartments) {
        return resolveManagedDepartments(head, allDepartments).stream()
            .map(Department::getId)
            .collect(Collectors.toSet());
    }

    public static String normalizePeriod(String period) {
        if (period == null) return "30d";
        return switch (period.trim().toLowerCase()) {
            case "7d", "30d", "90d", "all" -> period.trim().toLowerCase();
            default -> "30d";
        };
    }

    public static String getPeriodLabel(String period) {
        return switch (normalizePeriod(period)) {
            case "7d" -> "7 ngày gần nhất";
            case "90d" -> "90 ngày gần nhất (Học kỳ)";
            case "all" -> "Toàn bộ thời gian";
            default -> "30 ngày gần nhất";
        };
    }

    private static Instant resolveSince(String period, Instant now) {
        return switch (period) {
            case "7d" -> now.minus(7, ChronoUnit.DAYS);
            case "30d" -> now.minus(30, ChronoUnit.DAYS);
            case "90d" -> now.minus(90, ChronoUnit.DAYS);
            default -> null;
        };
    }

    private static Comparator<DepartmentHeadSummary> resolveComparator(String sortBy) {
        if (sortBy == null || sortBy.isBlank() || "group".equalsIgnoreCase(sortBy)) {
            return Comparator
                .comparingInt((DepartmentHeadSummary s) -> groupOrder(s.subjectGroupCode()))
                .thenComparing(DepartmentHeadSummary::fullName, String.CASE_INSENSITIVE_ORDER);
        }
        return switch (sortBy.toLowerCase()) {
            case "attention" -> Comparator
                .comparingInt((DepartmentHeadSummary s) -> attentionPriority(s.activityLevel()))
                .thenComparingInt(DepartmentHeadSummary::reviewCoveragePercent)
                .thenComparing(DepartmentHeadSummary::fullName, String.CASE_INSENSITIVE_ORDER);
            case "active" -> Comparator
                .comparingInt((DepartmentHeadSummary s) -> s.activityLevel().getRank())
                .thenComparing(Comparator.comparingLong(DepartmentHeadSummary::totalEvaluationsInPeriod).reversed())
                .thenComparing(DepartmentHeadSummary::fullName, String.CASE_INSENSITIVE_ORDER);
            case "reviews_desc" -> Comparator
                .comparingLong(DepartmentHeadSummary::totalEvaluationsInPeriod).reversed()
                .thenComparing(Comparator.comparingInt(DepartmentHeadSummary::reviewCoveragePercent).reversed());
            default -> Comparator
                .comparingInt((DepartmentHeadSummary s) -> groupOrder(s.subjectGroupCode()))
                .thenComparing(DepartmentHeadSummary::fullName, String.CASE_INSENSITIVE_ORDER);
        };
    }

    private static int groupOrder(String code) {
        for (int i = 0; i < CORE_GROUPS.size(); i++) {
            if (CORE_GROUPS.get(i).name().equals(code)) return i;
        }
        return 99;
    }

    private static int attentionPriority(ActivityLevel level) {
        return switch (level) {
            case INACTIVE -> 1;
            case NEEDS_REMINDER -> 2;
            case ACTIVE -> 3;
            case VERY_ACTIVE -> 4;
            case NO_PLANS -> 5;
        };
    }
}
