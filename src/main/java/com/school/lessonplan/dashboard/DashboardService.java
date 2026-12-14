package com.school.lessonplan.dashboard;

import com.school.lessonplan.lessonplan.LessonPlan;
import com.school.lessonplan.lessonplan.LessonPlanRepository;
import com.school.lessonplan.lessonplan.LessonPlanVersionRepository;
import com.school.lessonplan.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class DashboardService {

    private static final long BYTES_PER_MB = 1024L * 1024L;

    public record StorageDisplay(String value, String displayValue, String unit, String formatted, String tooltip) {
    }

    private final LessonPlanRepository lessonPlanRepository;
    private final LessonPlanVersionRepository versionRepository;
    private final com.school.lessonplan.security.ActiveUserService activeUserService;

    public DashboardService(LessonPlanRepository lessonPlanRepository,
            LessonPlanVersionRepository versionRepository,
            com.school.lessonplan.security.ActiveUserService activeUserService) {
        this.lessonPlanRepository = lessonPlanRepository;
        this.versionRepository = versionRepository;
        this.activeUserService = activeUserService;
    }

    public Map<String, Object> getTeacherDashboardStats(CurrentUser user) {
        Map<String, Object> stats = new HashMap<>();
        long totalPlans = lessonPlanRepository.countByOwnerId(user.getId());
        stats.put("totalPlans", totalPlans);

        List<LessonPlan> myPlans = lessonPlanRepository.findAllByOwnerId(user.getId());

        // Thống kê 12 tháng gần nhất
        Map<String, Long> monthlyStats = computeMonthlyCounts(myPlans);
        stats.put("monthlyLabels", new ArrayList<>(monthlyStats.keySet()));
        stats.put("monthlyData", new ArrayList<>(monthlyStats.values()));

        return stats;
    }

    public Map<String, Object> getAdminDashboardStats() {
        Map<String, Object> stats = new HashMap<>();
        long totalPlans = lessonPlanRepository.countAll();
        long storageBytes = versionRepository.getTotalActiveStorageBytes();
        long purgedCount = versionRepository.getTotalPurgedVersionsCount();

        StorageDisplay storageDisplay = formatStorage(storageBytes);

        stats.put("totalPlans", totalPlans);
        stats.put("storageBytes", storageBytes);
        stats.put("storageMb", String.format(Locale.US, "%.2f", (double) storageBytes / BYTES_PER_MB));
        stats.put("storageValue", storageDisplay.value());
        stats.put("storageDisplayValue", storageDisplay.displayValue());
        stats.put("storageUnit", storageDisplay.unit());
        stats.put("storageFormatted", storageDisplay.formatted());
        stats.put("storageTooltip", storageDisplay.tooltip());
        stats.put("purgedVersionsCount", purgedCount);
        stats.put("activeUsersCount", activeUserService.getActiveCount());
        stats.put("activeUsers", activeUserService.getActiveUsersList());

        List<LessonPlan> allPlans = lessonPlanRepository.findAll();

        // Thống kê 12 tháng gần nhất toàn trường (kể cả giáo án mồ côi)
        Map<String, Long> monthlyStats = computeMonthlyCounts(allPlans);
        stats.put("monthlyLabels", new ArrayList<>(monthlyStats.keySet()));
        stats.put("monthlyData", new ArrayList<>(monthlyStats.values()));

        // Thống kê theo bộ môn
        List<Object[]> deptCounts = lessonPlanRepository.countByDepartment();
        List<String> deptLabels = new ArrayList<>();
        List<Long> deptData = new ArrayList<>();
        for (Object[] row : deptCounts) {
            deptLabels.add((String) row[0]);
            deptData.add(row[1] != null ? ((Number) row[1]).longValue() : 0L);
        }
        stats.put("deptLabels", deptLabels);
        stats.put("deptData", deptData);

        return stats;
    }

    private Map<String, Long> computeMonthlyCounts(List<LessonPlan> plans) {
        Map<String, Long> counts = new LinkedHashMap<>();
        ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
        YearMonth current = YearMonth.now(zone);
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("MM/yyyy");

        // Khởi tạo 12 tháng gần nhất
        for (int i = 11; i >= 0; i--) {
            YearMonth ym = current.minusMonths(i);
            counts.put(ym.format(formatter), 0L);
        }

        for (LessonPlan plan : plans) {
            if (plan.getCreatedAt() != null) {
                YearMonth planYm = YearMonth.from(plan.getCreatedAt().atZone(zone));
                String key = planYm.format(formatter);
                if (counts.containsKey(key)) {
                    counts.put(key, counts.get(key) + 1);
                }
            }
        }

        return counts;
    }

    /**
     * Tự động quy đổi dung lượng lưu trữ sang đơn vị phù hợp (B -> KB -> MB -> GB -> TB -> PB)
     * giúp hiển thị gọn gàng trên thẻ KPI Dashboard mà không bị tràn giao diện.
     */
    public static StorageDisplay formatStorage(long storageBytes) {
        if (storageBytes <= 0) {
            return new StorageDisplay("0", "0", "MB", "0 MB", "0 MB");
        }

        String[] units = { "B", "KB", "MB", "GB", "TB", "PB" };
        double val = (double) storageBytes;
        int unitIdx = 0;

        while (val >= 1024.0 && unitIdx < units.length - 1) {
            val /= 1024.0;
            unitIdx++;
        }

        int decimals = (unitIdx == 0) ? 0 : (unitIdx == 1 || val >= 100.0 ? 1 : 2);
        double scale = Math.pow(10, decimals);
        double rounded = Math.round(val * scale) / scale;

        if (rounded >= 1024.0 && unitIdx < units.length - 1) {
            val = rounded / 1024.0;
            unitIdx++;
            decimals = (unitIdx == 1 || val >= 100.0) ? 1 : 2;
            scale = Math.pow(10, decimals);
            rounded = Math.round(val * scale) / scale;
        }

        String unit = units[unitIdx];
        String rawValue = decimals == 0
                ? String.format(Locale.US, "%.0f", rounded)
                : String.format(Locale.US, "%." + decimals + "f", rounded);
        String displayValue = formatViNumber(rounded, decimals);
        String formatted = displayValue + " " + unit;

        String tooltip = unitIdx >= 3
                ? formatted + " (" + formatViNumber((double) storageBytes / BYTES_PER_MB, 2) + " MB)"
                : formatted;

        return new StorageDisplay(rawValue, displayValue, unit, formatted, tooltip);
    }

    private static String formatViNumber(double value, int decimals) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        symbols.setGroupingSeparator('.');
        symbols.setDecimalSeparator(',');
        String pattern = decimals == 0 ? "#,##0" : "#,##0." + "0".repeat(decimals);
        DecimalFormat df = new DecimalFormat(pattern, symbols);
        return df.format(value);
    }
}
