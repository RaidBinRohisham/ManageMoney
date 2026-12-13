package com.i9core.managemoney.service;

import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.model.WithdrawalStatus;
import com.i9core.managemoney.repository.WithdrawalRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class FailureHandlingService {

    public static final int MAX_RETRIES = 3;

    private final WithdrawalRequestRepository withdrawalRepository;
    private final WithdrawalVerificationService verificationService;
    private final WalletCreditService walletCreditService;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public FailureHandlingService(WithdrawalRequestRepository withdrawalRepository, WithdrawalVerificationService verificationService,
                                  WalletCreditService walletCreditService, AuditService auditService,
                                  NotificationService notificationService) {
        this.withdrawalRepository = withdrawalRepository;
        this.verificationService = verificationService;
        this.walletCreditService = walletCreditService;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    public List<WithdrawalRequest> failed() {
        return withdrawalRepository.findByStatusInOrderByRequestedAtAsc(List.of(WithdrawalStatus.FAILED));
    }

    public List<WithdrawalRequest> reversed() {
        return withdrawalRepository.findByStatusInOrderByRequestedAtAsc(List.of(WithdrawalStatus.REVERSED));
    }

    @Transactional
    public String retry(Long id, User officer) {
        WithdrawalRequest w = verificationService.get(id);
        if (w.getStatus() != WithdrawalStatus.FAILED) {
            throw new BusinessException(w.getRefNo() + " is not in FAILED status.");
        }
        w.setRetryCount(w.getRetryCount() + 1);
        auditService.info(officer.getUsername(), "PAYOUT_RETRY", AuditService.MONITORING,
                w.getRefNo() + " retry " + w.getRetryCount() + " of " + MAX_RETRIES);
        BankGatewaySimulator.Result result = verificationService.send(w, officer.getUsername());
        if (result.success()) {
            return "Retry successful. " + w.getRefNo() + " has been credited.";
        }
        if (w.getRetryCount() >= MAX_RETRIES) {
            reverse(w, officer.getUsername(), "Maximum retries reached: " + result.message());
            return "Retry failed " + MAX_RETRIES + " times. " + w.getRefNo() + " was reversed and refunded to the wallet.";
        }
        return "Retry failed: " + result.message() + ". Attempts left: " + (MAX_RETRIES - w.getRetryCount());
    }

    @Transactional
    public void manualReverse(Long id, User officer) {
        WithdrawalRequest w = verificationService.get(id);
        if (w.getStatus() != WithdrawalStatus.FAILED) {
            throw new BusinessException("Only failed payouts can be reversed.");
        }
        reverse(w, officer.getUsername(), "Reversed manually by officer");
    }

    private void reverse(WithdrawalRequest w, String actor, String reason) {
        w.setStatus(WithdrawalStatus.REVERSED);
        w.setFailureReason(reason);
        walletCreditService.credit(w.getUser(), w.getAmount(), "REFUND",
                "Refund for failed withdrawal " + w.getRefNo(), w.getRefNo() + "-REV", actor);
        auditService.critical(actor, "PAYOUT_REVERSED", AuditService.MONITORING, w.getRefNo() + ": " + reason);
        notificationService.notify(w.getUser(), "Withdrawal reversed",
                w.getRefNo() + " could not be sent to your bank. RM " + w.getAmount() + " has been returned to your wallet.");
        notificationService.notifyRole(Role.ADMIN, "Payout reversed", w.getRefNo() + ": " + reason);
    }
}
