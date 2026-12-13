package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.BankAccount;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BankAccountRepository extends JpaRepository<BankAccount, Long> {
    List<BankAccount> findByUserAndActiveTrueOrderByIdAsc(User user);
    boolean existsByUserAndAccountNoAndActiveTrue(User user, String accountNo);
}
