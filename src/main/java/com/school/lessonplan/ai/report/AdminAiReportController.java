package com.school.lessonplan.ai.report;

import com.school.lessonplan.ai.AiRateLimiter;
import com.school.lessonplan.ai.dto.ErrorResponse;
import com.school.lessonplan.lessonplan.LessonPlanService;
import com.school.lessonplan.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Controller cung cấp giao diện và API cho tính năng AI Tổng hợp Báo cáo Chuyên môn Định kỳ (Ban Giám Hiệu).
 */
@Controller
@PreAuthorize("hasRole('ADMIN')")
public class AdminAiReportController {

    private static final Logger log = LoggerFactory.getLogger(AdminAiReportController.class);

    private final AiExecutiveReportService reportService;
    private final LessonPlanService lessonPlanService;
    private final AiRateLimiter rateLimiter;

    public AdminAiReportController(AiExecutiveReportService reportService,
                                   LessonPlanService lessonPlanService,
                                   AiRateLimiter rateLimiter) {
        this.reportService = reportService;
        this.lessonPlanService = lessonPlanService;
        this.rateLimiter = rateLimiter;
    }

    @GetMapping("/admin/ai-reports")
    public String reportPage(Model model) {
        model.addAttribute("schoolYears", lessonPlanService.getDistinctSchoolYears());
        model.addAttribute("pageTitle", "Báo cáo Chuyên môn AI");
        return "admin/ai/executive-report";
    }

    @PostMapping("/api/admin/ai/reports/generate")
    @ResponseBody
    public ResponseEntity<?> generateReport(
            @RequestBody(required = false) ExecutiveReportRequest request,
            @AuthenticationPrincipal CurrentUser currentUser) {

        Long userId = currentUser != null ? currentUser.getId() : 0L;
        if (!rateLimiter.allow("ai-report", userId)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(new ErrorResponse("RATE_LIMIT_EXCEEDED",
                            "Bạn đã yêu cầu tổng hợp báo cáo quá nhiều lần trong 1 phút. Vui lòng chờ giây lát."));
        }

        try {
            ExecutiveReportRequest effective = (request != null) ? request : new ExecutiveReportRequest();
            ExecutiveReportResponse response = reportService.generateReport(effective);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Failed to generate AI executive report: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new ErrorResponse("REPORT_ERROR", "Không thể tổng hợp báo cáo chuyên môn: " + e.getMessage()));
        }
    }

    @PostMapping("/api/admin/ai/reports/export-docx")
    @ResponseBody
    public ResponseEntity<byte[]> exportReportDocx(@RequestBody ExecutiveReportResponse report) {
        try {
            byte[] bytes = reportService.exportReportToDocx(report);
            String dateSuffix = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String rawFilename = "Bao_cao_chuyen_mon_AI_" + dateSuffix + ".docx";
            String encoded = URLEncoder.encode(rawFilename, StandardCharsets.UTF_8).replace("+", "%20");

            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + rawFilename + "\"; filename*=UTF-8''" + encoded)
                    .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                    .body(bytes);
        } catch (Exception e) {
            log.error("Failed to export AI executive report to DOCX: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }
}
