package com.i9core.managemoney.service;

import com.i9core.managemoney.model.BankAccount;
import com.i9core.managemoney.model.TopUpRequest;
import com.i9core.managemoney.model.TopUpStatus;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WalletTransaction;
import com.i9core.managemoney.repository.TopUpRequestRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * M7 UC017 Credit eMoney Wallet (activity diagram: Customer / System / Bank Gateway).
 * Customer enters amount and selects a bank account -> input valid? -> initiate bank transaction
 * -> Bank Gateway processes the transfer
 *    success: credit wallet, status SUCCESSFUL, success notification, customer sees new balance
 *    failure: status FAILED, notify customer -> retry allowed?
 *             yes: scheduled retry (MonitoringScheduler), no: PERMANENTLY_FAILED.
 */
@Service
public class TopUpService {

    public static final String CATEGORY = "TOP_UP";

    /** Statuses that do not count towards the daily top-up limit. */
    private static final List<TopUpStatus> NOT_COUNTED = List.of(TopUpStatus.CANCELLED, TopUpStatus.PERMANENTLY_FAILED);

    private final TopUpRequestRepository topUpRepository;
    private final BankAccountService bankAccountService;
    private final BankGatewaySimulator bankGateway;
    private final WalletCreditService walletCreditService;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final BigDecimal minAmount;
    private final BigDecimal dailyLimit;
    private final int maxRetries;

    public TopUpService(TopUpRequestRepository topUpRepository, BankAccountService bankAccountService,
                        BankGatewaySimulator bankGateway, WalletCreditService walletCreditService,
                        AuditService auditService, NotificationService notificationService,
                        @Value("${managemoney.topup.min-amount:10}") BigDecimal minAmount,
                        @Value("${managemoney.topup.daily-limit:3000}") BigDecimal dailyLimit,
                        @Value("${managemoney.topup.max-retries:3}") int maxRetries) {
        this.topUpRepository = topUpRepository;
        this.bankAccountService = bankAccountService;
        this.bankGateway = bankGateway;
        this.walletCreditService = walletCreditService;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.minAmount = minAmount;
        this.dailyLimit = dailyLimit;
        this.maxRetries = maxRetries;
    }

    public BigDecimal getMinAmount() {
        return minAmount;
    }

    public BigDecimal getDailyLimit() {
        return dailyLimit;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public BigDecimal remainingToday(User user) {
        BigDecimal used = topUpRepository.sumRequestedSince(user, LocalDate.now().atStartOfDay(), NOT_COUNTED);
        return dailyLimit.subtract(used == null ? BigDecimal.ZERO : used).max(BigDecimal.ZERO);
    }

    // ---------------------------------------------------------------- "Input valid?"

    public BigDecimal validate(User user, Long bankAccountId, BigDecimal amount) {
        if (bankAccountId == null) {
            throw new BusinessException("Please choose the bank account to top up from.");
        }
        bankAccountService.getOwned(user, bankAccountId);
        if (amount == null) {
            throw new BusinessException("Please enter an amount.");
        }
        BigDecimal value = amount.setScale(2, RoundingMode.HALF_UP);
        if (value.compareTo(minAmount) < 0) {
            throw new BusinessException("Minimum top-up is RM " + minAmount + ".");
        }
        BigDecimal remaining = remainingToday(user);
        if (value.compareTo(remaining) > 0) {
            auditService.warn(user.getUsername(), "TOPUP_LIMIT_EXCEEDED", AuditService.WALLET,
                    "Requested RM " + value + ", remaining top-up limit today RM " + remaining);
            throw new BusinessException("Daily top-up limit exceeded. Remaining today: RM " + remaining);
        }
        return value;
    }

    // ---------------------------------------------------------------- "Initiate bank transaction"

    /** Called after the customer confirmed the request with an OTP. */
    @Transactional
    public TopUpRequest submit(User user, Long bankAccountId, BigDecimal amount) {
        BigDecimal value = validate(user, bankAccountId, amount);
        BankAccount account = bankAccountService.getOwned(user, bankAccountId);
        LocalDateTime now = LocalDateTime.now();
        TopUpRequest t = new TopUpRequest();
        t.setRefNo(RefGenerator.next("TOP"));
        t.setUser(user);
        t.setBankAccount(account);
        t.setAmount(value);
        t.setStatus(TopUpStatus.PENDING);
        t.setRetryCount(0);
        t.setRequestedAt(now);
        t.setUpdatedAt(now);
        topUpRepository.save(t);
        auditService.info(user.getUsername(), "TOPUP_REQUESTED", AuditService.WALLET,
                t.getRefNo() + " RM " + value + " from " + account.getBankName() + " "
                        + BankAccountService.mask(account.getAccountNo()) + " (OTP verified)");
        process(t, user.getUsername());
        return t;
    }

    /** Bank Gateway swimlane: process fund transfer and branch on "Transfer successful?". */
    private void process(TopUpRequest t, String actor) {
        BankGatewaySimulator.DebitResult result = bankGateway.debitCustomer(t);
        LocalDateTime now = LocalDateTime.now();
        t.setUpdatedAt(now);
        if (result.success()) {
            BankAccount acc = t.getBankAccount();
            // credit() also sends the "eMoney credited" success notification
            WalletTransaction tx = walletCreditService.credit(t.getUser(), t.getAmount(), CATEGORY,
                    "Top-up from " + acc.getBankName() + " " + BankAccountService.mask(acc.getAccountNo()),
                    t.getRefNo(), actor);
            t.setWalletTxnRef(tx.getRefNo());
            t.setStatus(TopUpStatus.SUCCESSFUL);
            t.setFailureReason(null);
            t.setCompletedAt(now);
            auditService.info(actor, "TOPUP_SUCCESSFUL", AuditService.WALLET,
                    t.getRefNo() + " RM " + t.getAmount() + " credited (" + tx.getRefNo() + ")");
            return;
        }
        t.setFailureReason(result.message());
        auditService.warn(actor, "TOPUP_FAILED", AuditService.WALLET, t.getRefNo() + ": " + result.message());
        if (!result.retryable() || t.getRetryCount() >= maxRetries) {
            t.setStatus(TopUpStatus.PERMANENTLY_FAILED);
            t.setCompletedAt(now);
            String why = result.retryable() ? "after " + t.getRetryCount() + " retries" : "(cannot be retried)";
            auditService.warn(actor, "TOPUP_PERMANENTLY_FAILED", AuditService.WALLET,
                    t.getRefNo() + " marked permanently failed " + why + ": " + result.message());
            notificationService.notify(t.getUser(), "Wallet top-up failed",
                    t.getRefNo() + " (RM " + t.getAmount() + ") could not be completed: " + result.message()
                            + ". Nothing was added to or taken from your eMoney wallet.");
        } else {
            t.setStatus(TopUpStatus.FAILED);
            int left = maxRetries - t.getRetryCount();
            notificationService.notify(t.getUser(), "Wallet top-up delayed",
                    t.getRefNo() + " (RM " + t.getAmount() + ") failed: " + result.message()
                            + ". We will retry automatically (" + left + " attempt(s) left).");
        }
    }

    // ---------------------------------------------------------------- "Schedule retry" / "Retry credit transaction"

    /** FAILED top-ups that still have retries left (used by the scheduler). */
    public List<Long> dueForAutoRetry() {
        return topUpRepository.findByStatusOrderByRequestedAtAsc(TopUpStatus.FAILED).stream()
                .filter(t -> t.getRetryCount() < maxRetries)
                .map(TopUpRequest::getId)
                .toList();
    }

    @Transactional
    public String retry(Long id, String actor) {
        TopUpRequest t = get(id);
        if (t.getStatus() != TopUpStatus.FAILED) {
            throw new BusinessException(t.getRefNo() + " is " + t.getStatus() + " and cannot be retried.");
        }
        if (t.getRetryCount() >= maxRetries) {
            throw new BusinessException("Retry limit reached for " + t.getRefNo() + ".");
        }
        t.setRetryCount(t.getRetryCount() + 1);
        auditService.info(actor, "TOPUP_RETRY", AuditService.WALLET,
                t.getRefNo() + " retry " + t.getRetryCount() + " of " + maxRetries);
        process(t, actor);
        return switch (t.getStatus()) {
            case SUCCESSFUL -> "Retry successful. RM " + t.getAmount() + " was added to the wallet.";
            case PERMANENTLY_FAILED -> "Retry failed: " + t.getFailureReason() + ". " + t.getRefNo() + " is now permanently failed.";
            default -> "Retry failed: " + t.getFailureReason() + ". Attempts left: " + (maxRetries - t.getRetryCount());
        };
    }

    @Transactional
    public String retryByCustomer(User user, Long id) {
        getForUser(user, id);
        return retry(id, user.getUsername());
    }

    @Transactional
    public void cancel(User user, Long id) {
        TopUpRequest t = getForUser(user, id);
        if (t.getStatus() != TopUpStatus.FAILED) {
            throw new BusinessException("Only a failed top-up that is waiting for retry can be cancelled.");
        }
        LocalDateTime now = LocalDateTime.now();
        t.setStatus(TopUpStatus.CANCELLED);
        t.setCompletedAt(now);
        t.setUpdatedAt(now);
        auditService.info(user.getUsername(), "TOPUP_CANCELLED", AuditService.WALLET, t.getRefNo() + " cancelled by customer");
    }

    // ---------------------------------------------------------------- queries and reporting

    public List<TopUpRequest> myTopUps(User user) {
        return topUpRepository.findByUserOrderByRequestedAtDesc(user);
    }

    public TopUpRequest get(Long id) {
        return topUpRepository.findById(id).orElseThrow(() -> new BusinessException("Top-up not found."));
    }

    public TopUpRequest getForUser(User user, Long id) {
        TopUpRequest t = get(id);
        if (!t.getUser().getId().equals(user.getId())) {
            throw new BusinessException("Top-up not found.");
        }
        return t;
    }

    public long countFailedWaiting() {
        return topUpRepository.countByStatus(TopUpStatus.FAILED);
    }

    /** History / report search. Dates default to the last 30 days. */
    public List<TopUpRequest> search(User user, TopUpStatus status, LocalDate from, LocalDate to) {
        Range r = Range.of(from, to);
        return topUpRepository.search(user, status, r.from().atStartOfDay(), r.to().plusDays(1).atStartOfDay());
    }

    public static TopUpStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return TopUpStatus.valueOf(status);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public Summary summarize(List<TopUpRequest> list) {
        long ok = 0;
        long failed = 0;
        long permanent = 0;
        BigDecimal credited = BigDecimal.ZERO;
        for (TopUpRequest t : list) {
            switch (t.getStatus()) {
                case SUCCESSFUL -> {
                    ok++;
                    credited = credited.add(t.getAmount());
                }
                case FAILED -> failed++;
                case PERMANENTLY_FAILED -> permanent++;
                default -> {
                }
            }
        }
        long finished = ok + permanent;
        int rate = finished == 0 ? 0 : (int) Math.round(ok * 100.0 / finished);
        return new Summary(list.size(), ok, failed, permanent, credited, rate);
    }

    /** successRate = successful / (successful + permanently failed), in percent. */
    public record Summary(long count, long successful, long failed, long permanentlyFailed, BigDecimal totalCredited,
                          int successRate) {
    }

    public record Range(LocalDate from, LocalDate to) {
        public static Range of(LocalDate from, LocalDate to) {
            LocalDate t = to == null ? LocalDate.now() : to;
            LocalDate f = from == null ? t.minusDays(30) : from;
            return f.isAfter(t) ? new Range(t, f) : new Range(f, t);
        }
    }
}
