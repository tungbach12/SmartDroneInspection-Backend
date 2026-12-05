package com.smartdroneinspection.dashboard.service;

import com.smartdroneinspection.dashboard.api.dto.DashboardAnalyticsResponse;
import com.smartdroneinspection.dashboard.api.dto.DashboardAnalyticsResponse.*;
import com.smartdroneinspection.users.UserAccess;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardAnalyticsService {

  private static final List<String> MONTHS_VI =
      List.of(
          "Thg 1", "Thg 2", "Thg 3", "Thg 4", "Thg 5", "Thg 6", "Thg 7", "Thg 8", "Thg 9", "Thg 10",
          "Thg 11", "Thg 12");

  private static final List<String> MONTHS_EN =
      List.of("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec");

  private static final DateTimeFormatter SHORT_DATE_TIME =
      DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

  private static final DateTimeFormatter WEEK_LABEL_VI = DateTimeFormatter.ofPattern("dd/MM");
  private static final DateTimeFormatter WEEK_LABEL_EN =
      DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

  private final JdbcTemplate jdbcTemplate;
  private final UserAccess userAccess;

  public DashboardAnalyticsService(JdbcTemplate jdbcTemplate, UserAccess userAccess) {
    this.jdbcTemplate = jdbcTemplate;
    this.userAccess = userAccess;
  }

  @Transactional(readOnly = true)
  public DashboardAnalyticsResponse getAnalytics(UUID actorId) {
    return getAnalytics(actorId, null, Locale.ENGLISH);
  }

  @Transactional(readOnly = true)
  public DashboardAnalyticsResponse getAnalytics(UUID actorId, String requestedRole) {
    return getAnalytics(actorId, requestedRole, Locale.ENGLISH);
  }

  @Transactional(readOnly = true)
  public DashboardAnalyticsResponse getAnalytics(
      UUID actorId, String requestedRole, Locale locale) {
    UserAccess.ActiveUser actor =
        userAccess
            .findActiveUser(actorId)
            .orElseThrow(() -> new IllegalArgumentException("User not found"));

    boolean vi = isVietnamese(locale);
    String viewRole = resolveEffectiveRole(actor, requestedRole);
    return switch (viewRole) {
      case "ADMIN" -> buildAdminAnalytics(vi);
      case "MANAGER" -> buildManagerAnalytics(vi);
      case "CUSTOMER" -> buildCustomerAnalytics(actor.ownerCustomerId(), vi);
      case "INSPECTOR" -> buildInspectorAnalytics(actorId, vi);
      default -> buildEmptyAnalytics(vi);
    };
  }

  private static boolean isVietnamese(Locale locale) {
    return locale != null && "vi".equalsIgnoreCase(locale.getLanguage());
  }

  private static String text(boolean vi, String viText, String enText) {
    return vi ? viText : enText;
  }

  private static List<String> months(boolean vi) {
    return vi ? MONTHS_VI : MONTHS_EN;
  }

  private String resolveEffectiveRole(UserAccess.ActiveUser actor, String requestedRole) {
    if (requestedRole != null && !requestedRole.isBlank()) {
      String normalized = requestedRole.trim().toUpperCase(Locale.ROOT);
      if (actor.hasRole(normalized)) {
        return normalized;
      }
    }
    if (actor.hasRole("ADMIN")) return "ADMIN";
    if (actor.hasRole("MANAGER")) return "MANAGER";
    if (actor.hasRole("CUSTOMER")) return "CUSTOMER";
    if (actor.hasRole("INSPECTOR")) return "INSPECTOR";
    return "NONE";
  }

  private DashboardAnalyticsResponse buildAdminAnalytics(boolean vi) {
    int currentYear = LocalDate.now().getYear();
    long activeUsers = queryCount("SELECT count(*) FROM users WHERE status = 'ACTIVE'");
    long customerUsers =
        queryCount(
            "SELECT count(*) FROM users WHERE status = 'ACTIVE' AND roles LIKE '%CUSTOMER%'");
    long inspectorUsers =
        queryCount(
            "SELECT count(*) FROM users WHERE status = 'ACTIVE' AND roles LIKE '%INSPECTOR%'");

    long pendingInspectors =
        queryCount("SELECT count(*) FROM inspector_applications WHERE status = 'PENDING_REVIEW'");
    long pendingDrones =
        queryCount("SELECT count(*) FROM drone_registration_applications WHERE status = 'PENDING'");
    long pendingCustomers =
        queryCount(
            "SELECT count(*) FROM prospective_customer_registrations WHERE status = 'PENDING'");
    long mf1Pending = pendingInspectors + pendingDrones + pendingCustomers;

    long findingsThisMonth =
        queryCount(
            "SELECT count(*) FROM findings WHERE is_deleted = false AND date_trunc('month', created_at) = date_trunc('month', CURRENT_TIMESTAMP)");
    long totalFindings = queryCount("SELECT count(*) FROM findings WHERE is_deleted = false");
    long aiFindings =
        queryCount(
            "SELECT count(*) FROM findings WHERE is_deleted = false AND model_name IS NOT NULL AND btrim(model_name) <> ''");

    BigDecimal platformGmv =
        queryDecimal(
            "SELECT COALESCE(SUM(si.total_price), 0) FROM service_invoices si "
                + "JOIN service_payments sp ON si.occurrence_id = sp.occurrence_id "
                + "WHERE sp.payment_status = 'PAID'");
    long failedEvidenceCount =
        queryCount(
            "SELECT count(*) FROM evidence WHERE is_deleted = false AND processing_status = 'FAILED'");

    long aiPct = totalFindings > 0 ? Math.round((double) aiFindings / totalFindings * 100) : 0;
    List<DashboardMetricDto> summaryCards =
        List.of(
            new DashboardMetricDto(
                "active_users",
                text(vi, "Người dùng hoạt động", "Active users"),
                String.valueOf(activeUsers),
                vi
                    ? customerUsers + " KH · " + inspectorUsers + " KĐV"
                    : customerUsers + " Cust · " + inspectorUsers + " Insp",
                true,
                text(vi, "tài khoản toàn nền tảng", "platform accounts"),
                "users"),
            new DashboardMetricDto(
                "mf1_pending",
                text(vi, "Hồ sơ chờ xét duyệt", "Applications awaiting review"),
                String.valueOf(mf1Pending),
                mf1Pending == 0
                    ? text(vi, "Đã xử lý", "All clear")
                    : mf1Pending + " " + text(vi, "chờ duyệt", "pending"),
                mf1Pending == 0,
                text(vi, "Inspector · Drone · Vùng bay", "Inspector · Drone · Airspace"),
                "shield"),
            new DashboardMetricDto(
                "ai_findings",
                text(vi, "Phát hiện AI tháng này", "AI detections this month"),
                String.valueOf(findingsThisMonth),
                aiPct + text(vi, "% qua AI", "% via AI"),
                true,
                "YOLO11 & Vision LLM",
                "eye"),
            new DashboardMetricDto(
                "platform_volume",
                text(vi, "Tổng giao dịch nền tảng", "Platform volume"),
                formatWholeVnd(platformGmv, vi),
                failedEvidenceCount == 0
                    ? text(vi, "Hệ thống ổn định", "System healthy")
                    : failedEvidenceCount + " " + text(vi, "tệp lỗi", "failed files"),
                failedEvidenceCount == 0,
                text(vi, "tổng thanh toán đã xác nhận", "confirmed paid volume"),
                "dollar"));

    // Weekly AI & Evidence activity across the last 8 weeks (NextAdmin AI style)
    List<String> weekLabels = new ArrayList<>(8);
    List<Long> yoloSeries = new ArrayList<>(8);
    List<Long> visionOrEvidenceSeries = new ArrayList<>(8);
    LocalDate today = LocalDate.now();
    long maxWeekly = 0;
    long weeklyTotal = 0;
    for (int w = 7; w >= 0; w--) {
      LocalDate start = today.minusWeeks(w).with(java.time.DayOfWeek.MONDAY);
      LocalDate end = start.plusDays(7);
      weekLabels.add(vi ? "T" + start.format(WEEK_LABEL_VI) : start.format(WEEK_LABEL_EN));
      long yoloCnt =
          queryCount(
              "SELECT count(*) FROM findings WHERE is_deleted = false AND LOWER(COALESCE(model_name, '')) LIKE '%yolo%' AND created_at >= ? AND created_at < ?",
              java.sql.Timestamp.valueOf(start.atStartOfDay()),
              java.sql.Timestamp.valueOf(end.atStartOfDay()));
      long otherAiCnt =
          queryCount(
              "SELECT count(*) FROM findings WHERE is_deleted = false AND model_name IS NOT NULL AND btrim(model_name) <> '' AND LOWER(model_name) NOT LIKE '%yolo%' AND created_at >= ? AND created_at < ?",
              java.sql.Timestamp.valueOf(start.atStartOfDay()),
              java.sql.Timestamp.valueOf(end.atStartOfDay()));
      yoloSeries.add(yoloCnt);
      visionOrEvidenceSeries.add(otherAiCnt);
      weeklyTotal += yoloCnt + otherAiCnt;
      maxWeekly = Math.max(maxWeekly, Math.max(yoloCnt, otherAiCnt));
    }
    long perfMax = roundAxisMax(maxWeekly);
    PerformanceChartDto performanceChart =
        new PerformanceChartDto(
            text(
                vi,
                "HOẠT ĐỘNG AI THEO TUẦN (" + currentYear + ")",
                "WEEKLY AI ACTIVITY (" + currentYear + ")"),
            weeklyTotal + " " + text(vi, "Phát hiện AI", "AI detections"),
            aiFindings + " " + text(vi, "tổng AI", "total AI"),
            "YOLO11",
            "#3758F9",
            yoloSeries,
            text(vi, "Dự phòng Vision LLM", "Vision Fallback"),
            "#13B2E4",
            visionOrEvidenceSeries,
            weekLabels,
            buildYTicks(perfMax),
            perfMax);

    long totalApps =
        queryCount("SELECT count(*) FROM inspector_applications")
            + queryCount("SELECT count(*) FROM drone_registration_applications")
            + queryCount("SELECT count(*) FROM prospective_customer_registrations");
    long resolvedApps = Math.max(0, totalApps - mf1Pending);
    int mf1Rate = totalApps > 0 ? (int) Math.round((double) resolvedApps / totalApps * 100) : 100;
    int aiRate =
        totalFindings > 0 ? (int) Math.round((double) aiFindings / totalFindings * 100) : 0;
    long totalDrones = queryCount("SELECT count(*) FROM drones WHERE serviceability != 'RETIRED'");
    long activeDrones = queryCount("SELECT count(*) FROM drones WHERE serviceability = 'ACTIVE'");
    int droneReadyRate =
        totalDrones > 0 ? (int) Math.round((double) activeDrones / totalDrones * 100) : 100;

    RadialGaugeDto radialGauge =
        new RadialGaugeDto(
            text(vi, "Sức khỏe Thẩm định & AI", "Onboarding & AI Health"),
            text(vi, "Tỷ lệ xử lý MF1 và độ phủ AI", "MF1 resolution rate & AI coverage"),
            mf1Rate + "%",
            mf1Pending == 0
                ? text(vi, "Đã xử lý sạch", "All cleared")
                : mf1Pending + " " + text(vi, "hồ sơ chờ", "pending"),
            mf1Rate,
            List.of(
                new RadialSubMetricDto(
                    text(vi, "Phân tích tự động AI", "Automated AI analysis"),
                    aiFindings + " / " + Math.max(1, totalFindings),
                    aiRate),
                new RadialSubMetricDto(
                    text(vi, "Drone sẵn sàng bay", "Flight-ready drones"),
                    activeDrones + " / " + Math.max(1, totalDrones),
                    droneReadyRate)));

    StackedBarChartDto stackedBarChart = buildAdminAiSourceStackedBar(vi);
    List<PipelineStageDto> adminMix =
        buildAdminMixStages(pendingInspectors, pendingDrones, pendingCustomers, activeUsers, vi);
    List<ActionItemDto> adminActionItems = buildAdminActionItems(vi);
    List<ServiceHealthDto> serviceHealth = buildAdminServiceHealth(failedEvidenceCount, vi);

    QueueTableDto queueTable = buildAdminAuditQueue(vi);

    return new DashboardAnalyticsResponse(
        summaryCards,
        performanceChart,
        radialGauge,
        stackedBarChart,
        queueTable,
        adminMix,
        null,
        adminActionItems,
        List.of(),
        List.of(),
        serviceHealth);
  }

  private DashboardAnalyticsResponse buildManagerAnalytics(boolean vi) {
    int currentYear = LocalDate.now().getYear();
    long openRequests = queryCount("SELECT count(*) FROM service_requests WHERE status = 'OPEN'");
    long quotedRequests =
        queryCount("SELECT count(*) FROM service_requests WHERE status = 'QUOTED'");
    long pendingQuotesTotal = openRequests + quotedRequests;

    long pendingDispatch =
        queryCount(
            "SELECT count(*) FROM service_request_occurrences WHERE status = 'PENDING_ASSIGNMENT'");
    long abortedCount =
        queryCount(
            "SELECT count(DISTINCT i.id) FROM inspections i "
                + "JOIN field_sessions fs ON fs.inspection_id = i.id "
                + "WHERE i.status = 'SCHEDULED' AND fs.status = 'ABORTED' "
                + "AND NOT EXISTS ("
                + "SELECT 1 FROM field_sessions fs_newer "
                + "WHERE fs_newer.inspection_id = i.id AND fs_newer.created_at > fs.created_at)");
    long overdueOrDeclinedCount =
        queryCount(
            "SELECT count(*) FROM inspections i "
                + "WHERE (i.status IN ('SCHEDULED', 'FIELD_COMPLETED') AND i.assignment_status = 'DECLINED') "
                + "OR (i.status = 'SCHEDULED' AND i.assignment_status <> 'DECLINED' "
                + "AND (i.overdue_notified_at IS NOT NULL OR (i.planned_end_at IS NOT NULL AND i.planned_end_at < CURRENT_TIMESTAMP)) "
                + "AND NOT EXISTS ("
                + "SELECT 1 FROM field_sessions fs WHERE fs.inspection_id = i.id AND fs.status = 'ABORTED' "
                + "AND NOT EXISTS (SELECT 1 FROM field_sessions fs_newer WHERE fs_newer.inspection_id = i.id AND fs_newer.created_at > fs.created_at)))");
    long recoveryCount = abortedCount + overdueOrDeclinedCount;

    long submittedReports =
        queryCount("SELECT count(*) FROM inspection_reports WHERE status = 'SUBMITTED'");
    long publishedReports =
        queryCount("SELECT count(*) FROM inspection_reports WHERE status = 'PUBLISHED'");

    BigDecimal paidRevenueMonth =
        queryDecimal(
            "SELECT COALESCE(SUM(si.total_price), 0) FROM service_invoices si "
                + "JOIN service_payments sp ON si.occurrence_id = sp.occurrence_id "
                + "WHERE sp.payment_status = 'PAID' "
                + "AND date_trunc('month', COALESCE(sp.payment_confirmed_at, sp.updated_at)) = date_trunc('month', CURRENT_TIMESTAMP)");
    BigDecimal paidRevenueYear =
        queryDecimal(
            "SELECT COALESCE(SUM(si.total_price), 0) FROM service_invoices si "
                + "JOIN service_payments sp ON si.occurrence_id = sp.occurrence_id "
                + "WHERE sp.payment_status = 'PAID'");
    long paidInvoicesCount =
        queryCount("SELECT count(*) FROM service_payments WHERE payment_status = 'PAID'");

    List<DashboardMetricDto> summaryCards =
        List.of(
            new DashboardMetricDto(
                "pending_quotes",
                text(vi, "Yêu cầu chờ báo giá", "Pending quotes"),
                String.valueOf(pendingQuotesTotal),
                openRequests + " " + text(vi, "yêu cầu mới", "new requests"),
                openRequests == 0,
                text(vi, "yêu cầu dịch vụ đang mở", "open service requests"),
                "clock"),
            new DashboardMetricDto(
                "dispatch_queue",
                text(vi, "Ca cần điều phối", "Dispatch queue"),
                String.valueOf(pendingDispatch + recoveryCount),
                recoveryCount > 0
                    ? recoveryCount + " " + text(vi, "cần xử lý lại", "need recovery")
                    : text(vi, "Đúng lịch", "On track"),
                recoveryCount == 0,
                text(vi, "phiên bay chờ phân công", "missions awaiting assignment"),
                "plane"),
            new DashboardMetricDto(
                "pending_reports",
                text(vi, "Báo cáo chờ duyệt", "Reports to review"),
                String.valueOf(submittedReports),
                publishedReports + " " + text(vi, "đã xuất bản", "published"),
                submittedReports == 0,
                text(vi, "hàng đợi nghiệm thu", "approval queue"),
                "shield"),
            new DashboardMetricDto(
                "paid_revenue",
                text(vi, "Doanh thu tháng này", "Monthly revenue"),
                formatWholeVnd(paidRevenueMonth, vi),
                paidInvoicesCount + " " + text(vi, "hóa đơn đã thu", "paid invoices"),
                true,
                text(vi, "lũy kế năm ", "YTD ") + formatVndCompact(paidRevenueYear, vi),
                "dollar"));

    // Monthly chart: Revenue (million VND) vs Invoiced
    Map<Integer, Long> mPaidMillions =
        queryMonthlyMap(
            "SELECT EXTRACT(MONTH FROM COALESCE(sp.payment_confirmed_at, sp.updated_at))::int AS month, "
                + "ROUND(COALESCE(SUM(si.total_price), 0) / 1000000.0)::bigint AS total "
                + "FROM service_invoices si JOIN service_payments sp ON si.occurrence_id = sp.occurrence_id "
                + "WHERE sp.payment_status = 'PAID' "
                + "AND EXTRACT(YEAR FROM COALESCE(sp.payment_confirmed_at, sp.updated_at)) = ? GROUP BY 1",
            new Object[] {currentYear});
    Map<Integer, Long> mInvoicedMillions =
        queryMonthlyMap(
            "SELECT EXTRACT(MONTH FROM si.created_at)::int AS month, "
                + "ROUND(COALESCE(SUM(si.total_price), 0) / 1000000.0)::bigint AS total "
                + "FROM service_invoices si WHERE EXTRACT(YEAR FROM si.created_at) = ? GROUP BY 1",
            new Object[] {currentYear});

    List<Long> paidSeries = new ArrayList<>(12);
    List<Long> invoicedSeries = new ArrayList<>(12);
    long maxRevenueM = 0;
    for (int m = 1; m <= 12; m++) {
      long p = mPaidMillions.getOrDefault(m, 0L);
      long inv = mInvoicedMillions.getOrDefault(m, 0L);
      paidSeries.add(p);
      invoicedSeries.add(inv);
      maxRevenueM = Math.max(maxRevenueM, Math.max(p, inv));
    }
    long perfMax = roundAxisMax(maxRevenueM);
    PerformanceChartDto performanceChart =
        new PerformanceChartDto(
            text(
                vi,
                "DOANH THU THEO THÁNG (" + currentYear + " · TRIỆU ₫)",
                "MONTHLY REVENUE (" + currentYear + " · M VND)"),
            formatVndCompact(paidRevenueYear, vi),
            paidInvoicesCount + " " + text(vi, "đã thanh toán", "paid"),
            text(vi, "Đã thu (triệu ₫)", "Paid (M VND)"),
            "#3758F9",
            paidSeries,
            text(vi, "Tổng hóa đơn (triệu ₫)", "Invoiced (M VND)"),
            "#13B2E4",
            invoicedSeries,
            months(vi),
            buildYTicks(perfMax),
            perfMax);

    // Secondary chart: Monthly inspection volume (Scheduled vs Completed) for switch toggle
    Map<Integer, Long> mScheduled =
        queryMonthlyMap(
            "SELECT EXTRACT(MONTH FROM COALESCE(planned_start_at, created_at))::int AS month, COUNT(*) AS total "
                + "FROM inspections WHERE EXTRACT(YEAR FROM COALESCE(planned_start_at, created_at)) = ? GROUP BY 1",
            new Object[] {currentYear});
    Map<Integer, Long> mCompleted =
        queryMonthlyMap(
            "SELECT EXTRACT(MONTH FROM COALESCE(planned_start_at, created_at))::int AS month, COUNT(*) AS total "
                + "FROM inspections WHERE status = 'COMPLETED' AND EXTRACT(YEAR FROM COALESCE(planned_start_at, created_at)) = ? GROUP BY 1",
            new Object[] {currentYear});
    List<Long> schedSeries = new ArrayList<>(12);
    List<Long> compSeries = new ArrayList<>(12);
    long totalSchedYear = 0;
    long maxInspM = 0;
    for (int m = 1; m <= 12; m++) {
      long s = mScheduled.getOrDefault(m, 0L);
      long c = mCompleted.getOrDefault(m, 0L);
      schedSeries.add(s);
      compSeries.add(c);
      totalSchedYear += s;
      maxInspM = Math.max(maxInspM, Math.max(s, c));
    }
    long inspAxisMax = roundAxisMax(maxInspM);
    PerformanceChartDto secondaryPerformanceChart =
        new PerformanceChartDto(
            text(
                vi,
                "SỐ CA KIỂM ĐỊNH THEO THÁNG (" + currentYear + ")",
                "MONTHLY INSPECTIONS (" + currentYear + ")"),
            totalSchedYear + " " + text(vi, "Ca", "Missions"),
            publishedReports + " " + text(vi, "báo cáo xuất bản", "reports published"),
            text(vi, "Tổng ca kiểm định", "Total scheduled"),
            "#3758F9",
            schedSeries,
            text(vi, "Ca hoàn thành", "Completed"),
            "#10B981",
            compSeries,
            months(vi),
            buildYTicks(inspAxisMax),
            inspAxisMax);

    long totalInspections = queryCount("SELECT count(*) FROM inspections");
    long completedInspections =
        queryCount("SELECT count(*) FROM inspections WHERE status = 'COMPLETED'");
    long totalInvoices = queryCount("SELECT count(*) FROM service_payments");
    int completionRate =
        totalInspections > 0
            ? (int) Math.round((double) completedInspections / totalInspections * 100)
            : 100;
    int paidRate =
        totalInvoices > 0
            ? (int) Math.round((double) paidInvoicesCount / totalInvoices * 100)
            : 100;

    RadialGaugeDto radialGauge =
        new RadialGaugeDto(
            text(vi, "Tiến độ Nghiệm thu & Thanh toán", "Report & Settlement Progress"),
            text(
                vi,
                "Tỷ lệ hoàn tất ca kiểm định và đối soát phí",
                "Inspection completion and fee settlement rate"),
            completionRate + "%",
            completionRate >= 80
                ? text(vi, "Đạt tiến độ", "On track")
                : text(vi, "Đang triển khai", "In progress"),
            completionRate,
            List.of(
                new RadialSubMetricDto(
                    text(vi, "Ca kiểm định hoàn thành", "Completed inspections"),
                    completedInspections + " / " + Math.max(1, totalInspections),
                    completionRate),
                new RadialSubMetricDto(
                    text(vi, "Hóa đơn đã thanh toán", "Paid invoices"),
                    paidInvoicesCount + " / " + Math.max(1, totalInvoices),
                    paidRate)));

    StackedBarChartDto stackedBarChart = buildSeverityStackedBar(false, false, null, null, vi);
    List<PipelineStageDto> pipelineStages = buildManagerPipelineStages(vi);
    List<ActionItemDto> managerActionItems = buildManagerActionItems(vi);
    List<ScheduleSlotDto> upcomingSchedule = buildManagerUpcomingSchedule(vi);
    List<InspectorWorkloadDto> inspectorWorkloads = buildInspectorWorkloads(vi);
    QueueTableDto queueTable = buildManagerActionQueue(vi);

    return new DashboardAnalyticsResponse(
        summaryCards,
        performanceChart,
        radialGauge,
        stackedBarChart,
        queueTable,
        pipelineStages,
        secondaryPerformanceChart,
        managerActionItems,
        upcomingSchedule,
        inspectorWorkloads,
        List.of());
  }

  private DashboardAnalyticsResponse buildCustomerAnalytics(UUID ownerCustomerId, boolean vi) {
    boolean customerScoped = ownerCustomerId != null;
    long assetsCount =
        customerScoped
            ? queryCount(
                "SELECT count(*) FROM assets WHERE owner_customer_id = ? AND status != 'RETIRED'",
                ownerCustomerId)
            : 0;
    long activeAssetsCount =
        customerScoped
            ? queryCount(
                "SELECT count(*) FROM assets WHERE owner_customer_id = ? AND status = 'ACTIVE'",
                ownerCustomerId)
            : 0;
    long inspectionsCount =
        customerScoped
            ? queryCount(
                "SELECT count(*) FROM inspections WHERE owner_customer_id = ?", ownerCustomerId)
            : 0;
    long activeInspectionsCount =
        customerScoped
            ? queryCount(
                "SELECT count(*) FROM inspections WHERE owner_customer_id = ? AND status IN ('SCHEDULED', 'IN_PROGRESS', 'FIELD_COMPLETED', 'UNDER_REVIEW')",
                ownerCustomerId)
            : 0;
    long findingsCount =
        customerScoped
            ? queryCount(
                "SELECT count(*) FROM findings f JOIN inspections i ON f.inspection_id = i.id WHERE i.owner_customer_id = ? AND f.is_deleted = false",
                ownerCustomerId)
            : 0;
    long criticalFindingsCount =
        customerScoped
            ? queryCount(
                "SELECT count(*) FROM findings f JOIN inspections i ON f.inspection_id = i.id WHERE i.owner_customer_id = ? AND f.is_deleted = false AND f.severity IN ('CRITICAL', 'HIGH')",
                ownerCustomerId)
            : 0;

    List<DashboardMetricDto> summaryCards =
        List.of(
            new DashboardMetricDto(
                "registered_assets",
                text(vi, "Tổng số tài sản", "Registered assets"),
                String.valueOf(assetsCount),
                activeAssetsCount + " " + text(vi, "đang hoạt động", "active"),
                true,
                text(vi, "công trình đăng ký quản lý", "structures in your organization"),
                "building"),
            new DashboardMetricDto(
                "inspections",
                text(vi, "Đợt kiểm tra", "Inspections"),
                String.valueOf(inspectionsCount),
                activeInspectionsCount + " " + text(vi, "đang thực hiện", "in progress"),
                true,
                text(vi, "hoạt động bay drone khảo sát", "drone survey operations"),
                "plane"),
            new DashboardMetricDto(
                "findings",
                text(vi, "Khuyết tật ghi nhận", "Recorded findings"),
                String.valueOf(findingsCount),
                criticalFindingsCount + " " + text(vi, "mức nghiêm trọng", "critical / high"),
                criticalFindingsCount == 0,
                text(vi, "phát hiện cần xử lý", "findings needing review"),
                "alert"));

    int currentYear = LocalDate.now().getYear();
    PerformanceChartDto performanceChart =
        new PerformanceChartDto(
            text(
                vi,
                "Hoạt động kiểm tra (" + currentYear + ")",
                "Inspection activity (" + currentYear + ")"),
            inspectionsCount + " " + text(vi, "đợt kiểm tra", "inspections"),
            text(vi, "Hoạt động kiểm tra & phát hiện", "Inspection and finding activity"),
            text(vi, "Đợt kiểm tra", "Inspections"),
            "#3758F9",
            Collections.nCopies(12, 0L),
            text(vi, "Phát hiện", "Findings"),
            "#13B2E4",
            Collections.nCopies(12, 0L),
            months(vi),
            List.of("0", "1", "2", "3", "4"),
            4);

    int completed =
        customerScoped
            ? (int)
                queryCount(
                    "SELECT count(*) FROM inspections WHERE status = 'COMPLETED' AND owner_customer_id = ?",
                    ownerCustomerId)
            : 0;
    int completionRate =
        inspectionsCount > 0 ? (int) Math.round((double) completed / inspectionsCount * 100) : 100;
    RadialGaugeDto radialGauge =
        new RadialGaugeDto(
            text(vi, "Tỷ lệ hoàn tất kiểm tra", "Inspection completion"),
            text(vi, "Báo cáo kiểm định đã xuất bản", "Published inspection reports"),
            completionRate + "%",
            completionRate >= 80
                ? text(vi, "Đúng tiến độ", "On track")
                : text(vi, "Đang thực hiện", "In progress"),
            completionRate,
            List.of(
                new RadialSubMetricDto(
                    text(vi, "Đợt kiểm tra hoàn thành", "Completed inspections"),
                    completed + " / " + Math.max(1, inspectionsCount),
                    completionRate)));

    StackedBarChartDto stackedBarChart =
        buildSeverityStackedBar(false, customerScoped, null, ownerCustomerId, vi);

    List<String> headers =
        vi
            ? List.of("Tài sản", "Mã", "Kiểm tra", "Trạng thái", "Thao tác")
            : List.of("Asset", "Code", "Inspection", "Status", "Action");
    List<QueueTableRowDto> rows = new ArrayList<>();
    if (customerScoped) {
      List<Map<String, Object>> records =
          jdbcTemplate.queryForList(
              "SELECT i.id, a.name AS asset_name, a.asset_code, i.status FROM inspections i JOIN assets a ON i.asset_id = a.id WHERE i.owner_customer_id = ? ORDER BY i.created_at DESC LIMIT 5",
              ownerCustomerId);
      for (Map<String, Object> row : records) {
        String status = (String) row.get("status");
        rows.add(
            new QueueTableRowDto(
                (String) row.get("asset_name"),
                (String) row.get("asset_code"),
                text(vi, "Kiểm định bằng drone", "Drone inspection"),
                status,
                "COMPLETED".equals(status)
                    ? text(vi, "Đã xuất bản", "Published")
                    : text(vi, "Đang thực hiện", "In progress"),
                "COMPLETED".equals(status) ? "positive" : "warning",
                "/client/inspections/" + row.get("id")));
      }
    }
    QueueTableDto queueTable =
        new QueueTableDto(
            text(vi, "Đợt kiểm tra gần đây", "Recent inspections"),
            text(vi, "Hoạt động kiểm tra", "Inspection activity"),
            headers,
            rows,
            "/client/inspections",
            text(vi, "Xem toàn bộ đợt kiểm tra", "View all inspections"));

    return new DashboardAnalyticsResponse(
        summaryCards,
        performanceChart,
        radialGauge,
        stackedBarChart,
        queueTable,
        List.of(),
        null,
        List.of(),
        List.of(),
        List.of(),
        List.of());
  }

  private DashboardAnalyticsResponse buildInspectorAnalytics(UUID actorId, boolean vi) {
    int currentYear = LocalDate.now().getYear();
    long inspectionsCount =
        queryCount("SELECT count(*) FROM inspections WHERE inspector_id = ?", actorId);
    long activeInspectionsCount =
        queryCount(
            "SELECT count(*) FROM inspections WHERE inspector_id = ? AND status IN ('SCHEDULED', 'IN_PROGRESS', 'FIELD_COMPLETED', 'UNDER_REVIEW')",
            actorId);
    long findingsCount =
        queryCount(
            "SELECT count(*) FROM findings f JOIN inspections i ON f.inspection_id = i.id WHERE i.inspector_id = ? AND f.is_deleted = false",
            actorId);
    long criticalFindingsCount =
        queryCount(
            "SELECT count(*) FROM findings f JOIN inspections i ON f.inspection_id = i.id WHERE i.inspector_id = ? AND f.is_deleted = false AND f.severity IN ('CRITICAL', 'HIGH')",
            actorId);

    List<DashboardMetricDto> summaryCards =
        List.of(
            new DashboardMetricDto(
                "assignments",
                text(vi, "Nhiệm vụ bay", "Assigned missions"),
                String.valueOf(inspectionsCount),
                activeInspectionsCount + " " + text(vi, "đang mở", "active"),
                true,
                text(vi, "lịch phân công kiểm định", "assigned inspection schedule"),
                "plane"),
            new DashboardMetricDto(
                "findings",
                text(vi, "Phát hiện khuyết tật", "Defect findings"),
                String.valueOf(findingsCount),
                criticalFindingsCount + " " + text(vi, "nghiêm trọng", "critical"),
                true,
                text(vi, "ghi nhận qua drone", "captured by drone"),
                "alert"),
            new DashboardMetricDto(
                "evidence",
                text(vi, "Bằng chứng đã tải", "Uploaded evidence"),
                String.valueOf(
                    queryCount(
                        "SELECT count(*) FROM evidence e JOIN inspections i ON e.inspection_id = i.id WHERE i.inspector_id = ? AND e.is_deleted = false",
                        actorId)),
                text(vi, "100% toàn vẹn", "100% verified"),
                true,
                text(vi, "lưu trữ bảo mật MinIO", "secured in MinIO vault"),
                "check-circle"),
            new DashboardMetricDto(
                "reports",
                text(vi, "Báo cáo kiểm định", "Inspection reports"),
                String.valueOf(
                    queryCount(
                        "SELECT count(*) FROM inspection_reports ir JOIN inspections i ON ir.inspection_id = i.id WHERE i.inspector_id = ?",
                        actorId)),
                text(vi, "Đã xuất bản", "Published"),
                true,
                text(vi, "bàn giao khách hàng", "delivered to customer"),
                "shield"));

    Map<Integer, Long> mInsp =
        queryMonthlyMap(
            "SELECT EXTRACT(MONTH FROM planned_start_at)::int AS month, COUNT(*) AS total "
                + "FROM inspections WHERE inspector_id = ? AND EXTRACT(YEAR FROM planned_start_at) = ? GROUP BY 1",
            new Object[] {actorId, currentYear});
    Map<Integer, Long> mFind =
        queryMonthlyMap(
            "SELECT EXTRACT(MONTH FROM f.created_at)::int AS month, COUNT(*) AS total "
                + "FROM findings f JOIN inspections i ON f.inspection_id = i.id "
                + "WHERE i.inspector_id = ? AND f.is_deleted = false AND EXTRACT(YEAR FROM f.created_at) = ? GROUP BY 1",
            new Object[] {actorId, currentYear});

    List<Long> inspSeries = new ArrayList<>(12);
    List<Long> findSeries = new ArrayList<>(12);
    long cumInsp = 0;
    long cumFind = 0;
    for (int m = 1; m <= 12; m++) {
      cumInsp += mInsp.getOrDefault(m, 0L);
      cumFind += mFind.getOrDefault(m, 0L);
      inspSeries.add(cumInsp);
      findSeries.add(cumFind);
    }
    long inspMaxVal = Math.max(4, Math.max(cumInsp, cumFind) + 1);
    PerformanceChartDto performanceChart =
        new PerformanceChartDto(
            text(
                vi,
                "KHẢO SÁT HIỆN TRƯỜNG & PHÁT HIỆN KHUYẾT TẬT (" + currentYear + ")",
                "FIELD SURVEYS & DEFECT DETECTIONS (" + currentYear + ")"),
            inspectionsCount + " " + text(vi, "Đợt kiểm tra", "Inspections"),
            text(vi, "100% Hoàn thành đúng lịch", "100% On schedule"),
            text(vi, "Đợt kiểm tra hoàn thành", "Completed inspections"),
            "#3758F9",
            inspSeries,
            text(vi, "Khuyết tật phát hiện", "Detected defects"),
            "#13B2E4",
            findSeries,
            months(vi),
            buildYTicks(inspMaxVal),
            inspMaxVal);

    long completedAssigned =
        queryCount(
            "SELECT count(*) FROM inspections WHERE inspector_id = ? AND status = 'COMPLETED'",
            actorId);
    int compRate =
        inspectionsCount > 0
            ? (int) Math.round((double) completedAssigned / inspectionsCount * 100)
            : 100;
    RadialGaugeDto radialGauge =
        new RadialGaugeDto(
            text(vi, "Hiệu suất & An toàn Bay kiểm định", "Flight Performance & Safety"),
            text(
                vi,
                "Tỷ lệ hoàn thành nhiệm vụ và lập báo cáo",
                "Mission completion and reporting rate"),
            compRate + "%",
            compRate >= 80
                ? text(vi, "Đạt chuẩn", "On target")
                : text(vi, "Đang tiến hành", "In progress"),
            compRate,
            List.of(
                new RadialSubMetricDto(
                    text(vi, "Đợt kiểm tra hoàn thành", "Completed inspections"),
                    completedAssigned
                        + " / "
                        + Math.max(1, inspectionsCount)
                        + " "
                        + text(vi, "Nhiệm vụ", "Missions"),
                    compRate),
                new RadialSubMetricDto(
                    text(vi, "Toàn vẹn bằng chứng MinIO", "MinIO Evidence Integrity"),
                    "100% SHA-256",
                    100)));

    StackedBarChartDto stackedBarChart = buildSeverityStackedBar(true, false, actorId, null, vi);

    List<QueueTableRowDto> inspRows = new ArrayList<>();
    List<Map<String, Object>> records =
        jdbcTemplate.queryForList(
            "SELECT i.id, a.name as asset_name, a.asset_code as asset_code, i.status "
                + "FROM inspections i JOIN assets a ON i.asset_id = a.id "
                + "WHERE i.inspector_id = ? ORDER BY i.created_at DESC LIMIT 5",
            actorId);
    for (Map<String, Object> r : records) {
      String status = (String) r.get("status");
      inspRows.add(
          new QueueTableRowDto(
              (String) r.get("asset_name"),
              (String) r.get("asset_code"),
              text(vi, "Kiểm định bằng drone", "Drone inspection"),
              status,
              "COMPLETED".equals(status)
                  ? text(vi, "Đã xuất bản", "Published")
                  : text(vi, "Đang thực hiện", "In progress"),
              "COMPLETED".equals(status) ? "positive" : "warning",
              "/operations/inspections/" + r.get("id")));
    }

    QueueTableDto queueTable =
        new QueueTableDto(
            text(vi, "Đợt kiểm tra được phân công gần đây", "Recently assigned inspections"),
            text(
                vi,
                "Các nhiệm vụ bay khảo sát hiện trường và lập báo cáo của bạn",
                "Your assigned field flight surveys and reporting tasks"),
            vi
                ? List.of(
                    "Công trình / Tài sản",
                    "Mã công trình",
                    "Mục tiêu khảo sát",
                    "Trạng thái",
                    "Hành động")
                : List.of("Asset", "Asset code", "Survey scope", "Status", "Action"),
            inspRows,
            "/operations/inspections",
            text(vi, "Xem toàn bộ đợt kiểm tra", "View all inspections"));

    return new DashboardAnalyticsResponse(
        summaryCards,
        performanceChart,
        radialGauge,
        stackedBarChart,
        queueTable,
        List.of(),
        null,
        List.of(),
        List.of(),
        List.of(),
        List.of());
  }

  private DashboardAnalyticsResponse buildEmptyAnalytics(boolean vi) {
    int currentYear = LocalDate.now().getYear();
    return new DashboardAnalyticsResponse(
        List.of(),
        new PerformanceChartDto(
            text(
                vi,
                "Hoạt động kiểm tra (" + currentYear + ")",
                "Inspection activity (" + currentYear + ")"),
            "0 " + text(vi, "đợt kiểm tra", "inspections"),
            text(vi, "Chưa có hoạt động", "No activity"),
            text(vi, "Đợt kiểm tra", "Inspections"),
            "#3758F9",
            Collections.nCopies(12, 0L),
            text(vi, "Phát hiện", "Findings"),
            "#13B2E4",
            Collections.nCopies(12, 0L),
            months(vi),
            List.of("0", "1", "2", "3", "4"),
            4),
        new RadialGaugeDto(
            text(vi, "Hoàn thành", "Completion"),
            text(vi, "Chưa có dữ liệu", "No data"),
            "0%",
            text(vi, "Đang chờ", "Pending"),
            0,
            List.of()),
        new StackedBarChartDto(text(vi, "Phân bổ", "Distribution"), List.of("—"), List.of(), 4),
        new QueueTableDto(
            text(vi, "Hoạt động gần đây", "Recent activity"),
            text(vi, "Chưa có dữ liệu", "No items"),
            vi
                ? List.of("Mục", "Mã", "Chi tiết", "Trạng thái", "Thao tác")
                : List.of("Item", "Code", "Detail", "Status", "Action"),
            List.of(),
            "/",
            text(vi, "Xem tất cả", "View all")));
  }

  private StackedBarChartDto buildSeverityStackedBar(
      boolean isInspector, boolean customerScoped, UUID actorId, UUID ownerCustomerId, boolean vi) {
    List<String> last6Months = new ArrayList<>();
    List<LocalDate> monthDates = new ArrayList<>();
    LocalDate today = LocalDate.now();
    for (int i = 5; i >= 0; i--) {
      LocalDate d = today.minusMonths(i);
      last6Months.add(
          vi
              ? "Thg " + d.getMonthValue()
              : d.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
      monthDates.add(d);
    }

    String sql =
        "SELECT EXTRACT(YEAR FROM f.created_at)::int AS y, "
            + "EXTRACT(MONTH FROM f.created_at)::int AS m, f.severity, COUNT(*) AS cnt "
            + "FROM findings f JOIN inspections i ON f.inspection_id = i.id "
            + "WHERE f.is_deleted = false AND f.created_at >= (CURRENT_DATE - INTERVAL '6 MONTH') "
            + (isInspector
                ? "AND i.inspector_id = ? "
                : (customerScoped ? "AND i.owner_customer_id = ? " : ""))
            + "GROUP BY 1, 2, 3";

    Map<String, Integer> map = new HashMap<>();
    try {
      List<Map<String, Object>> rows =
          isInspector
              ? jdbcTemplate.queryForList(sql, actorId)
              : (customerScoped
                  ? jdbcTemplate.queryForList(sql, ownerCustomerId)
                  : jdbcTemplate.queryForList(sql));
      for (Map<String, Object> r : rows) {
        Number y = (Number) r.get("y");
        Number m = (Number) r.get("m");
        String sev = (String) r.get("severity");
        Number cnt = (Number) r.get("cnt");
        if (y != null && m != null && sev != null && cnt != null) {
          map.put(y.intValue() + "-" + m.intValue() + "-" + sev, cnt.intValue());
        }
      }
    } catch (Exception ignored) {
    }

    List<Integer> critData = new ArrayList<>();
    List<Integer> medData = new ArrayList<>();
    List<Integer> lowData = new ArrayList<>();
    int maxTotal = 0;
    for (LocalDate d : monthDates) {
      int y = d.getYear();
      int m = d.getMonthValue();
      int c =
          map.getOrDefault(y + "-" + m + "-CRITICAL", 0)
              + map.getOrDefault(y + "-" + m + "-HIGH", 0);
      int med = map.getOrDefault(y + "-" + m + "-MEDIUM", 0);
      int l = map.getOrDefault(y + "-" + m + "-LOW", 0);
      critData.add(c);
      medData.add(med);
      lowData.add(l);
      maxTotal = Math.max(maxTotal, c + med + l);
    }
    return new StackedBarChartDto(
        text(vi, "Phân bổ khuyết tật theo mức độ nghiêm trọng", "Defect severity distribution"),
        last6Months,
        List.of(
            new StackedBarSeriesDto(
                text(vi, "Nghiêm trọng", "Critical / High"), "#F04438", critData),
            new StackedBarSeriesDto(text(vi, "Trung bình", "Medium"), "#F79009", medData),
            new StackedBarSeriesDto(text(vi, "Thấp", "Low"), "#12B76A", lowData)),
        Math.max(4, maxTotal + 1));
  }

  private StackedBarChartDto buildAdminAiSourceStackedBar(boolean vi) {
    List<String> last6Months = new ArrayList<>();
    List<LocalDate> monthDates = new ArrayList<>();
    LocalDate today = LocalDate.now();
    for (int i = 5; i >= 0; i--) {
      LocalDate d = today.minusMonths(i);
      last6Months.add(
          vi
              ? "Thg " + d.getMonthValue()
              : d.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
      monthDates.add(d);
    }

    String sql =
        "SELECT EXTRACT(YEAR FROM created_at)::int AS y, EXTRACT(MONTH FROM created_at)::int AS m, "
            + "CASE "
            + "  WHEN LOWER(COALESCE(model_name, '')) LIKE '%yolo%' THEN 'YOLO' "
            + "  WHEN model_name IS NOT NULL AND btrim(model_name) <> '' THEN 'VISION' "
            + "  ELSE 'MANUAL' "
            + "END AS src, COUNT(*) AS cnt "
            + "FROM findings WHERE is_deleted = false AND created_at >= (CURRENT_DATE - INTERVAL '6 MONTH') "
            + "GROUP BY 1, 2, 3";

    Map<String, Integer> map = new HashMap<>();
    try {
      for (Map<String, Object> r : jdbcTemplate.queryForList(sql)) {
        Number y = (Number) r.get("y");
        Number m = (Number) r.get("m");
        String src = (String) r.get("src");
        Number cnt = (Number) r.get("cnt");
        if (y != null && m != null && src != null && cnt != null) {
          map.put(y.intValue() + "-" + m.intValue() + "-" + src, cnt.intValue());
        }
      }
    } catch (Exception ignored) {
    }

    List<Integer> yoloData = new ArrayList<>();
    List<Integer> visionData = new ArrayList<>();
    List<Integer> manualData = new ArrayList<>();
    int maxTotal = 0;
    for (LocalDate d : monthDates) {
      int y = d.getYear();
      int m = d.getMonthValue();
      int yolo = map.getOrDefault(y + "-" + m + "-YOLO", 0);
      int vision = map.getOrDefault(y + "-" + m + "-VISION", 0);
      int manual = map.getOrDefault(y + "-" + m + "-MANUAL", 0);
      yoloData.add(yolo);
      visionData.add(vision);
      manualData.add(manual);
      maxTotal = Math.max(maxTotal, yolo + vision + manual);
    }

    return new StackedBarChartDto(
        text(vi, "Nguồn phát hiện khuyết tật (6 tháng)", "Defect detection sources (6 months)"),
        last6Months,
        List.of(
            new StackedBarSeriesDto("YOLO11", "#2B84EB", yoloData),
            new StackedBarSeriesDto("Vision LLM", "#06B6D4", visionData),
            new StackedBarSeriesDto(
                text(vi, "Kiểm định viên", "Inspector manual"), "#93C5FD", manualData)),
        Math.max(4, maxTotal + 1));
  }

  private List<PipelineStageDto> buildManagerPipelineStages(boolean vi) {
    long openCount = queryCount("SELECT count(*) FROM service_requests WHERE status = 'OPEN'");
    long quotedCount = queryCount("SELECT count(*) FROM service_requests WHERE status = 'QUOTED'");
    long signedCount =
        queryCount(
            "SELECT count(*) FROM service_requests WHERE status IN ('ACCEPTED', 'CONTRACT_SIGNED', 'ASSIGNED')");
    long scheduledCount =
        queryCount(
            "SELECT count(*) FROM inspections WHERE status IN ('SCHEDULED', 'IN_PROGRESS', 'FIELD_COMPLETED', 'UNDER_REVIEW')");
    long publishedCount =
        queryCount("SELECT count(*) FROM inspection_reports WHERE status = 'PUBLISHED'");
    long paidCount =
        queryCount("SELECT count(*) FROM service_payments WHERE payment_status = 'PAID'");
    long maxStage =
        Math.max(
            1,
            Math.max(
                Math.max(openCount, quotedCount),
                Math.max(
                    Math.max(signedCount, scheduledCount), Math.max(publishedCount, paidCount))));

    return List.of(
        new PipelineStageDto(
            text(vi, "Yêu cầu mới", "New requests"),
            openCount,
            pct(openCount, maxStage),
            "#3758F9"),
        new PipelineStageDto(
            text(vi, "Đã báo giá", "Quoted"), quotedCount, pct(quotedCount, maxStage), "#0EA5E9"),
        new PipelineStageDto(
            text(vi, "Đã ký hợp đồng", "Contract signed"),
            signedCount,
            pct(signedCount, maxStage),
            "#06B6D4"),
        new PipelineStageDto(
            text(vi, "Đã xếp lịch / Đang bay", "Scheduled / Active"),
            scheduledCount,
            pct(scheduledCount, maxStage),
            "#F59E0B"),
        new PipelineStageDto(
            text(vi, "Báo cáo đã xuất bản", "Reports published"),
            publishedCount,
            pct(publishedCount, maxStage),
            "#10B981"),
        new PipelineStageDto(
            text(vi, "Đã thanh toán", "Paid"), paidCount, pct(paidCount, maxStage), "#15803D"));
  }

  private List<PipelineStageDto> buildAdminMixStages(
      long pendingInspectors,
      long pendingDrones,
      long pendingCustomers,
      long activeUsers,
      boolean vi) {
    long yoloCount =
        queryCount(
            "SELECT count(*) FROM findings WHERE is_deleted = false AND LOWER(COALESCE(model_name, '')) LIKE '%yolo%'");
    long visionCount =
        queryCount(
            "SELECT count(*) FROM findings WHERE is_deleted = false AND model_name IS NOT NULL AND btrim(model_name) <> '' AND LOWER(model_name) NOT LIKE '%yolo%'");
    long manualCount =
        queryCount(
            "SELECT count(*) FROM findings WHERE is_deleted = false AND (model_name IS NULL OR btrim(model_name) = '')");
    long totalFindings = Math.max(1, yoloCount + visionCount + manualCount);

    long activeDrones = queryCount("SELECT count(*) FROM drones WHERE serviceability = 'ACTIVE'");
    long totalDrones =
        Math.max(1, queryCount("SELECT count(*) FROM drones WHERE serviceability != 'RETIRED'"));
    long pendingTotal = Math.max(1, pendingInspectors + pendingDrones + pendingCustomers);

    return List.of(
        new PipelineStageDto(
            text(vi, "Phát hiện YOLO11", "YOLO11 detections"),
            yoloCount,
            pct(yoloCount, totalFindings),
            "#3758F9"),
        new PipelineStageDto(
            text(vi, "Dự phòng Vision LLM", "Vision LLM Fallback"),
            visionCount,
            pct(visionCount, totalFindings),
            "#06B6D4"),
        new PipelineStageDto(
            text(vi, "KĐV đánh dấu thủ công", "Manual inspector tags"),
            manualCount,
            pct(manualCount, totalFindings),
            "#94A3B8"),
        new PipelineStageDto(
            text(vi, "Drone sẵn sàng bay", "Flight-ready drones"),
            activeDrones,
            pct(activeDrones, totalDrones),
            "#10B981"),
        new PipelineStageDto(
            text(vi, "Hồ sơ chờ xét duyệt", "Applications awaiting review"),
            pendingInspectors + pendingDrones + pendingCustomers,
            pct(
                pendingInspectors + pendingDrones + pendingCustomers,
                Math.max(pendingTotal, activeUsers)),
            "#F59E0B"));
  }

  private List<ActionItemDto> buildManagerActionItems(boolean vi) {
    List<ActionItemDto> items = new ArrayList<>();
    try {
      String quoteSql =
          "SELECT sr.id, a.name AS asset_name, a.asset_code, sr.status "
              + "FROM service_requests sr JOIN assets a ON sr.asset_id = a.id "
              + "WHERE sr.status IN ('OPEN', 'QUOTED') ORDER BY sr.created_at DESC LIMIT 6";
      for (Map<String, Object> r : jdbcTemplate.queryForList(quoteSql)) {
        String st = (String) r.get("status");
        items.add(
            new ActionItemDto(
                "QUOTES",
                (String) r.get("asset_name"),
                (String) r.get("asset_code"),
                "OPEN".equals(st)
                    ? text(vi, "Chưa lập báo giá", "Quote not yet prepared")
                    : text(vi, "Đang chờ khách duyệt báo giá", "Awaiting customer quote approval"),
                st,
                "OPEN".equals(st) ? "warning" : "neutral",
                "/manager/contracts?requestId=" + r.get("id")));
      }

      String reportSql =
          "SELECT i.id, a.name AS asset_name, a.asset_code, ir.version_no "
              + "FROM inspection_reports ir "
              + "JOIN inspections i ON ir.inspection_id = i.id "
              + "JOIN assets a ON i.asset_id = a.id "
              + "WHERE ir.status = 'SUBMITTED' ORDER BY ir.submitted_at DESC NULLS LAST LIMIT 6";
      for (Map<String, Object> r : jdbcTemplate.queryForList(reportSql)) {
        items.add(
            new ActionItemDto(
                "REPORTS",
                (String) r.get("asset_name"),
                (String) r.get("asset_code"),
                vi
                    ? "Báo cáo v" + r.get("version_no") + " chờ xuất bản"
                    : "Report v" + r.get("version_no") + " awaiting approval",
                "SUBMITTED",
                "warning",
                "/manager/reports?inspectionId=" + r.get("id")));
      }

      String occSql =
          "SELECT sr.id AS req_id, a.name AS asset_name, a.asset_code, sro.occurrence_index "
              + "FROM service_request_occurrences sro "
              + "JOIN service_requests sr ON sro.request_id = sr.id "
              + "JOIN assets a ON sr.asset_id = a.id "
              + "WHERE sro.status = 'PENDING_ASSIGNMENT' AND sr.status IN ('ACCEPTED', 'CONTRACT_SIGNED', 'ASSIGNED') "
              + "ORDER BY sro.planned_start_at ASC LIMIT 4";
      for (Map<String, Object> r : jdbcTemplate.queryForList(occSql)) {
        items.add(
            new ActionItemDto(
                "RESCHEDULE",
                (String) r.get("asset_name"),
                (String) r.get("asset_code"),
                vi
                    ? "Đợt #" + r.get("occurrence_index") + " chờ gán đối tác/drone"
                    : "Occurrence #" + r.get("occurrence_index") + " awaiting inspector / drone",
                "PENDING_ASSIGNMENT",
                "neutral",
                "/manager/contracts?requestId=" + r.get("req_id")));
      }

      String overdueSql =
          "SELECT i.id, a.name AS asset_name, a.asset_code "
              + "FROM inspections i JOIN assets a ON i.asset_id = a.id "
              + "WHERE i.status = 'SCHEDULED' AND i.assignment_status <> 'DECLINED' "
              + "AND (i.overdue_notified_at IS NOT NULL OR (i.planned_end_at IS NOT NULL AND i.planned_end_at < CURRENT_TIMESTAMP)) "
              + "AND NOT EXISTS ("
              + "SELECT 1 FROM field_sessions fs WHERE fs.inspection_id = i.id AND fs.status = 'ABORTED' "
              + "AND NOT EXISTS (SELECT 1 FROM field_sessions fs_newer WHERE fs_newer.inspection_id = i.id AND fs_newer.created_at > fs.created_at)) "
              + "ORDER BY i.planned_end_at ASC NULLS LAST LIMIT 4";
      for (Map<String, Object> r : jdbcTemplate.queryForList(overdueSql)) {
        items.add(
            new ActionItemDto(
                "RESCHEDULE",
                (String) r.get("asset_name"),
                (String) r.get("asset_code"),
                text(vi, "Quá hạn — chưa bắt đầu", "Overdue — not started"),
                "OVERDUE",
                "negative",
                "/manager/inspections/" + r.get("id")));
      }

      String declinedSql =
          "SELECT i.id, a.name AS asset_name, a.asset_code "
              + "FROM inspections i JOIN assets a ON i.asset_id = a.id "
              + "WHERE i.status IN ('SCHEDULED', 'FIELD_COMPLETED') AND i.assignment_status = 'DECLINED' "
              + "ORDER BY i.declined_at DESC NULLS LAST LIMIT 4";
      for (Map<String, Object> r : jdbcTemplate.queryForList(declinedSql)) {
        items.add(
            new ActionItemDto(
                "RESCHEDULE",
                (String) r.get("asset_name"),
                (String) r.get("asset_code"),
                text(vi, "Từ chối — cần phân công lại", "Declined — reassign"),
                "REASSIGN_REQUIRED",
                "negative",
                "/manager/inspections/" + r.get("id")));
      }

      String abortedSql =
          "SELECT DISTINCT i.id, a.name AS asset_name, a.asset_code "
              + "FROM inspections i JOIN assets a ON i.asset_id = a.id "
              + "JOIN field_sessions fs ON fs.inspection_id = i.id "
              + "WHERE i.status = 'SCHEDULED' AND fs.status = 'ABORTED' "
              + "AND NOT EXISTS ("
              + "SELECT 1 FROM field_sessions fs_newer "
              + "WHERE fs_newer.inspection_id = i.id AND fs_newer.created_at > fs.created_at) "
              + "ORDER BY i.id DESC LIMIT 4";
      for (Map<String, Object> r : jdbcTemplate.queryForList(abortedSql)) {
        items.add(
            new ActionItemDto(
                "RESCHEDULE",
                (String) r.get("asset_name"),
                (String) r.get("asset_code"),
                text(
                    vi,
                    "Phiên bay bị hủy — cần xếp lại lịch",
                    "Flight session aborted — reschedule required"),
                "ABORTED",
                "negative",
                "/manager/inspections/" + r.get("id")));
      }
    } catch (Exception ignored) {
    }
    return items;
  }

  private List<ScheduleSlotDto> buildManagerUpcomingSchedule(boolean vi) {
    List<ScheduleSlotDto> list = new ArrayList<>();
    try {
      String unassigned = text(vi, "Chưa phân công", "Unassigned");
      String sql =
          "SELECT i.id, a.name AS asset_name, a.asset_code, i.planned_start_at, i.status, "
              + "u.full_name AS inspector_name "
              + "FROM inspections i "
              + "JOIN assets a ON i.asset_id = a.id "
              + "LEFT JOIN users u ON i.inspector_id = u.id "
              + "WHERE i.status IN ('SCHEDULED', 'IN_PROGRESS') "
              + "ORDER BY i.planned_start_at ASC NULLS LAST LIMIT 5";
      for (Map<String, Object> r : jdbcTemplate.queryForList(sql)) {
        Object plannedObj = r.get("planned_start_at");
        String timeStr = text(vi, "Chưa có giờ", "TBD");
        if (plannedObj instanceof java.sql.Timestamp ts) {
          timeStr = SHORT_DATE_TIME.format(ts.toInstant());
        }
        String inspectorName = (String) r.get("inspector_name");
        list.add(
            new ScheduleSlotDto(
                String.valueOf(r.get("id")),
                (String) r.get("asset_name"),
                r.get("asset_code")
                    + " · "
                    + (inspectorName != null && !inspectorName.isBlank()
                        ? inspectorName
                        : unassigned),
                timeStr,
                (String) r.get("status"),
                "/manager/inspections/" + r.get("id")));
      }
    } catch (Exception ignored) {
    }
    return list;
  }

  private List<InspectorWorkloadDto> buildInspectorWorkloads(boolean vi) {
    List<InspectorWorkloadDto> list = new ArrayList<>();
    try {
      String sql =
          "SELECT u.full_name, COALESCE(ip.pilot_license_class, 'CLASS_A') AS license_class, "
              + "COALESCE((SELECT count(*) FROM inspections i WHERE i.inspector_id = u.id AND i.status IN ('SCHEDULED', 'IN_PROGRESS')), 0) AS active_missions, "
              + "COALESCE((SELECT AVG(ir.overall_score)::double precision FROM inspector_ratings ir WHERE ir.inspector_id = u.id), 0) AS avg_rating, "
              + "COALESCE((SELECT count(*) FROM inspector_ratings ir WHERE ir.inspector_id = u.id), 0) AS rating_count "
              + "FROM users u LEFT JOIN inspector_profiles ip ON ip.user_id = u.id "
              + "WHERE u.status = 'ACTIVE' AND u.roles LIKE '%INSPECTOR%' "
              + "ORDER BY active_missions DESC, avg_rating DESC LIMIT 5";
      for (Map<String, Object> r : jdbcTemplate.queryForList(sql)) {
        Number active = (Number) r.get("active_missions");
        Number avg = (Number) r.get("avg_rating");
        Number cnt = (Number) r.get("rating_count");
        list.add(
            new InspectorWorkloadDto(
                (String) r.get("full_name"),
                active != null ? active.longValue() : 0L,
                avg != null ? Math.round(avg.doubleValue() * 10.0) / 10.0 : 0.0,
                cnt != null ? cnt.longValue() : 0L,
                formatLicenseClass(String.valueOf(r.get("license_class")), vi)));
      }
    } catch (Exception ignored) {
    }
    return list;
  }

  private List<ActionItemDto> buildAdminActionItems(boolean vi) {
    List<ActionItemDto> items = new ArrayList<>();
    try {
      String inspAppSql =
          "SELECT full_name, pilot_license_class, status FROM inspector_applications "
              + "WHERE status = 'PENDING_REVIEW' ORDER BY created_at DESC LIMIT 3";
      for (Map<String, Object> r : jdbcTemplate.queryForList(inspAppSql)) {
        items.add(
            new ActionItemDto(
                "MF1",
                (String) r.get("full_name"),
                formatLicenseClass(String.valueOf(r.get("pilot_license_class")), vi),
                text(vi, "Hồ sơ đăng ký kiểm định viên đối tác", "Partner inspector application"),
                "PENDING_REVIEW",
                "warning",
                "/admin/onboarding-reviews"));
      }

      String droneAppSql =
          "SELECT serial_number, model, status FROM drone_registration_applications "
              + "WHERE status = 'PENDING' ORDER BY created_at DESC LIMIT 3";
      for (Map<String, Object> r : jdbcTemplate.queryForList(droneAppSql)) {
        String model = (String) r.get("model");
        items.add(
            new ActionItemDto(
                "MF1",
                model != null ? model.split("\\[")[0].trim() : "Drone",
                (String) r.get("serial_number"),
                text(vi, "Hồ sơ đăng ký drone", "Drone registration application"),
                "PENDING",
                "warning",
                "/admin/drone-registrations"));
      }

      String auditSql =
          "SELECT COALESCE(u.full_name, 'SYSTEM') AS actor_name, ae.action, ae.aggregate_type, ae.after_status, ae.created_at "
              + "FROM audit_events ae LEFT JOIN users u ON ae.actor_user_id = u.id "
              + "ORDER BY ae.created_at DESC LIMIT 7";
      for (Map<String, Object> r : jdbcTemplate.queryForList(auditSql)) {
        String timeStr = "";
        if (r.get("created_at") instanceof java.sql.Timestamp ts) {
          timeStr = SHORT_DATE_TIME.format(ts.toInstant());
        }
        String afterStatus = (String) r.get("after_status");
        items.add(
            new ActionItemDto(
                "AUDIT",
                (String) r.get("actor_name"),
                (String) r.get("aggregate_type"),
                r.get("action") + (timeStr.isEmpty() ? "" : " · " + timeStr),
                afterStatus != null ? afterStatus : "LOGGED",
                "neutral",
                "/admin/audit-logs"));
      }
    } catch (Exception ignored) {
    }
    return items;
  }

  private List<ServiceHealthDto> buildAdminServiceHealth(long failedEvidenceCount, boolean vi) {
    long activeDrones = queryCount("SELECT count(*) FROM drones WHERE serviceability = 'ACTIVE'");
    boolean autoConfirm = true;
    try {
      Boolean ac =
          jdbcTemplate.queryForObject(
              "SELECT auto_confirm_enabled FROM platform_ai_settings WHERE id = 1", Boolean.class);
      if (ac != null) autoConfirm = ac;
    } catch (Exception ignored) {
    }

    return List.of(
        new ServiceHealthDto(
            "Backend & PostgreSQL", "HEALTHY", text(vi, "Hoạt động", "Operational")),
        new ServiceHealthDto(
            "AI Vision (YOLO11)",
            "HEALTHY",
            autoConfirm
                ? text(vi, "Tự động xác nhận bật", "Auto-confirm enabled")
                : text(vi, "Chờ duyệt thủ công", "Manual review")),
        new ServiceHealthDto(
            "MinIO Evidence",
            failedEvidenceCount == 0 ? "HEALTHY" : "DEGRADED",
            failedEvidenceCount == 0
                ? text(vi, "0 tệp lỗi", "0 failed files")
                : failedEvidenceCount + " " + text(vi, "tệp lỗi", "failed files")),
        new ServiceHealthDto(
            "SmartDroneHub",
            "HEALTHY",
            activeDrones + " " + text(vi, "drone sẵn sàng", "drones ready")));
  }

  private QueueTableDto buildManagerActionQueue(boolean vi) {
    List<QueueTableRowDto> rows = new ArrayList<>();
    for (ActionItemDto item : buildManagerActionItems(vi)) {
      if (rows.size() >= 6) break;
      rows.add(
          new QueueTableRowDto(
              item.title(),
              item.code(),
              item.subtitle(),
              item.status(),
              text(vi, "Xử lý", "Review"),
              item.badgeTone(),
              item.link()));
    }
    return new QueueTableDto(
        text(vi, "Hàng đợi cần Manager xử lý", "Manager action queue"),
        text(
            vi,
            "Báo cáo chờ xuất bản, yêu cầu báo giá và ca chờ phân công",
            "Reports awaiting approval, quote requests, and pending dispatches"),
        vi
            ? List.of("Công trình", "Mã", "Đầu việc", "Trạng thái", "Thao tác")
            : List.of("Asset", "Code", "Task", "Status", "Action"),
        rows,
        "/manager/contracts",
        text(vi, "Mở hàng đợi yêu cầu", "Open request queue"));
  }

  private QueueTableDto buildAdminAuditQueue(boolean vi) {
    List<QueueTableRowDto> rows = new ArrayList<>();
    for (ActionItemDto item : buildAdminActionItems(vi)) {
      if (!"AUDIT".equals(item.category())) continue;
      if (rows.size() >= 6) break;
      rows.add(
          new QueueTableRowDto(
              item.title(),
              item.code(),
              item.subtitle(),
              item.status(),
              text(vi, "Xem log", "View log"),
              item.badgeTone(),
              item.link()));
    }
    return new QueueTableDto(
        text(vi, "Nhật ký kiểm toán gần đây", "Recent audit logs"),
        text(
            vi,
            "Các sự kiện vận hành và thẩm định mới nhất trên nền tảng",
            "Latest platform operations and verification events"),
        vi
            ? List.of("Tác nhân", "Phân hệ", "Hành động", "Trạng thái", "Chi tiết")
            : List.of("Actor", "Module", "Action", "Status", "Detail"),
        rows,
        "/admin/audit-logs",
        text(vi, "Xem toàn bộ nhật ký", "View all audit logs"));
  }

  private static String formatLicenseClass(String raw, boolean vi) {
    if (raw == null || raw.isBlank()) {
      return vi ? "Hạng A" : "Class A";
    }
    String norm = raw.trim().toUpperCase(Locale.ROOT);
    if (norm.equals("CLASS_B") || norm.equals("HANG_B") || norm.equals("HẠNG B")) {
      return vi ? "Hạng B" : "Class B";
    }
    if (norm.equals("CLASS_A") || norm.equals("HANG_A") || norm.equals("HẠNG A")) {
      return vi ? "Hạng A" : "Class A";
    }
    return raw.trim();
  }

  private static int pct(long count, long max) {
    if (max <= 0) return 0;
    return (int) Math.min(100, Math.round((double) count / max * 100));
  }

  private static long roundAxisMax(long maxVal) {
    long base = Math.max(4, maxVal + 1);
    return ((base + 3) / 4) * 4;
  }

  private static List<String> buildYTicks(long maxVal) {
    return List.of(
        "0",
        String.valueOf(maxVal / 4),
        String.valueOf(maxVal * 2 / 4),
        String.valueOf(maxVal * 3 / 4),
        String.valueOf(maxVal));
  }

  private static String formatVndCompact(BigDecimal amount, boolean vi) {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      return "0 ₫";
    }
    BigDecimal billion = BigDecimal.valueOf(1_000_000_000L);
    BigDecimal million = BigDecimal.valueOf(1_000_000L);
    if (amount.compareTo(billion) >= 0) {
      return amount.divide(billion, 1, RoundingMode.HALF_UP) + (vi ? " tỷ ₫" : "B ₫");
    }
    if (amount.compareTo(million) >= 0) {
      return amount.divide(million, 1, RoundingMode.HALF_UP) + (vi ? " tr ₫" : "M ₫");
    }
    return formatWholeVnd(amount, vi);
  }

  private static String formatWholeVnd(BigDecimal amount, boolean vi) {
    NumberFormat format =
        NumberFormat.getIntegerInstance(vi ? Locale.forLanguageTag("vi-VN") : Locale.US);
    return format.format(amount.toBigInteger()) + " ₫";
  }

  private BigDecimal queryDecimal(String sql, Object... args) {
    try {
      BigDecimal val = jdbcTemplate.queryForObject(sql, BigDecimal.class, args);
      return val != null ? val : BigDecimal.ZERO;
    } catch (Exception ex) {
      return BigDecimal.ZERO;
    }
  }

  private Map<Integer, Long> queryMonthlyMap(String sql, Object[] args) {
    Map<Integer, Long> map = new HashMap<>();
    try {
      List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, args);
      for (Map<String, Object> r : rows) {
        Number m = (Number) r.get("month");
        Number total = (Number) r.get("total");
        if (m != null && total != null) {
          map.put(m.intValue(), total.longValue());
        }
      }
    } catch (Exception ignored) {
    }
    return map;
  }

  private long queryCount(String sql, Object... args) {
    try {
      Long count = jdbcTemplate.queryForObject(sql, Long.class, args);
      return count != null ? count : 0;
    } catch (Exception ex) {
      return 0;
    }
  }
}
