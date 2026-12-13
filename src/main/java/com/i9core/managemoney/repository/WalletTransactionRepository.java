package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.TxnType;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.model.WalletTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {
    List<WalletTransaction> findByWalletOrderByCreatedAtDesc(Wallet wallet);
    List<WalletTransaction> findByWalletAndTypeOrderByCreatedAtDesc(Wallet wallet, TxnType type);
    Optional<WalletTransaction> findFirstBySourceRefAndType(String sourceRef, TxnType type);
    boolean existsBySourceRefAndType(String sourceRef, TxnType type);
}
