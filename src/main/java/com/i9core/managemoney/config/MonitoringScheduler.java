package com.i9core.managemoney.config;

import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.FailureHandlingService;
import com.i9core.managemoney.service.NotificationService;
import com.i9core.managemoney.service.TopUpService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

/**
 * M8 "Scheduler" swimlane of UC019, and the "Retry notification delivery" step of UC020.
 * Runs in the background. Officers can also trigger a run from the Failed Payouts page.
 */
@Configuration
@EnableScheduling
public class MonitoringScheduler {

    private static final Logger log = LoggerFactory.getLogger(MonitoringScheduler.class);

    private final FailureHandlingService failureHandlingService;
    private final NotificationService notificationService;
    private final TopUpService topUpService;
    private final boolean enabled;

    public MonitoringScheduler(FailureHandlingService failureHandlingService, NotificationService notificationService,
                               TopUpService topUpService,
                               @Value("${managemoney.scheduler.enabled:true}") boolean enabled) {
        this.failureHandlingService = failureHandlingService;
        this.notificationService = notificationService;
        this.topUpService = topUpService;
        this.enabled = enabled;
    }

    @Scheduled(initialDelayString = "${managemoney.scheduler.initial-delay-ms:60000}",
            fixedDelayString = "${managemoney.scheduler.retry-interval-ms:120000}")
    public void scheduledRun() {
        if (enabled) {
            Result r = runNow();
            if (r.payoutsRetried() > 0 || r.topUpsRetried() > 0 || r.deliveriesRetried() > 0) {
                log.info("Scheduler: retried {} payout(s), {} top-up(s), {} notification delivery(ies)",
                        r.payoutsRetried(), r.topUpsRetried(), r.deliveriesRetried());
            }
        }
    }

    /** One pass: retry failed payouts and failed wallet top-ups (UC017) that still have attempts left, then failed notification deliveries. */
    public Result runNow() {
        List<Long> due = failureHandlingService.dueForAutoRetry();
        int payouts = 0;
        for (Long id : due) {
            try {
                failureHandlingService.autoRetry(id);
                payouts++;
            } catch (BusinessException e) {
                log.debug("Skipped auto retry {}: {}", id, e.getMessage());
            }
        }
        int topUps = 0;
        for (Long id : topUpService.dueForAutoRetry()) {
            try {
                topUpService.retry(id, "SCHEDULER");
                topUps++;
            } catch (BusinessException e) {
                log.debug("Skipped top-up retry {}: {}", id, e.getMessage());
            }
        }
        int deliveries = notificationService.retryFailedDeliveries();
        return new Result(payouts, topUps, deliveries);
    }

    public record Result(int payoutsRetried, int topUpsRetried, int deliveriesRetried) {
    }
}
