package com.school.lessonplan.dashboard;

import com.school.lessonplan.lessonplan.LessonPlanVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DashboardStorageFormatTest {

    private static final long KB = 1024L;
    private static final long MB = 1024L * KB;
    private static final long GB = 1024L * MB;
    private static final long TB = 1024L * GB;
    private static final long PB = 1024L * TB;

    @Test
    @DisplayName("0 hoặc âm trả về 0 MB an toàn")
    void zeroAndNegativeBytes() {
        DashboardService.StorageDisplay zero = DashboardService.formatStorage(0L);
        assertEquals("0", zero.value());
        assertEquals("0", zero.displayValue());
        assertEquals("MB", zero.unit());
        assertEquals("0 MB", zero.formatted());

        DashboardService.StorageDisplay neg = DashboardService.formatStorage(-100L);
        assertEquals("0 MB", neg.formatted());
    }

    @Test
    @DisplayName("Dưới 1 MB tự động hiển thị theo B và KB")
    void bytesAndKilobytes() {
        DashboardService.StorageDisplay b = DashboardService.formatStorage(512L);
        assertEquals("512", b.value());
        assertEquals("B", b.unit());
        assertEquals("512 B", b.formatted());

        DashboardService.StorageDisplay kb = DashboardService.formatStorage(512L * KB + 512L);
        assertEquals("512.5", kb.value());
        assertEquals("512,5", kb.displayValue());
        assertEquals("KB", kb.unit());
        assertEquals("512,5 KB", kb.formatted());
    }

    @Test
    @DisplayName("Trong khoảng MB giữ 2 số lẻ khi <100 MB và 1 số lẻ khi >=100 MB")
    void megabytesRange() {
        long smallMb = Math.round(42.85 * MB);
        DashboardService.StorageDisplay small = DashboardService.formatStorage(smallMb);
        assertEquals("42.85", small.value());
        assertEquals("42,85", small.displayValue());
        assertEquals("MB", small.unit());
        assertEquals("42,85 MB", small.formatted());

        long largeMb = Math.round(850.5 * MB);
        DashboardService.StorageDisplay large = DashboardService.formatStorage(largeMb);
        assertEquals("850.5", large.value());
        assertEquals("850,5", large.displayValue());
        assertEquals("MB", large.unit());
        assertEquals("850,5 MB", large.formatted());
    }

    @Test
    @DisplayName("Từ 1 GB trở lên tự động đổi sang đơn vị GB (case thực tế 5.895,02 MB -> 5,76 GB)")
    void gigabytesRangeAndRealScreenshotCase() {
        long realBytes = Math.round(5895.02 * MB);
        DashboardService.StorageDisplay res = DashboardService.formatStorage(realBytes);

        assertEquals("5.76", res.value());
        assertEquals("5,76", res.displayValue());
        assertEquals("GB", res.unit());
        assertEquals("5,76 GB", res.formatted());
        assertTrue(res.tooltip().contains("5,76 GB"));
        assertTrue(res.tooltip().contains("5.895,02 MB"));
    }

    @Test
    @DisplayName("Tự động nâng đơn vị khi làm tròn chạm ngưỡng 1024 (tránh hiển thị 1.024,0 MB)")
    void roundingBoundaryPromotesToNextUnit() {
        long near1Gb = 1023L * MB + 1020L * KB; // ~1023.996 MB -> rounds to 1024.0 -> promote to 1.00 GB
        DashboardService.StorageDisplay res = DashboardService.formatStorage(near1Gb);
        assertEquals("1.00", res.value());
        assertEquals("1,00", res.displayValue());
        assertEquals("GB", res.unit());
        assertEquals("1,00 GB", res.formatted());
    }

    @Test
    @DisplayName("Tăng lên >= 1 TB tự động chuyển sang TB và hỗ trợ đến PB")
    void terabytesAndPetabytesRange() {
        DashboardService.StorageDisplay oneTb = DashboardService.formatStorage(TB);
        assertEquals("1.00", oneTb.value());
        assertEquals("1,00", oneTb.displayValue());
        assertEquals("TB", oneTb.unit());
        assertEquals("1,00 TB", oneTb.formatted());

        DashboardService.StorageDisplay oneAndHalfTb = DashboardService.formatStorage(TB + 512L * GB);
        assertEquals("1.50", oneAndHalfTb.value());
        assertEquals("1,50", oneAndHalfTb.displayValue());
        assertEquals("TB", oneAndHalfTb.unit());
        assertEquals("1,50 TB", oneAndHalfTb.formatted());

        DashboardService.StorageDisplay largeTb = DashboardService.formatStorage(256L * TB + 512L * GB);
        assertEquals("256.5", largeTb.value());
        assertEquals("256,5", largeTb.displayValue());
        assertEquals("TB", largeTb.unit());

        DashboardService.StorageDisplay onePb = DashboardService.formatStorage(PB + 256L * TB);
        assertEquals("1.25", onePb.value());
        assertEquals("PB", onePb.unit());
    }

    @Test
    @DisplayName("LessonPlanVersion.getFormattedSize() hỗ trợ đầy đủ B/KB/MB/GB/TB")
    void lessonPlanVersionFormattedSizeSupportsGbAndTb() {
        LessonPlanVersion v = new LessonPlanVersion();
        v.setSizeBytes(500L);
        assertEquals("500 B", v.getFormattedSize());

        v.setSizeBytes(2048L);
        assertEquals("2.0 KB", v.getFormattedSize());

        v.setSizeBytes(15L * MB);
        assertEquals("15.0 MB", v.getFormattedSize());

        v.setSizeBytes(2L * GB + 512L * MB);
        assertEquals("2.50 GB", v.getFormattedSize());

        v.setSizeBytes(3L * TB);
        assertEquals("3.00 TB", v.getFormattedSize());
    }
}
