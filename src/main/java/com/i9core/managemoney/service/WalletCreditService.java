package com.i9core.managemoney.service;

import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.TxnType;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.model.WalletTransaction;
import com.i9core.managemoney.repository.WalletRepository;
import com.i9core.managemoney.repository.WalletTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class WalletCreditService {

    private final WalletRepository walletRepository;
    private final WalletTransactionRepository transactionRepository;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public WalletCreditService(WalletRepository walletRepository, WalletTransactionRepository transactionRepository,
                               AuditService auditService, NotificationService notificationService) {
        this.walletRepository = walletRepository;
        this.transactionRepository = transactionRepository;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public WalletTransaction credit(User user, BigDecimal amount, String category, String description, String sourceRef, String actor) {
        if (amount == null || amount.signum() <= 0) {
            throw new BusinessException("Credit amount must be more than zero.");
        }
        if (sourceRef != null && transactionRepository.existsBySourceRefAndType(sourceRef, TxnType.CREDIT)) {
            auditService.critical(actor, "DUPLICATE_PAYOUT_BLOCKED", AuditService.MONITORING,
                    "Duplicate credit attempt for " + sourceRef + " (RM " + amount + ") to " + user.getUsername());
            notificationService.notifyRole(Role.OFFICER, "Duplicate payout blocked",
                    "A second credit for " + sourceRef + " was blocked.");
            throw new DuplicatePayoutException("Duplicate payout blocked: " + sourceRef + " has already been credited.");
        }
        Wallet wallet = walletRepository.findByUser(user)
                .orElseThrow(() -> new BusinessException("No eMoney wallet found for " + user.getUsername()));
        wallet.setBalance(wallet.getBalance().add(amount));
        wallet.setUpdatedAt(LocalDateTime.now());
        WalletTransaction t = save(wallet, TxnType.CREDIT, category, amount, description, sourceRef);
        auditService.info(actor, "WALLET_CREDITED", AuditService.WALLET,
                "RM " + amount + " credited to " + wallet.getWalletNo() + " (" + sourceRef + ")");
        notificationService.notify(user, "eMoney credited", "RM " + amount + " has been credited to your wallet. " + description);
        return t;
    }

    /** MC004: true if this payout reference was already credited (a confirmed duplicate). */
    public boolean alreadyCredited(String sourceRef) {
        return sourceRef != null && transactionRepository.existsBySourceRefAndType(sourceRef, TxnType.CREDIT);
    }

    @Transactional
    public WalletTransaction debit(User user, BigDecimal amount, String category, String description, String sourceRef, String actor) {
        Wallet wallet = walletRepository.findByUser(user)
                .orElseThrow(() -> new BusinessException("No eMoney wallet found."));
        if (wallet.getBalance().compareTo(amount) < 0) {
            throw new BusinessException("Insufficient eMoney balance.");
        }
        wallet.setBalance(wallet.getBalance().subtract(amount));
        wallet.setUpdatedAt(LocalDateTime.now());
        WalletTransaction t = save(wallet, TxnType.DEBIT, category, amount, description, sourceRef);
        auditService.info(actor, "WALLET_DEBITED", AuditService.WALLET,
                "RM " + amount + " debited from " + wallet.getWalletNo() + " (" + sourceRef + ")");
        return t;
    }

    private WalletTransaction save(Wallet wallet, TxnType type, String category, BigDecimal amount, String description, String sourceRef) {
        WalletTransaction t = new WalletTransaction();
        t.setRefNo(RefGenerator.next("TXN"));
        t.setWallet(wallet);
        t.setType(type);
        t.setCategory(category);
        t.setAmount(amount);
        t.setBalanceAfter(wallet.getBalance());
        t.setDescription(description);
        t.setSourceRef(sourceRef);
        t.setCreatedAt(LocalDateTime.now());
        return transactionRepository.save(t);
    }
}
