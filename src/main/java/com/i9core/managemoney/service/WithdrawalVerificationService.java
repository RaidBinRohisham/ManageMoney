package com.i9core.managemoney.service;

import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.model.WithdrawalStatus;
import com.i9core.managemoney.repository.WithdrawalRequestRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class WithdrawalVerificationService {

    private final WithdrawalRequestRepository withdrawalRepository;
    private final WalletCreditService walletCreditService;
    private final BankGatewaySimulator bankGateway;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public WithdrawalVerificationService(WithdrawalRequestRepository withdrawalRepository, WalletCreditService walletCreditService,
                                         BankGatewaySimulator bankGateway, AuditService auditService,
                                         NotificationService notificationService) {
        this.withdrawalRepository = withdrawalRepository;
        this.walletCreditService = walletCreditService;
        this.bankGateway = bankGateway;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    public List<WithdrawalRequest> queue() {
        return withdrawalRepository.findByStatusInOrderByRequestedAtAsc(List.of(WithdrawalStatus.PENDING, WithdrawalStatus.APPROVED));
    }

    public List<WithdrawalRequest> all() {
        return withdrawalRepository.findAllByOrderByRequestedAtDesc();
    }

    public long count(WithdrawalStatus status) {
        return withdrawalRepository.countByStatus(status);
    }

    @Transactional
    public void approve(Long id, User officer, String remarks) {
        WithdrawalRequest w = get(id);
        requireStatus(w, WithdrawalStatus.PENDING);
        if (w.getUser().getId().equals(officer.getId())) {
            throw new BusinessException("You cannot approve your own withdrawal.");
        }
        w.setStatus(WithdrawalStatus.APPROVED);
        w.setReviewedBy(officer.getUsername());
        w.setReviewedAt(LocalDateTime.now());
        w.setRemarks(remarks);
        auditService.info(officer.getUsername(), "WITHDRAWAL_APPROVED", AuditService.VERIFICATION, w.getRefNo());
        notificationService.notify(w.getUser(), "Withdrawal approved", w.getRefNo() + " is approved and will be sent to your bank.");
    }

    @Transactional
    public void reject(Long id, User officer, String remarks) {
        WithdrawalRequest w = get(id);
        requireStatus(w, WithdrawalStatus.PENDING);
        if (remarks == null || remarks.isBlank()) {
            throw new BusinessException("Please give a reason for rejecting the withdrawal.");
        }
        w.setStatus(WithdrawalStatus.REJECTED);
        w.setReviewedBy(officer.getUsername());
        w.setReviewedAt(LocalDateTime.now());
        w.setRemarks(remarks);
        walletCreditService.credit(w.getUser(), w.getAmount(), "REFUND",
                "Refund for rejected withdrawal " + w.getRefNo(), w.getRefNo() + "-REV", officer.getUsername());
        auditService.info(officer.getUsername(), "WITHDRAWAL_REJECTED", AuditService.VERIFICATION, w.getRefNo() + ": " + remarks);
        notificationService.notify(w.getUser(), "Withdrawal rejected",
                w.getRefNo() + " was rejected (" + remarks + "). RM " + w.getAmount() + " has been returned to your wallet.");
    }

    @Transactional
    public BankGatewaySimulator.Result processPayout(Long id, User officer) {
        WithdrawalRequest w = get(id);
        requireStatus(w, WithdrawalStatus.APPROVED);
        return send(w, officer.getUsername());
    }

    BankGatewaySimulator.Result send(WithdrawalRequest w, String actor) {
        BankGatewaySimulator.Result result = bankGateway.transfer(w);
        w.setProcessedAt(LocalDateTime.now());
        if (result.success()) {
            w.setStatus(WithdrawalStatus.CREDITED);
            w.setFailureReason(null);
            auditService.info(actor, "PAYOUT_CREDITED", AuditService.VERIFICATION,
                    w.getRefNo() + " RM " + w.getAmount() + " credited to " + w.getBankAccount().getBankName());
            notificationService.notify(w.getUser(), "Money sent to your bank",
                    "RM " + w.getAmount() + " (" + w.getRefNo() + ") has been credited to your " + w.getBankAccount().getBankName() + " account.");
        } else {
            w.setStatus(WithdrawalStatus.FAILED);
            w.setFailureReason(result.message());
            auditService.warn(actor, "PAYOUT_FAILED", AuditService.MONITORING, w.getRefNo() + ": " + result.message());
            notificationService.notifyRole(Role.OFFICER, "Payout failed", w.getRefNo() + ": " + result.message());
            notificationService.notify(w.getUser(), "Withdrawal delayed",
                    w.getRefNo() + " could not be credited yet. We will retry automatically.");
        }
        return result;
    }

    public WithdrawalRequest get(Long id) {
        return withdrawalRepository.findById(id).orElseThrow(() -> new BusinessException("Withdrawal not found."));
    }

    private void requireStatus(WithdrawalRequest w, WithdrawalStatus expected) {
        if (w.getStatus() != expected) {
            throw new BusinessException("Action not allowed: " + w.getRefNo() + " is " + w.getStatus() + ".");
        }
    }
}
