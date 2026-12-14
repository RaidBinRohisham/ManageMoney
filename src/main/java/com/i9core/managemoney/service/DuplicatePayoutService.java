package com.i9core.managemoney.service;

import com.i9core.managemoney.model.HeldCredit;
import com.i9core.managemoney.model.HeldCreditStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.TxnType;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.model.WalletTransaction;
import com.i9core.managemoney.repository.HeldCreditRepository;
import com.i9core.managemoney.repository.WalletRepository;
import com.i9core.managemoney.repository.WalletTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * M8 MC004 Duplicate Payout.
 * 1. Same payout reference already credited: confirmed duplicate, blocked at once (WalletCreditService).
 * 2. Same customer and same amount credited in the last {@link #WINDOW_DAYS} days under a different
 *    reference: potential duplicate. The credit is held until a different officer verifies the
 *    transaction history and either releases it or confirms the duplicate and blocks it.
 */
@Service
public class DuplicatePayoutService {

    public static final int WINDOW_DAYS = 7;

    private final HeldCreditRepository heldCreditRepository;
    private final WalletRepository walletRepository;
    private final WalletTransactionRepository transactionRepository;
    private final WalletCreditService walletCreditService;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public DuplicatePayoutService(HeldCreditRepository heldCreditRepository, WalletRepository walletRepository,
                                  WalletTransactionRepository transactionRepository, WalletCreditService walletCreditService,
                                  AuditService auditService, NotificationService notificationService) {
        this.heldCreditRepository = heldCreditRepository;
        this.walletRepository = walletRepository;
        this.transactionRepository = transactionRepository;
        this.walletCreditService = walletCreditService;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    /** A recent credit with the same amount but another reference, if any. */
    public Optional<WalletTransaction> findPotentialDuplicate(User customer, BigDecimal amount, String payoutRef) {
        Optional<Wallet> wallet = walletRepository.findByUser(customer);
        if (wallet.isEmpty()) {
            return Optional.empty();
        }
        LocalDateTime since = LocalDateTime.now().minusDays(WINDOW_DAYS);
        return transactionRepository.findByWalletAndTypeOrderByCreatedAtDesc(wallet.get(), TxnType.CREDIT).stream()
                .filter(t -> t.getCreatedAt() != null && t.getCreatedAt().isAfter(since))
                .filter(t -> !"REFUND".equals(t.getCategory()))
                // UC017 top-ups are the customer's own money, not Etiqa payouts
                .filter(t -> !TopUpService.CATEGORY.equals(t.getCategory()))
                .filter(t -> t.getAmount().compareTo(amount) == 0)
                .filter(t -> t.getSourceRef() == null || !t.getSourceRef().equalsIgnoreCase(payoutRef))
                .findFirst();
    }

    @Transactional
    public HeldCredit hold(User customer, BigDecimal amount, String payoutRef, String description, WalletTransaction match,
                           User officer) {
        if (heldCreditRepository.existsByPayoutRefAndStatus(payoutRef, HeldCreditStatus.PENDING_VERIFICATION)) {
            throw new BusinessException(payoutRef + " is already waiting for verification.");
        }
        HeldCredit h = new HeldCredit();
        h.setCustomer(customer);
        h.setAmount(amount);
        h.setPayoutRef(payoutRef);
        h.setDescription(description);
        h.setMatchedTxnRef(match.getRefNo());
        h.setMatchedSourceRef(match.getSourceRef());
        h.setMatchedTxnAt(match.getCreatedAt());
        h.setStatus(HeldCreditStatus.PENDING_VERIFICATION);
        h.setRequestedBy(officer.getUsername());
        h.setRequestedAt(LocalDateTime.now());
        heldCreditRepository.save(h);
        auditService.warn(officer.getUsername(), "POTENTIAL_DUPLICATE_HELD", AuditService.MONITORING,
                payoutRef + " RM " + amount + " for " + customer.getUsername() + " matches " + match.getRefNo()
                        + " (" + match.getSourceRef() + "). Held for verification.");
        notificationService.notifyRole(Role.OFFICER, "Potential duplicate payout held",
                payoutRef + " (RM " + amount + ") looks like " + match.getSourceRef() + ". Another officer must verify it.");
        return h;
    }

    public List<HeldCredit> pending() {
        return heldCreditRepository.findByStatusOrderByRequestedAtAsc(HeldCreditStatus.PENDING_VERIFICATION);
    }

    public List<HeldCredit> recentlyVerified() {
        return heldCreditRepository.findTop20ByStatusNotOrderByVerifiedAtDesc(HeldCreditStatus.PENDING_VERIFICATION);
    }

    /** "Duplicate confirmed? No": release the held credit to the wallet. */
    @Transactional
    public void release(Long id, User verifier, String remarks) {
        HeldCredit h = verifiable(id, verifier, remarks);
        walletCreditService.credit(h.getCustomer(), h.getAmount(), "MANUAL_CREDIT",
                h.getDescription(), h.getPayoutRef(), verifier.getUsername());
        h.setStatus(HeldCreditStatus.RELEASED);
        stamp(h, verifier, remarks);
        auditService.info(verifier.getUsername(), "HELD_CREDIT_RELEASED", AuditService.MONITORING,
                h.getPayoutRef() + " verified as not a duplicate: " + remarks);
    }

    /** "Duplicate confirmed? Yes": block payout processing and log the misuse attempt. */
    @Transactional
    public void block(Long id, User verifier, String remarks) {
        HeldCredit h = verifiable(id, verifier, remarks);
        h.setStatus(HeldCreditStatus.BLOCKED);
        stamp(h, verifier, remarks);
        auditService.critical(verifier.getUsername(), "DUPLICATE_PAYOUT_BLOCKED", AuditService.MONITORING,
                h.getPayoutRef() + " confirmed duplicate of " + h.getMatchedSourceRef() + " (requested by "
                        + h.getRequestedBy() + "): " + remarks);
        notificationService.notifyRole(Role.ADMIN, "Duplicate payout blocked",
                h.getPayoutRef() + " was confirmed as a duplicate and blocked.");
    }

    private HeldCredit verifiable(Long id, User verifier, String remarks) {
        HeldCredit h = heldCreditRepository.findById(id).orElseThrow(() -> new BusinessException("Held credit not found."));
        if (h.getStatus() != HeldCreditStatus.PENDING_VERIFICATION) {
            throw new BusinessException(h.getPayoutRef() + " was already " + h.getStatus() + ".");
        }
        if (h.getRequestedBy().equals(verifier.getUsername())) {
            throw new BusinessException("A different officer must verify this credit (four-eyes rule).");
        }
        if (remarks == null || remarks.isBlank()) {
            throw new BusinessException("Please write what you checked in the transaction history.");
        }
        return h;
    }

    private static void stamp(HeldCredit h, User verifier, String remarks) {
        h.setVerifiedBy(verifier.getUsername());
        h.setVerifiedAt(LocalDateTime.now());
        h.setVerifierRemarks(remarks.trim());
    }
}
