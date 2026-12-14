package com.i9core.managemoney.service;

import com.i9core.managemoney.model.AuditLog;
import com.i9core.managemoney.model.DeliveryChannel;
import com.i9core.managemoney.model.DeliveryStatus;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.repository.AuditLogRepository;
import com.i9core.managemoney.repository.EscalationCaseRepository;
import com.i9core.managemoney.repository.NotificationDeliveryRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M8 reporting: security and payout-failure figures for a date range (BNM RMiT style compliance report).
 * Everything is counted from the audit trail, so the report always matches the logs.
 */
@Service
public class ComplianceReportService {

    /** Columns of the daily table: audit action -> column title. */
    public static final Map<String, String> DAILY_COLUMNS = new LinkedHashMap<>();

    static {
        DAILY_COLUMNS.put("MFA_VERIFIED", "Sign-ins");
        DAILY_COLUMNS.put("LOGIN_FAILED", "Wrong password");
        DAILY_COLUMNS.put("MFA_FAILED", "Wrong OTP");
        DAILY_COLUMNS.put("BYPASS_ATTEMPT", "Bypass attempts");
        DAILY_COLUMNS.put("PAYOUT_FAILED", "Payout failures");
        DAILY_COLUMNS.put("PAYOUT_RETRY", "Retries");
        DAILY_COLUMNS.put("CASE_ESCALATED", "Escalated");
        DAILY_COLUMNS.put("PAYOUT_REVERSED", "Reversed");
        DAILY_COLUMNS.put("DUPLICATE_PAYOUT_BLOCKED", "Duplicates blocked");
        DAILY_COLUMNS.put("TOPUP_FAILED", "Top-up failures");
    }

    private static final int MAX_DAYS = 92;

    private final AuditLogRepository auditLogRepository;
    private final NotificationDeliveryRepository deliveryRepository;
    private final EscalationCaseRepository caseRepository;
    private final AuditService auditService;

    public ComplianceReportService(AuditLogRepository auditLogRepository, NotificationDeliveryRepository deliveryRepository,
                                   EscalationCaseRepository caseRepository, AuditService auditService) {
        this.auditLogRepository = auditLogRepository;
        this.deliveryRepository = deliveryRepository;
        this.caseRepository = caseRepository;
        this.auditService = auditService;
    }

    public Report build(LocalDate fromDate, LocalDate toDate) {
        LocalDate to = toDate == null ? LocalDate.now() : toDate;
        LocalDate from = fromDate == null ? to.minusDays(6) : fromDate;
        if (from.isAfter(to)) {
            LocalDate t = from;
            from = to;
            to = t;
        }
        if (ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            from = to.minusDays(MAX_DAYS - 1);
        }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();

        Map<String, Long> totals = new LinkedHashMap<>();
        for (String action : List.of("MFA_VERIFIED", "LOGIN_FAILED", "MFA_FAILED", "ACCOUNT_LOCKED", "MFA_LOCKED",
                "BYPASS_ATTEMPT", "ACCOUNT_PROTECTION_APPLIED", "PAYOUT_FAILED", "PAYOUT_RETRY", "CASE_ESCALATED",
                "CASE_RESOLVED", "PAYOUT_REVERSED", "POTENTIAL_DUPLICATE_HELD", "DUPLICATE_PAYOUT_BLOCKED",
                "NOTIFICATION_DELIVERY_FAILED", "DATA_CHANGED", "TOPUP_REQUESTED", "TOPUP_SUCCESSFUL", "TOPUP_FAILED",
                "TOPUP_RETRY", "TOPUP_PERMANENTLY_FAILED", "PASSWORD_CHANGED", "NEW_DEVICE_LOGIN")) {
            totals.put(action, auditLogRepository.countByActionAndTimestampBetween(action, start, end));
        }

        // daily breakdown
        Map<LocalDate, Map<String, Long>> byDay = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            Map<String, Long> row = new LinkedHashMap<>();
            DAILY_COLUMNS.keySet().forEach(k -> row.put(k, 0L));
            byDay.put(d, row);
        }
        for (AuditLog l : auditLogRepository.findByActionInAndTimestampBetweenOrderByTimestampAsc(DAILY_COLUMNS.keySet(), start, end)) {
            Map<String, Long> row = byDay.get(l.getTimestamp().toLocalDate());
            if (row != null) {
                row.merge(l.getAction(), 1L, Long::sum);
            }
        }
        List<DayRow> days = new ArrayList<>();
        byDay.forEach((d, row) -> days.add(new DayRow(d, row)));

        // notification delivery (UC020)
        Map<String, long[]> delivery = new LinkedHashMap<>();
        for (DeliveryChannel ch : DeliveryChannel.values()) {
            delivery.put(ch.name(), new long[]{
                    deliveryRepository.countByChannelAndStatusAndLastAttemptAtBetween(ch, DeliveryStatus.SENT, start, end),
                    deliveryRepository.countByChannelAndStatusAndLastAttemptAtBetween(ch, DeliveryStatus.FAILED, start, end),
                    deliveryRepository.countByChannelAndStatusAndLastAttemptAtBetween(ch, DeliveryStatus.GAVE_UP, start, end)});
        }

        List<AuditLog> critical = auditService.search(
                new AuditService.Filter("", Severity.CRITICAL, "", from, to, false), 20);

        long sec = totals.get("LOGIN_FAILED") + totals.get("MFA_FAILED") + totals.get("BYPASS_ATTEMPT");
        return new Report(from, to, LocalDateTime.now(), totals, days, delivery, critical,
                caseRepository.countByEscalatedAtBetween(start, end), auditService.pendingReviewCount(), sec);
    }

    public record DayRow(LocalDate date, Map<String, Long> counts) {
        public long total() {
            return counts.values().stream().mapToLong(Long::longValue).sum();
        }
    }

    public record Report(LocalDate from, LocalDate to, LocalDateTime generatedAt, Map<String, Long> totals,
                         List<DayRow> days, Map<String, long[]> delivery, List<AuditLog> critical,
                         long escalations, long pendingReview, long securityIncidents) {
    }
}
