package com.i9core.managemoney.service;

import com.i9core.managemoney.model.BankAccount;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.model.WithdrawalStatus;
import com.i9core.managemoney.repository.WithdrawalRequestRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class WithdrawalService {

    private static final List<WithdrawalStatus> NOT_COUNTED = List.of(WithdrawalStatus.REJECTED, WithdrawalStatus.REVERSED);

    private final WithdrawalRequestRepository withdrawalRepository;
    private final BankAccountService bankAccountService;
    private final WalletService walletService;
    private final WalletCreditService walletCreditService;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final BigDecimal dailyLimit;
    private final BigDecimal minAmount;

    public WithdrawalService(WithdrawalRequestRepository withdrawalRepository, BankAccountService bankAccountService,
                             WalletService walletService, WalletCreditService walletCreditService,
                             AuditService auditService, NotificationService notificationService,
                             @Value("${managemoney.withdrawal.daily-limit}") BigDecimal dailyLimit,
                             @Value("${managemoney.withdrawal.min-amount}") BigDecimal minAmount) {
        this.withdrawalRepository = withdrawalRepository;
        this.bankAccountService = bankAccountService;
        this.walletService = walletService;
        this.walletCreditService = walletCreditService;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.dailyLimit = dailyLimit;
        this.minAmount = minAmount;
    }

    public BigDecimal getDailyLimit() {
        return dailyLimit;
    }

    public BigDecimal getMinAmount() {
        return minAmount;
    }

    public BigDecimal usedToday(User user) {
        return withdrawalRepository.sumRequestedSince(user, LocalDate.now().atStartOfDay(), NOT_COUNTED);
    }

    public BigDecimal remainingToday(User user) {
        return dailyLimit.subtract(usedToday(user)).max(BigDecimal.ZERO);
    }

    public BigDecimal validate(User user, Long bankAccountId, BigDecimal amount) {
        if (bankAccountId == null) {
            throw new BusinessException("Please choose a bank account.");
        }
        bankAccountService.getOwned(user, bankAccountId);
        if (amount == null) {
            throw new BusinessException("Please enter an amount.");
        }
        BigDecimal value = amount.setScale(2, RoundingMode.HALF_UP);
        if (value.compareTo(minAmount) < 0) {
            throw new BusinessException("Minimum withdrawal is RM " + minAmount + ".");
        }
        Wallet wallet = walletService.getWallet(user);
        if (wallet.getBalance().compareTo(value) < 0) {
            throw new BusinessException("Insufficient balance. Available: RM " + wallet.getBalance());
        }
        if (value.compareTo(remainingToday(user)) > 0) {
            auditService.warn(user.getUsername(), "DAILY_LIMIT_EXCEEDED", AuditService.WITHDRAWAL,
                    "Requested RM " + value + ", remaining limit RM " + remainingToday(user));
            throw new BusinessException("Daily withdrawal limit exceeded. Remaining today: RM " + remainingToday(user));
        }
        return value;
    }

    @Transactional
    public WithdrawalRequest submit(User user, Long bankAccountId, BigDecimal amount) {
        BigDecimal value = validate(user, bankAccountId, amount);
        BankAccount account = bankAccountService.getOwned(user, bankAccountId);
        WithdrawalRequest w = new WithdrawalRequest();
        w.setRefNo(RefGenerator.next("WDR"));
        w.setUser(user);
        w.setBankAccount(account);
        w.setAmount(value);
        w.setStatus(WithdrawalStatus.PENDING);
        w.setRequestedAt(LocalDateTime.now());
        w.setRetryCount(0);
        withdrawalRepository.save(w);
        walletCreditService.debit(user, value, "WITHDRAWAL",
                "Withdrawal to " + account.getBankName() + " " + BankAccountService.mask(account.getAccountNo()),
                w.getRefNo(), user.getUsername());
        auditService.info(user.getUsername(), "WITHDRAWAL_REQUESTED", AuditService.WITHDRAWAL,
                w.getRefNo() + " RM " + value + " (OTP verified)");
        notificationService.notify(user, "Withdrawal submitted",
                "Request " + w.getRefNo() + " for RM " + value + " is pending verification.");
        notificationService.notifyRole(Role.OFFICER, "New withdrawal request", w.getRefNo() + " RM " + value + " needs review.");
        return w;
    }

    public void recordOtpFailure(User user, int attempts) {
        auditService.warn(user.getUsername(), "WITHDRAWAL_OTP_FAILED", AuditService.WITHDRAWAL,
                "Invalid withdrawal OTP (attempt " + attempts + ")");
        if (attempts >= 3) {
            auditService.critical(user.getUsername(), "UNAUTHORIZED_WITHDRAWAL_SUSPECTED", AuditService.WITHDRAWAL,
                    "Withdrawal cancelled after 3 wrong OTP attempts");
            notificationService.notify(user, "Withdrawal cancelled",
                    "A withdrawal was cancelled after 3 wrong OTP attempts. If this was not you, change your password.");
        }
    }

    public List<WithdrawalRequest> myWithdrawals(User user) {
        return withdrawalRepository.findByUserOrderByRequestedAtDesc(user);
    }

    public WithdrawalRequest getForUser(User user, Long id) {
        WithdrawalRequest w = get(id);
        if (!w.getUser().getId().equals(user.getId())) {
            throw new BusinessException("Withdrawal not found.");
        }
        return w;
    }

    public WithdrawalRequest get(Long id) {
        return withdrawalRepository.findById(id).orElseThrow(() -> new BusinessException("Withdrawal not found."));
    }
}
