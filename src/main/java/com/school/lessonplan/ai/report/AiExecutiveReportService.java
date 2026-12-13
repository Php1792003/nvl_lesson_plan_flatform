package com.school.lessonplan.ai.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.lessonplan.ai.AiJsonUtils;
import com.school.lessonplan.ai.client.AiClient;
import com.school.lessonplan.audit.AuditService;
import com.school.lessonplan.department.DepartmentGroupService;
import com.school.lessonplan.department.DepartmentGroupService.SubjectGroup;
import com.school.lessonplan.evaluation.Evaluation;
import com.school.lessonplan.evaluation.EvaluationRepository;
import com.school.lessonplan.lessonplan.LessonPlan;
import com.school.lessonplan.lessonplan.LessonPlanRepository;
import com.school.lessonplan.user.User;
import com.school.lessonplan.user.UserRepository;
import com.school.lessonplan.user.UserStatus;
import org.apache.poi.xwpf.usermodel.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Dịch vụ AI Tổng hợp Báo cáo Chuyên môn Định kỳ (Tuần / Tháng / Học kỳ) dành cho Ban Giám Hiệu.
 * Tự động tổng hợp số liệu nộp giáo án, nhận xét của 5 Tổ trưởng chuyên môn và BGH,
 * sau đó dùng AI biên soạn bản tóm tắt điều hành cho cuộc họp giao ban.
 */
@Service
public class AiExecutiveReportService {

    private static final Logger log = LoggerFactory.getLogger(AiExecutiveReportService.class);
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(VN_ZONE);
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(VN_ZONE);
    private static final long CACHE_TTL_MILLIS = Duration.ofMinutes(15).toMillis();

    private final LessonPlanRepository lessonPlanRepository;
    private final EvaluationRepository evaluationRepository;
    private final UserRepository userRepository;
    private final DepartmentGroupService departmentGroupService;
    private final AiClient aiClient;
    private final ObjectMapper objectMapper;
    private final AuditService auditService;

    private final Map<String, CacheEntry> reportCache = new ConcurrentHashMap<>();

    public AiExecutiveReportService(LessonPlanRepository lessonPlanRepository,
                                    EvaluationRepository evaluationRepository,
                                    UserRepository userRepository,
                                    DepartmentGroupService departmentGroupService,
                                    AiClient aiClient,
                                    ObjectMapper objectMapper,
                                    AuditService auditService) {
        this.lessonPlanRepository = lessonPlanRepository;
        this.evaluationRepository = evaluationRepository;
        this.userRepository = userRepository;
        this.departmentGroupService = departmentGroupService;
        this.aiClient = aiClient;
        this.objectMapper = objectMapper;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public ExecutiveReportResponse generateReport(ExecutiveReportRequest req) {
        String periodType = normalizePeriodType(req != null ? req.getPeriodType() : "WEEK");
        String schoolYear = (req != null && req.getSchoolYear() != null && !req.getSchoolYear().isBlank())
                ? req.getSchoolYear().trim() : null;
        Integer semester = (req != null) ? req.getSemester() : null;
        boolean forceRefresh = req != null && req.isForceRefresh();

        String cacheKey = periodType + "|" + (schoolYear != null ? schoolYear : "") + "|" + (semester != null ? semester : "");
        if (!forceRefresh) {
            CacheEntry cached = reportCache.get(cacheKey);
            if (cached != null && !cached.isExpired()) {
                cached.response.setCached(true);
                return cached.response;
            }
        }

        // 1. Xác định phạm vi thời gian & truy vấn dữ liệu thật từ DB
        Instant now = Instant.now();
        ZonedDateTime nowVn = now.atZone(VN_ZONE);
        List<LessonPlan> plans;
        List<Evaluation> evaluations;
        String periodLabel;
        String reportTitle;
        int trendWeeks;

        switch (periodType) {
            case "MONTH" -> {
                Instant start = nowVn.minusDays(30).toLocalDate().atStartOfDay(VN_ZONE).toInstant();
                plans = lessonPlanRepository.findWithDetailsByCreatedAtBetween(start, now);
                evaluations = evaluationRepository.findByCreatedAtBetweenWithDetails(start, now);
                periodLabel = "30 ngày gần nhất (" + DATE_FMT.format(start) + " – " + DATE_FMT.format(now) + ")";
                reportTitle = "Báo cáo Tổng hợp Chuyên môn Tháng — THCS Nguyễn Văn Linh";
                trendWeeks = 5;
            }
            case "SEMESTER" -> {
                String effectiveYear = schoolYear;
                if (effectiveYear == null) {
                    List<String> years = lessonPlanRepository.findDistinctSchoolYears();
                    effectiveYear = years.isEmpty() ? "2026-2027" : years.get(0);
                }
                plans = lessonPlanRepository.findWithDetailsBySchoolYearAndSemester(effectiveYear, semester);
                evaluations = evaluationRepository.findBySchoolYearAndSemesterWithDetails(effectiveYear, semester);
                String semText = (semester != null) ? ("Học kỳ " + semester) : "Cả năm học";
                periodLabel = semText + " — Năm học " + effectiveYear;
                reportTitle = "Báo cáo Tổng hợp Chuyên môn " + semText + " (" + effectiveYear + ")";
                trendWeeks = 8;
            }
            default -> { // WEEK
                Instant start = nowVn.minusDays(7).toLocalDate().atStartOfDay(VN_ZONE).toInstant();
                plans = lessonPlanRepository.findWithDetailsByCreatedAtBetween(start, now);
                evaluations = evaluationRepository.findByCreatedAtBetweenWithDetails(start, now);
                periodLabel = "7 ngày gần nhất (" + DATE_FMT.format(start) + " – " + DATE_FMT.format(now) + ")";
                reportTitle = "Báo cáo Tổng hợp Chuyên môn Tuần — THCS Nguyễn Văn Linh";
                trendWeeks = 4;
            }
        }

        // 2. Lấy danh sách giáo viên đang hoạt động để tính tỷ lệ tham gia theo từng tổ
        List<User> activeUsers = userRepository.findByStatusWithDepartmentAndRoles(UserStatus.ACTIVE);
        List<User> teachers = activeUsers.stream()
                .filter(u -> u.getRoles().stream().noneMatch(r -> "ADMIN".equalsIgnoreCase(r.getCode())))
                .toList();

        // 3. Tính toán thống kê tổng quan & theo 5 Tổ chuyên môn
        ExecutiveReportResponse response = new ExecutiveReportResponse();
        response.setReportTitle(reportTitle);
        response.setPeriodType(periodType);
        response.setPeriodLabel(periodLabel);
        response.setGeneratedAt(now);
        response.setCached(false);

        Set<Long> evaluatedPlanIds = evaluations.stream()
                .filter(e -> e.getPlan() != null)
                .map(e -> e.getPlan().getId())
                .collect(Collectors.toSet());

        ExecutiveReportResponse.ReportMetrics metrics = computeMetrics(plans, evaluations, evaluatedPlanIds, teachers);
        response.setMetrics(metrics);

        List<ExecutiveReportResponse.GroupPerformanceStat> groupStats =
                computeGroupStats(plans, evaluations, evaluatedPlanIds, teachers);
        response.setGroupStats(groupStats);

        // Tính xu hướng theo các tuần gần nhất (lấy cửa sổ tuần đầy đủ để biểu đồ xu hướng luôn rõ ràng)
        List<ExecutiveReportResponse.WeeklyTrendPoint> weeklyTrend = computeWeeklyTrend(periodType, trendWeeks, plans, evaluations, nowVn);
        response.setWeeklyTrend(weeklyTrend);

        // 4. Gọi AI biên soạn phân tích điều hành (hoặc fallback thống kê nếu AI chưa khả dụng)
        if (plans.isEmpty() && evaluations.isEmpty()) {
            applyEmptyDataSummary(response);
        } else if (aiClient.isConfigured()) {
            try {
                String systemPrompt = buildSystemPrompt();
                String userPrompt = buildUserPrompt(response, evaluations);
                String rawJson = aiClient.complete(systemPrompt, userPrompt);
                applyAiNarrative(response, rawJson);
                response.setAiPowered(true);
                response.setAiNotice(null);
            } catch (Exception e) {
                log.warn("AI Executive Report generation fell back to statistical synthesis: {}", e.getMessage());
                applyStatisticalFallback(response, "Dịch vụ AI tạm thời không phản hồi (" + e.getMessage() + "). Hệ thống hiển thị bản tổng hợp thống kê tự động.");
            }
        } else {
            applyStatisticalFallback(response, "Chưa cấu hình GEMINI_API_KEY. Đang hiển thị bản tổng hợp thống kê tự động.");
        }

        reportCache.put(cacheKey, new CacheEntry(response, System.currentTimeMillis() + CACHE_TTL_MILLIS));

        try {
            auditService.log("AI_REPORT_GENERATE", "REPORT", null,
                    "BGH tạo báo cáo chuyên môn AI (" + periodType + " - " + periodLabel + ", aiPowered=" + response.isAiPowered() + ")");
        } catch (Exception ignored) {}

        return response;
    }

    /**
     * Xuất Báo cáo Chuyên môn AI ra file Word (.docx) chuẩn hành chính phục vụ họp giao ban BGH.
     */
    public byte[] exportReportToDocx(ExecutiveReportResponse report) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            // Quốc hiệu & Tên trường
            XWPFParagraph schoolHeader = doc.createParagraph();
            schoolHeader.setAlignment(ParagraphAlignment.CENTER);
            XWPFRun rSchool = schoolHeader.createRun();
            rSchool.setBold(true);
            rSchool.setFontSize(12);
            rSchool.setText("TRƯỜNG THCS NGUYỄN VĂN LINH — BAN GIÁM HIỆU");

            // Tiêu đề báo cáo
            XWPFParagraph titlePara = doc.createParagraph();
            titlePara.setAlignment(ParagraphAlignment.CENTER);
            titlePara.setSpacingBefore(120);
            titlePara.setSpacingAfter(80);
            XWPFRun rTitle = titlePara.createRun();
            rTitle.setBold(true);
            rTitle.setFontSize(15);
            rTitle.setText(report.getReportTitle() != null ? report.getReportTitle().toUpperCase() : "BÁO CÁO TỔNG HỢP CHUYÊN MÔN");

            // Kỳ báo cáo & Thời điểm tạo
            XWPFParagraph subPara = doc.createParagraph();
            subPara.setAlignment(ParagraphAlignment.CENTER);
            subPara.setSpacingAfter(200);
            XWPFRun rSub = subPara.createRun();
            rSub.setItalic(true);
            rSub.setFontSize(11);
            String genTime = report.getGeneratedAt() != null ? DATETIME_FMT.format(report.getGeneratedAt()) : DATETIME_FMT.format(Instant.now());
            rSub.setText("Kỳ báo cáo: " + safe(report.getPeriodLabel()) + "  |  Lập lúc: " + genTime);

            // I. Tóm tắt điều hành
            addHeading(doc, "I. TÓM TẮT ĐIỀU HÀNH CHO HỌP GIAO BAN");
            addBodyParagraph(doc, safe(report.getExecutiveSummary()));

            // II. Chỉ số tổng quan
            addHeading(doc, "II. CHỈ SỐ TỔNG QUAN TOÀN TRƯỜNG");
            ExecutiveReportResponse.ReportMetrics m = report.getMetrics();
            if (m != null) {
                addBullet(doc, "Tổng số giáo án nộp trong kỳ: " + m.getTotalPlans() + " giáo án (có " + m.getRevisedPlansCount() + " bài đã cập nhật chỉnh sửa phiên bản).");
                addBullet(doc, "Tỷ lệ giáo án đã được thẩm định / nhận xét: " + m.getEvaluatedPlansCount() + "/" + m.getTotalPlans()
                        + " (" + String.format("%.1f", m.getEvaluatedPlanRate()) + "%) với tổng " + m.getTotalEvaluations() + " lượt nhận xét.");
                addBullet(doc, "Giáo án mẫu / Yêu thích (⭐): " + m.getFavoritePlansCount() + " bài.");
                addBullet(doc, "Số giáo viên tham gia nộp bài: " + m.getActiveSubmittingTeachers() + "/" + m.getTotalActiveTeachers() + " giáo viên đang hoạt động.");
            }

            // III. Bảng hiệu quả theo 5 Tổ chuyên môn
            addHeading(doc, "III. TÌNH HÌNH THỰC HIỆN THEO TỔ CHUYÊN MÔN");
            List<ExecutiveReportResponse.GroupPerformanceStat> stats = report.getGroupStats();
            if (stats != null && !stats.isEmpty()) {
                XWPFTable table = doc.createTable(stats.size() + 1, 6);
                table.setWidth("100%");
                String[] headers = {"Tổ chuyên môn", "Số giáo án", "Đã nhận xét", "Giáo án ⭐", "GV nộp bài", "Đánh giá"};
                for (int c = 0; c < headers.length; c++) {
                    XWPFTableCell cell = table.getRow(0).getCell(c);
                    XWPFParagraph p = cell.getParagraphs().get(0);
                    XWPFRun run = p.createRun();
                    run.setBold(true);
                    run.setFontSize(10);
                    run.setText(headers[c]);
                }
                for (int i = 0; i < stats.size(); i++) {
                    ExecutiveReportResponse.GroupPerformanceStat g = stats.get(i);
                    XWPFTableRow row = table.getRow(i + 1);
                    row.getCell(0).setText(safe(g.getGroupName()));
                    row.getCell(1).setText(String.valueOf(g.getPlanCount()));
                    row.getCell(2).setText(g.getEvaluatedPlanCount() + " (" + String.format("%.0f%%", g.getEvaluatedRate()) + ")");
                    row.getCell(3).setText(String.valueOf(g.getFavoriteCount()));
                    row.getCell(4).setText(g.getSubmittingTeachers() + "/" + g.getTotalTeachers());
                    row.getCell(5).setText(translateRating(g.getRatingLevel()));
                }
            }

            // IV. Tổ tiêu biểu & Xu hướng cải thiện
            addHeading(doc, "IV. TỔ CHUYÊN MÔN TIÊU BIỂU & XU HƯỚNG QUA CÁC TUẦN");
            if (report.getTopPerformingGroups() != null) {
                for (String top : report.getTopPerformingGroups()) {
                    addBullet(doc, top);
                }
            }
            if (report.getTrendAnalysis() != null && !report.getTrendAnalysis().isBlank()) {
                addBodyParagraph(doc, "Xu hướng: " + report.getTrendAnalysis());
            }

            // V. Top hạn chế chuyên môn phổ biến toàn trường
            addHeading(doc, "V. CÁC HẠN CHẾ CHUYÊN MÔN PHỔ BIẾN CẦN KHẮC PHỤC");
            if (report.getTopLimitations() != null && !report.getTopLimitations().isEmpty()) {
                int idx = 1;
                for (ExecutiveReportResponse.CommonLimitation lim : report.getTopLimitations()) {
                    addBullet(doc, idx++ + ". " + safe(lim.getTitle())
                            + " [" + safe(lim.getAffectedGroups()) + "]: " + safe(lim.getDescription())
                            + (lim.getSuggestedAction() != null && !lim.getSuggestedAction().isBlank()
                                ? " → Đề xuất: " + lim.getSuggestedAction() : ""));
                }
            } else {
                addBodyParagraph(doc, "Chưa ghi nhận hạn chế nổi bật trong kỳ báo cáo này.");
            }

            // VI. Chỉ đạo / Hành động đề xuất cho Ban Giám Hiệu
            addHeading(doc, "VI. KIẾN NGHỊ & CHỈ ĐẠO ĐỀ XUẤT CHO BAN GIÁM HIỆU");
            if (report.getActionItems() != null) {
                for (String act : report.getActionItems()) {
                    addBullet(doc, act);
                }
            }

            doc.write(out);
            return out.toByteArray();
        }
    }

    private ExecutiveReportResponse.ReportMetrics computeMetrics(
            List<LessonPlan> plans,
            List<Evaluation> evaluations,
            Set<Long> evaluatedPlanIds,
            List<User> teachers) {
        ExecutiveReportResponse.ReportMetrics m = new ExecutiveReportResponse.ReportMetrics();
        m.setTotalPlans(plans.size());
        m.setTotalEvaluations(evaluations.size());

        int evaluatedInSet = (int) plans.stream().filter(p -> evaluatedPlanIds.contains(p.getId())).count();
        m.setEvaluatedPlansCount(evaluatedInSet);
        m.setEvaluatedPlanRate(plans.isEmpty() ? 0.0 : Math.round((evaluatedInSet * 1000.0) / plans.size()) / 10.0);

        m.setFavoritePlansCount((int) plans.stream().filter(LessonPlan::isFavorite).count());
        m.setRevisedPlansCount((int) plans.stream().filter(p -> p.getCurrentVersionNo() > 1).count());

        Set<Long> submittingOwnerIds = plans.stream()
                .filter(p -> p.getOwner() != null)
                .map(p -> p.getOwner().getId())
                .collect(Collectors.toSet());
        m.setActiveSubmittingTeachers(submittingOwnerIds.size());
        m.setTotalActiveTeachers(teachers.size());
        return m;
    }

    private List<ExecutiveReportResponse.GroupPerformanceStat> computeGroupStats(
            List<LessonPlan> plans,
            List<Evaluation> evaluations,
            Set<Long> evaluatedPlanIds,
            List<User> teachers) {

        Map<SubjectGroup, List<LessonPlan>> plansByGroup = new LinkedHashMap<>();
        Map<SubjectGroup, List<Evaluation>> evalsByGroup = new LinkedHashMap<>();
        Map<SubjectGroup, List<User>> teachersByGroup = new LinkedHashMap<>();

        for (SubjectGroup g : SubjectGroup.values()) {
            plansByGroup.put(g, new ArrayList<>());
            evalsByGroup.put(g, new ArrayList<>());
            teachersByGroup.put(g, new ArrayList<>());
        }

        for (LessonPlan p : plans) {
            String deptName = p.getDepartment() != null ? p.getDepartment().getName() : "";
            SubjectGroup g = departmentGroupService.resolveGroup(deptName);
            plansByGroup.get(g).add(p);
        }

        for (Evaluation e : evaluations) {
            String deptName = (e.getPlan() != null && e.getPlan().getDepartment() != null)
                    ? e.getPlan().getDepartment().getName() : "";
            SubjectGroup g = departmentGroupService.resolveGroup(deptName);
            evalsByGroup.get(g).add(e);
        }

        for (User u : teachers) {
            String deptName = u.getDepartment() != null ? u.getDepartment().getName() : "";
            SubjectGroup g = departmentGroupService.resolveGroup(deptName);
            teachersByGroup.get(g).add(u);
        }

        List<ExecutiveReportResponse.GroupPerformanceStat> result = new ArrayList<>();
        for (SubjectGroup g : SubjectGroup.values()) {
            List<LessonPlan> gPlans = plansByGroup.get(g);
            List<Evaluation> gEvals = evalsByGroup.get(g);
            List<User> gTeachers = teachersByGroup.get(g);

            // Chỉ hiển thị nhóm OTHER nếu có dữ liệu thực tế
            if (g == SubjectGroup.OTHER && gPlans.isEmpty() && gEvals.isEmpty() && gTeachers.isEmpty()) {
                continue;
            }

            ExecutiveReportResponse.GroupPerformanceStat stat = new ExecutiveReportResponse.GroupPerformanceStat();
            stat.setGroupKey(g.name());
            stat.setGroupName(g == SubjectGroup.OTHER ? "Các bộ môn khác (CN, TD, ÂN, MT...)" : g.getDisplayName());
            stat.setPlanCount(gPlans.size());
            stat.setEvaluationCount(gEvals.size());

            int evalPlanCount = (int) gPlans.stream().filter(p -> evaluatedPlanIds.contains(p.getId())).count();
            stat.setEvaluatedPlanCount(evalPlanCount);
            double evalRate = gPlans.isEmpty() ? 0.0 : Math.round((evalPlanCount * 1000.0) / gPlans.size()) / 10.0;
            stat.setEvaluatedRate(evalRate);

            int favCount = (int) gPlans.stream().filter(LessonPlan::isFavorite).count();
            int revCount = (int) gPlans.stream().filter(p -> p.getCurrentVersionNo() > 1).count();
            stat.setFavoriteCount(favCount);
            stat.setRevisedCount(revCount);

            long submitting = gPlans.stream()
                    .filter(p -> p.getOwner() != null)
                    .map(p -> p.getOwner().getId())
                    .distinct()
                    .count();
            stat.setSubmittingTeachers((int) submitting);
            stat.setTotalTeachers(gTeachers.size());

            if (gPlans.isEmpty()) {
                stat.setRatingLevel("CHUA_CO_DU_LIEU");
            } else if (evalRate >= 75.0 || (favCount > 0 && evalRate >= 50.0)) {
                stat.setRatingLevel("XUAT_SAC");
            } else if (evalRate >= 40.0) {
                stat.setRatingLevel("TOT");
            } else {
                stat.setRatingLevel("CAN_CAI_THIEN");
            }

            result.add(stat);
        }

        return result;
    }

    private List<ExecutiveReportResponse.WeeklyTrendPoint> computeWeeklyTrend(
            String periodType, int weeksCount, List<LessonPlan> periodPlans, List<Evaluation> periodEvals, ZonedDateTime nowVn) {

        // Đối với kỳ WEEK (chỉ 7 ngày), mở rộng cửa sổ truy vấn 4 tuần gần nhất để thấy rõ xu hướng cải thiện qua các tuần
        List<LessonPlan> trendPlans = periodPlans;
        List<Evaluation> trendEvals = periodEvals;
        if ("WEEK".equals(periodType)) {
            Instant start4w = nowVn.minusWeeks(weeksCount - 1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .toLocalDate().atStartOfDay(VN_ZONE).toInstant();
            trendPlans = lessonPlanRepository.findWithDetailsByCreatedAtBetween(start4w, nowVn.toInstant());
            trendEvals = evaluationRepository.findByCreatedAtBetweenWithDetails(start4w, nowVn.toInstant());
        }

        ZonedDateTime thisMonday = nowVn.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .toLocalDate().atStartOfDay(VN_ZONE);

        List<ExecutiveReportResponse.WeeklyTrendPoint> points = new ArrayList<>();
        DateTimeFormatter shortFmt = DateTimeFormatter.ofPattern("dd/MM");

        for (int i = weeksCount - 1; i >= 0; i--) {
            ZonedDateTime wStart = thisMonday.minusWeeks(i);
            ZonedDateTime wEnd = wStart.plusDays(7);
            Instant sInst = wStart.toInstant();
            Instant eInst = wEnd.toInstant();

            int pCount = (int) trendPlans.stream()
                    .filter(p -> p.getCreatedAt() != null && !p.getCreatedAt().isBefore(sInst) && p.getCreatedAt().isBefore(eInst))
                    .count();
            int eCount = (int) trendEvals.stream()
                    .filter(e -> e.getCreatedAt() != null && !e.getCreatedAt().isBefore(sInst) && e.getCreatedAt().isBefore(eInst))
                    .count();

            String label = "Tuần " + wStart.format(shortFmt);
            points.add(new ExecutiveReportResponse.WeeklyTrendPoint(label, pCount, eCount));
        }
        return points;
    }

    private String buildSystemPrompt() {
        return """
                Bạn là Chuyên gia Cố vấn Quản trị Giáo dục & Chuyển đổi số cho Ban Giám Hiệu Trường THCS Nguyễn Văn Linh (Việt Nam).
                Nhiệm vụ của bạn là phân tích dữ liệu thực tế về tình hình nộp giáo án và nhận xét của các Tổ trưởng chuyên môn / Ban Giám Hiệu,
                rồi biên soạn một bản Báo cáo Điều hành ngắn gọn, sắc bén, khách quan, đúng văn phong hành chính - sư phạm để trình bày trong cuộc họp giao ban.

                QUY TẮC BẮT BUỘC:
                - CHỈ suy luận từ số liệu và nội dung nhận xét được cung cấp; tuyệt đối KHÔNG bịa đặt tên giáo viên hay số liệu không có thật.
                - Nếu số lượng nhận xét còn ít, hãy nói rõ và đưa ra phân tích dựa trên những gì thực sự ghi nhận.
                - Trả về DUY NHẤT một đối tượng JSON hợp lệ (không markdown, không giải thích ngoài JSON) theo đúng cấu trúc:
                {
                  "executive_summary": "Đoạn tóm tắt điều hành 3-5 câu nêu bức tranh tổng thể, điểm sáng và vấn đề trọng tâm cần chỉ đạo trong họp giao ban.",
                  "trend_analysis": "Nhận định 2-3 câu về xu hướng nộp bài và thẩm định qua các tuần gần đây (tăng/giảm, đều đặn hay dồn cuối kỳ).",
                  "top_performing_groups": [
                    "Tên tổ tiêu biểu kèm lý do cụ thể bằng số liệu"
                  ],
                  "group_highlights": {
                    "TOAN_TIN": "Nhận xét ngắn 1 câu cho Tổ Toán - Tin",
                    "KHTN": "Nhận xét ngắn 1 câu cho Tổ KHTN",
                    "VAN_GDCD": "Nhận xét ngắn 1 câu cho Tổ Ngữ văn - GDCD",
                    "LSDL": "Nhận xét ngắn 1 câu cho Tổ Lịch sử & Địa lý",
                    "TIENG_ANH": "Nhận xét ngắn 1 câu cho Tổ Tiếng Anh",
                    "OTHER": "Nhận xét ngắn 1 câu cho các bộ môn khác (nếu có)"
                  },
                  "top_limitations": [
                    {
                      "title": "Tên hạn chế chuyên môn phổ biến #1",
                      "description": "Mô tả cụ thể căn cứ trên nhận xét/dữ liệu thực tế",
                      "affected_groups": "Các tổ bị ảnh hưởng hoặc Toàn trường",
                      "severity": "CAO | TRUNG_BINH | THAP",
                      "suggested_action": "Giải pháp khắc phục cụ thể cho tổ trưởng / giáo viên"
                    }
                  ],
                  "action_items": [
                    "Chỉ đạo hành động cụ thể #1 cho cuộc họp giao ban BGH",
                    "Chỉ đạo hành động cụ thể #2",
                    "Chỉ đạo hành động cụ thể #3"
                  ]
                }
                Lưu ý: top_limitations tối đa 3 mục quan trọng nhất; action_items từ 3 đến 5 mục thiết thực.
                """;
    }

    private String buildUserPrompt(ExecutiveReportResponse resp, List<Evaluation> evaluations) {
        StringBuilder sb = new StringBuilder();
        sb.append("KỲ BÁO CÁO: ").append(resp.getPeriodLabel()).append("\n\n");

        ExecutiveReportResponse.ReportMetrics m = resp.getMetrics();
        sb.append("=== 1. SỐ LIỆU TỔNG QUAN TOÀN TRƯỜNG ===\n");
        sb.append("- Tổng giáo án nộp trong kỳ: ").append(m.getTotalPlans()).append("\n");
        sb.append("- Số giáo án đã được nhận xét/thẩm định: ").append(m.getEvaluatedPlansCount())
          .append(" (").append(m.getEvaluatedPlanRate()).append("%)\n");
        sb.append("- Tổng số lượt nhận xét của Tổ trưởng & BGH: ").append(m.getTotalEvaluations()).append("\n");
        sb.append("- Giáo án mẫu / Yêu thích (⭐): ").append(m.getFavoritePlansCount()).append("\n");
        sb.append("- Giáo án có cập nhật chỉnh sửa (version > 1): ").append(m.getRevisedPlansCount()).append("\n");
        sb.append("- Tỷ lệ giáo viên nộp bài: ").append(m.getActiveSubmittingTeachers())
          .append("/").append(m.getTotalActiveTeachers()).append(" GV\n\n");

        sb.append("=== 2. HIỆU SUẤT THEO CÁC TỔ CHUYÊN MÔN ===\n");
        for (ExecutiveReportResponse.GroupPerformanceStat g : resp.getGroupStats()) {
            sb.append(String.format("- [%s] %s: %d giáo án | đã nhận xét %d (%.1f%%, %d lượt) | ⭐ yêu thích: %d | chỉnh sửa: %d | GV nộp: %d/%d\n",
                    g.getGroupKey(), g.getGroupName(), g.getPlanCount(), g.getEvaluatedPlanCount(),
                    g.getEvaluatedRate(), g.getEvaluationCount(), g.getFavoriteCount(),
                    g.getRevisedCount(), g.getSubmittingTeachers(), g.getTotalTeachers()));
        }

        sb.append("\n=== 3. XU HƯỚNG QUA CÁC TUẦN ===\n");
        for (ExecutiveReportResponse.WeeklyTrendPoint pt : resp.getWeeklyTrend()) {
            sb.append(String.format("- %s: %d giáo án nộp mới, %d lượt nhận xét\n",
                    pt.getLabel(), pt.getPlanCount(), pt.getEvaluationCount()));
        }

        sb.append("\n=== 4. TRÍCH YẾU NHẬN XÉT CỦA CÁC TỔ TRƯỞNG & BGH (TỐI ĐA 70 MẪU GẦN NHẤT) ===\n");
        if (evaluations.isEmpty()) {
            sb.append("(Chưa có nhận xét nào được ghi nhận trong kỳ này)\n");
        } else {
            int limit = Math.min(evaluations.size(), 70);
            for (int i = 0; i < limit; i++) {
                Evaluation e = evaluations.get(i);
                String dept = (e.getPlan() != null && e.getPlan().getDepartment() != null)
                        ? e.getPlan().getDepartment().getName() : "Không rõ môn";
                String grp = departmentGroupService.resolveGroup(dept).getDisplayName();
                String planTitle = e.getPlan() != null ? AiJsonUtils.truncate(e.getPlan().getTitle(), 80) : "";
                String content = AiJsonUtils.truncate(e.getContent(), 260);
                sb.append(String.format("[%d] Tổ: %s (%s) | Bài: %s | Người nhận xét: %s | Nội dung: %s\n",
                        i + 1, grp, dept, planTitle, safe(e.getReviewerNameSnapshot()), content));
            }
        }

        return sb.toString();
    }

    private void applyAiNarrative(ExecutiveReportResponse response, String rawJson) throws Exception {
        JsonNode root = AiJsonUtils.parseObject(objectMapper, rawJson);

        response.setExecutiveSummary(AiJsonUtils.text(root, "executive_summary", "executiveSummary",
                "Hệ thống đã hoàn tất tổng hợp dữ liệu chuyên môn cho kỳ báo cáo."));
        response.setTrendAnalysis(AiJsonUtils.text(root, "trend_analysis", "trendAnalysis",
                "Tiến độ nộp giáo án và thẩm định đang được theo dõi liên tục theo từng tuần."));

        List<String> topGroups = AiJsonUtils.stringList(root, "top_performing_groups", "topPerformingGroups");
        response.setTopPerformingGroups(topGroups);

        JsonNode highlights = root.has("group_highlights") ? root.get("group_highlights") : root.get("groupHighlights");
        if (highlights != null && highlights.isObject()) {
            for (ExecutiveReportResponse.GroupPerformanceStat stat : response.getGroupStats()) {
                String hl = AiJsonUtils.text(highlights, stat.getGroupKey(), null, null);
                if (hl != null) {
                    stat.setAiHighlight(hl);
                }
            }
        }

        List<ExecutiveReportResponse.CommonLimitation> limitations = new ArrayList<>();
        JsonNode limArr = root.has("top_limitations") ? root.get("top_limitations") : root.get("topLimitations");
        if (limArr != null && limArr.isArray()) {
            for (JsonNode item : limArr) {
                String title = AiJsonUtils.text(item, "title", null, "");
                String desc = AiJsonUtils.text(item, "description", null, "");
                String affected = AiJsonUtils.text(item, "affected_groups", "affectedGroups", "Toàn trường");
                String severity = AiJsonUtils.text(item, "severity", null, "TRUNG_BINH").toUpperCase();
                String action = AiJsonUtils.text(item, "suggested_action", "suggestedAction", "");
                if (!title.isBlank()) {
                    limitations.add(new ExecutiveReportResponse.CommonLimitation(title, desc, affected, severity, action));
                }
            }
        }
        response.setTopLimitations(limitations);

        List<String> actions = AiJsonUtils.stringList(root, "action_items", "actionItems");
        response.setActionItems(actions);
    }

    private void applyEmptyDataSummary(ExecutiveReportResponse response) {
        response.setAiPowered(false);
        response.setAiNotice("Chưa có giáo án hoặc nhận xét mới nào trong kỳ báo cáo đã chọn. Bạn có thể chuyển sang kỳ Tháng hoặc Học kỳ để xem tổng quan rộng hơn.");
        response.setExecutiveSummary("Trong " + response.getPeriodLabel() + ", hệ thống chưa ghi nhận giáo án mới hoặc lượt nhận xét chuyên môn nào.");
        response.setTrendAnalysis("Chưa có đủ điểm dữ liệu trong kỳ để đánh giá biến động theo tuần.");
        response.setTopPerformingGroups(List.of("Chưa có dữ liệu xếp hạng trong kỳ."));
        response.setTopLimitations(List.of());
        response.setActionItems(List.of(
                "Nhắc nhở các Tổ trưởng chuyên môn đôn đốc giáo viên tải giáo án đúng thời hạn quy định trước 03 ngày lên lớp.",
                "Kiểm tra kỳ báo cáo rộng hơn (30 ngày hoặc theo Học kỳ) để theo dõi bức tranh tổng thể."
        ));
    }

    private void applyStatisticalFallback(ExecutiveReportResponse response, String notice) {
        response.setAiPowered(false);
        response.setAiNotice(notice);

        ExecutiveReportResponse.ReportMetrics m = response.getMetrics();
        response.setExecutiveSummary(String.format(
                "Trong %s, toàn trường ghi nhận %d giáo án tải lên từ %d/%d giáo viên đang hoạt động. "
                        + "Các Tổ trưởng chuyên môn và BGH đã thực hiện %d lượt nhận xét, đạt tỷ lệ thẩm định %.1f%% (%d/%d giáo án) với %d giáo án mẫu/yêu thích (⭐).",
                response.getPeriodLabel(), m.getTotalPlans(), m.getActiveSubmittingTeachers(), m.getTotalActiveTeachers(),
                m.getTotalEvaluations(), m.getEvaluatedPlanRate(), m.getEvaluatedPlansCount(), m.getTotalPlans(), m.getFavoritePlansCount()));

        // Xác định tổ tiêu biểu theo số liệu thực
        List<String> topGroups = response.getGroupStats().stream()
                .filter(g -> g.getPlanCount() > 0)
                .sorted(Comparator.comparingDouble(ExecutiveReportResponse.GroupPerformanceStat::getEvaluatedRate)
                        .thenComparingInt(ExecutiveReportResponse.GroupPerformanceStat::getPlanCount).reversed())
                .limit(2)
                .map(g -> String.format("%s: %d giáo án, tỷ lệ thẩm định %.1f%% (%d giáo án mẫu ⭐).",
                        g.getGroupName(), g.getPlanCount(), g.getEvaluatedRate(), g.getFavoriteCount()))
                .toList();
        response.setTopPerformingGroups(topGroups.isEmpty() ? List.of("Chưa có tổ nào phát sinh dữ liệu trong kỳ.") : topGroups);

        // Tính xu hướng đơn giản
        List<ExecutiveReportResponse.WeeklyTrendPoint> trend = response.getWeeklyTrend();
        if (trend.size() >= 2) {
            ExecutiveReportResponse.WeeklyTrendPoint prev = trend.get(trend.size() - 2);
            ExecutiveReportResponse.WeeklyTrendPoint curr = trend.get(trend.size() - 1);
            int diff = curr.getPlanCount() - prev.getPlanCount();
            String dir = diff > 0 ? ("tăng " + diff + " giáo án") : (diff < 0 ? ("giảm " + Math.abs(diff) + " giáo án") : "giữ mức ổn định");
            response.setTrendAnalysis(String.format("Tuần gần nhất (%s) ghi nhận %d giáo án và %d lượt nhận xét, %s so với tuần liền trước (%s: %d giáo án).",
                    curr.getLabel(), curr.getPlanCount(), curr.getEvaluationCount(), dir, prev.getLabel(), prev.getPlanCount()));
        } else {
            response.setTrendAnalysis("Đang tích lũy dữ liệu theo tuần để so sánh xu hướng.");
        }

        // Hạn chế thống kê tự động
        List<ExecutiveReportResponse.CommonLimitation> lims = new ArrayList<>();
        List<String> lowEvalGroups = response.getGroupStats().stream()
                .filter(g -> g.getPlanCount() > 0 && g.getEvaluatedRate() < 50.0)
                .map(ExecutiveReportResponse.GroupPerformanceStat::getGroupName)
                .toList();
        if (!lowEvalGroups.isEmpty()) {
            lims.add(new ExecutiveReportResponse.CommonLimitation(
                    "Tỷ lệ thẩm định giáo án chưa đồng đều",
                    "Một số tổ chuyên môn có tỷ lệ giáo án được nhận xét dưới 50% so với tổng số bài đã nộp.",
                    String.join(", ", lowEvalGroups),
                    "CAO",
                    "Đề nghị Tổ trưởng chuyên môn rà soát và hoàn tất nhận xét định kỳ hằng tuần trên hệ thống."));
        }
        if (m.getTotalActiveTeachers() > 0 && m.getActiveSubmittingTeachers() < m.getTotalActiveTeachers()) {
            int notSubmitted = m.getTotalActiveTeachers() - m.getActiveSubmittingTeachers();
            lims.add(new ExecutiveReportResponse.CommonLimitation(
                    "Còn giáo viên chưa phát sinh nộp giáo án trong kỳ",
                    "Có " + notSubmitted + " giáo viên đang hoạt động chưa tải lên giáo án mới trong khoảng thời gian báo cáo.",
                    "Toàn trường",
                    "TRUNG_BINH",
                    "Tổ trưởng đối chiếu phân công giảng dạy và đôn đốc giáo viên tải lên đúng hạn."));
        }
        if (m.getFavoritePlansCount() == 0 && m.getTotalPlans() > 0) {
            lims.add(new ExecutiveReportResponse.CommonLimitation(
                    "Chưa gắn sao đề xuất giáo án mẫu (⭐)",
                    "Chưa có giáo án nào trong kỳ được đánh dấu yêu thích để đưa vào kho giáo án tiêu biểu của trường.",
                    "Toàn trường",
                    "THAP",
                    "Khuyến khích các tổ trưởng bình chọn 1–2 giáo án chất lượng cao mỗi tháng làm nguồn tham khảo chung."));
        }
        response.setTopLimitations(lims);

        for (ExecutiveReportResponse.GroupPerformanceStat g : response.getGroupStats()) {
            if (g.getPlanCount() == 0) {
                g.setAiHighlight("Chưa có giáo án mới trong kỳ.");
            } else {
                g.setAiHighlight(String.format("Nộp %d bài, đã nhận xét %.0f%%.", g.getPlanCount(), g.getEvaluatedRate()));
            }
        }

        response.setActionItems(List.of(
                "Biểu dương các tổ chuyên môn duy trì tỷ lệ nộp và thẩm định giáo án cao trong buổi họp giao ban.",
                "Đôn đốc các tổ có tỷ lệ nhận xét thấp đẩy nhanh tiến độ duyệt bài, sử dụng nút 'AI gợi ý nhận xét' để tiết kiệm thời gian.",
                "Khuyến khích giáo viên cập nhật phiên bản mới (v2) ngay sau khi nhận góp ý từ Tổ trưởng."
        ));
    }

    private String normalizePeriodType(String raw) {
        if (raw == null) return "WEEK";
        return switch (raw.trim().toUpperCase()) {
            case "MONTH", "THANG" -> "MONTH";
            case "SEMESTER", "HOCKY", "HOC_KY" -> "SEMESTER";
            default -> "WEEK";
        };
    }

    private void addHeading(XWPFDocument doc, String text) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingBefore(220);
        p.setSpacingAfter(80);
        XWPFRun r = p.createRun();
        r.setBold(true);
        r.setFontSize(12);
        r.setColor("1E3A8A");
        r.setText(text);
    }

    private void addBodyParagraph(XWPFDocument doc, String text) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingAfter(100);
        XWPFRun r = p.createRun();
        r.setFontSize(11);
        r.setText(text);
    }

    private void addBullet(XWPFDocument doc, String text) {
        XWPFParagraph p = doc.createParagraph();
        p.setIndentationLeft(360);
        p.setSpacingAfter(60);
        XWPFRun r = p.createRun();
        r.setFontSize(11);
        r.setText("• " + text);
    }

    private String translateRating(String level) {
        if (level == null) return "—";
        return switch (level) {
            case "XUAT_SAC" -> "Tiêu biểu";
            case "TOT" -> "Tốt";
            case "CAN_CAI_THIEN" -> "Cần đẩy mạnh";
            default -> "Chưa có dữ liệu";
        };
    }

    private String safe(String s) {
        return s != null ? s : "";
    }

    private record CacheEntry(ExecutiveReportResponse response, long expiresAtMillis) {
        boolean isExpired() {
            return System.currentTimeMillis() > expiresAtMillis;
        }
    }
}
