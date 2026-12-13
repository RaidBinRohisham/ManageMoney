package com.i9core.managemoney.service;

import com.i9core.managemoney.model.TxnType;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.model.WalletTransaction;
import com.i9core.managemoney.repository.WalletRepository;
import com.i9core.managemoney.repository.WalletTransactionRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class WalletService {

    private final WalletRepository walletRepository;
    private final WalletTransactionRepository transactionRepository;

    public WalletService(WalletRepository walletRepository, WalletTransactionRepository transactionRepository) {
        this.walletRepository = walletRepository;
        this.transactionRepository = transactionRepository;
    }

    public Wallet getWallet(User user) {
        return walletRepository.findByUser(user)
                .orElseThrow(() -> new BusinessException("No eMoney wallet found for this account."));
    }

    public List<WalletTransaction> history(User user, String type, String category, LocalDate from, LocalDate to) {
        Wallet wallet = getWallet(user);
        List<WalletTransaction> list = (type == null || type.isBlank())
                ? transactionRepository.findByWalletOrderByCreatedAtDesc(wallet)
                : transactionRepository.findByWalletAndTypeOrderByCreatedAtDesc(wallet, TxnType.valueOf(type));
        return list.stream()
                .filter(t -> category == null || category.isBlank() || category.equals(t.getCategory()))
                .filter(t -> from == null || !t.getCreatedAt().toLocalDate().isBefore(from))
                .filter(t -> to == null || !t.getCreatedAt().toLocalDate().isAfter(to))
                .collect(Collectors.toList());
    }

    public List<WalletTransaction> recent(User user, int limit) {
        return transactionRepository.findByWalletOrderByCreatedAtDesc(getWallet(user)).stream()
                .limit(limit).collect(Collectors.toList());
    }

    public WalletTransaction detail(User user, Long id) {
        WalletTransaction t = transactionRepository.findById(id)
                .orElseThrow(() -> new BusinessException("Transaction not found."));
        if (!t.getWallet().getUser().getId().equals(user.getId())) {
            throw new BusinessException("You are not allowed to view this transaction.");
        }
        return t;
    }

    public BigDecimal totalCredited(User user) {
        return sum(user, TxnType.CREDIT);
    }

    public BigDecimal totalDebited(User user) {
        return sum(user, TxnType.DEBIT);
    }

    private BigDecimal sum(User user, TxnType type) {
        return transactionRepository.findByWalletAndTypeOrderByCreatedAtDesc(getWallet(user), type).stream()
                .map(WalletTransaction::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
