package com.i9core.managemoney.service;

import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.AuditLog;
import com.i9core.managemoney.model.DeliveryChannel;
import com.i9core.managemoney.model.DeliveryStatus;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.repository.AuditLogRepository;
import com.i9core.managemoney.repository.NotificationDeliveryRepository;
import com.i9core.managemoney.repository.UserRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * M8 monitoring dashboard (reporting). Live counters plus daily charts.
 * Daily figures are counted from the audit trail, so they always match the Audit &amp; Change Log.
 */
@Service
public class MonitoringDashboardService {

    public static final int DEFAULT_DAYS = 14;
    private static final int MAX_DAYS = 60;

    private final AuditLogRepository auditLogRepository;
    private final NotificationDeliveryRepository deliveryRepository;
    private final UserRepository userRepository;
    private final FailureHandlingService failureHandlingService;
    private final DuplicatePayoutService duplicatePayoutService;
    private final TopUpService topUpService;
    private final AuditService auditService;

    public MonitoringDashboardService(AuditLogRepository auditLogRepository, NotificationDeliveryRepository deliveryRepository,
                                      UserRepository userRepository, FailureHandlingService failureHandlingService,
                                      DuplicatePayoutService duplicatePayoutService, TopUpService topUpService,
                                      AuditService auditService) {
        this.auditLogRepository = auditLogRepository;
        this.deliveryRepository = deliveryRepository;
        this.userRepository = userRepository;
        this.failureHandlingService = failureHandlingService;
        this.duplicatePayoutService = duplicatePayoutService;
        this.topUpService = topUpService;
        this.auditService = auditService;
    }

    public Dashboard build(int requestedDays) {
        int days = Math.max(1, Math.min(requestedDays, MAX_DAYS));
        LocalDate to = LocalDate.now();
        LocalDate from = to.minusDays(days - 1L);
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();

        Tiles tiles = new Tiles(
                failureHandlingService.failed().size(),
                failureHandlingService.activeCaseCount(),
                duplicatePayoutService.pending().size(),
                auditService.pendingReviewCount(),
                topUpService.countFailedWaiting(),
                userRepository.countByStatus(AccountStatus.LOCKED));

        List<Chart> charts = List.of(
                chart("Security events (M7)", from, to, start, end, List.of(
                        new Series("LOGIN_FAILED", "Wrong password", "#f79009"),
                        new Series("MFA_FAILED", "Wrong OTP", "#f04438"),
                        new Series("BYPASS_ATTEMPT", "Blocked page access", "#7a5af8"))),
                chart("Payout failures and recovery (UC019)", from, to, start, end, List.of(
                        new Series("PAYOUT_FAILED", "Failed", "#f04438"),
                        new Series("PAYOUT_RETRY", "Retried", "#2e90fa"),
                        new Series("CASE_ESCALATED", "Escalated", "#f79009"))),
                chart("Wallet top-ups (UC017)", from, to, start, end, List.of(
                        new Series("TOPUP_SUCCESSFUL", "Successful", "#12b76a"),
                        new Series("TOPUP_FAILED", "Failed attempt", "#f04438"))));

        // payout delivery rate = credited / (credited + failed attempts) in the period
        long credited = auditLogRepository.countByActionAndTimestampBetween("PAYOUT_CREDITED", start, end);
        long payoutFailed = auditLogRepository.countByActionAndTimestampBetween("PAYOUT_FAILED", start, end);
        Rate payoutRate = new Rate(credited, payoutFailed, percent(credited, credited + payoutFailed));

        TopUpService.Summary topUps = topUpService.summarize(topUpService.search(null, null, from, to));

        List<Delivery> delivery = new ArrayList<>();
        for (DeliveryChannel ch : DeliveryChannel.values()) {
            long sent = deliveryRepository.countByChannelAndStatusAndLastAttemptAtBetween(ch, DeliveryStatus.SENT, start, end);
            long retrying = deliveryRepository.countByChannelAndStatusAndLastAttemptAtBetween(ch, DeliveryStatus.FAILED, start, end);
            long gaveUp = deliveryRepository.countByChannelAndStatusAndLastAttemptAtBetween(ch, DeliveryStatus.GAVE_UP, start, end);
            delivery.add(new Delivery(ch.name().replace('_', '-'), sent, retrying, gaveUp, percent(sent, sent + retrying + gaveUp)));
        }

        List<AuditLog> critical = auditService.search(new AuditService.Filter("", Severity.CRITICAL, "", from, to, false), 10);
        return new Dashboard(days, from, to, LocalDateTime.now(), tiles, charts, payoutRate, topUps, delivery, critical);
    }

    private Chart chart(String title, LocalDate from, LocalDate to, LocalDateTime start, LocalDateTime end, List<Series> series) {
        Map<LocalDate, Map<String, Long>> byDay = new LinkedHashMap<>();
        for (LocalDate d = to; !d.isBefore(from); d = d.minusDays(1)) { // newest first
            Map<String, Long> row = new LinkedHashMap<>();
            series.forEach(s -> row.put(s.key(), 0L));
            byDay.put(d, row);
        }
        Set<String> actions = new HashSet<>();
        series.forEach(s -> actions.add(s.key()));
        for (AuditLog l : auditLogRepository.findByActionInAndTimestampBetweenOrderByTimestampAsc(actions, start, end)) {
            Map<String, Long> row = byDay.get(l.getTimestamp().toLocalDate());
            if (row != null) {
                row.merge(l.getAction(), 1L, Long::sum);
            }
        }
        List<DayRow> rows = new ArrayList<>();
        long max = 1;
        long total = 0;
        for (Map.Entry<LocalDate, Map<String, Long>> e : byDay.entrySet()) {
            long dayTotal = e.getValue().values().stream().mapToLong(Long::longValue).sum();
            max = Math.max(max, dayTotal);
            total += dayTotal;
            rows.add(new DayRow(e.getKey(), e.getValue(), dayTotal));
        }
        return new Chart(title, series, rows, max, total);
    }

    private static int percent(long part, long whole) {
        return whole == 0 ? 0 : (int) Math.round(part * 100.0 / whole);
    }

    public record Tiles(long failedPayouts, long activeCases, long heldDuplicates, long pendingReview,
                        long failedTopUps, long lockedUsers) {
    }

    public record Series(String key, String label, String color) {
    }

    public record DayRow(LocalDate date, Map<String, Long> counts, long total) {
        /** Width of one bar segment in percent of the chart's busiest day. */
        public double width(String key, long max) {
            return counts.getOrDefault(key, 0L) * 100.0 / max;
        }
    }

    public record Chart(String title, List<Series> series, List<DayRow> rows, long max, long total) {
    }

    public record Rate(long ok, long failed, int percent) {
    }

    public record Delivery(String channel, long sent, long retrying, long gaveUp, int rate) {
    }

    public record Dashboard(int days, LocalDate from, LocalDate to, LocalDateTime generatedAt, Tiles tiles,
                            List<Chart> charts, Rate payoutRate, TopUpService.Summary topUps,
                            List<Delivery> delivery, List<AuditLog> critical) {
    }
}
