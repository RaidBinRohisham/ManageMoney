package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WalletRepository extends JpaRepository<Wallet, Long> {
    Optional<Wallet> findByUser(User user);
}
