package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.PasswordHistory;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PasswordHistoryRepository extends JpaRepository<PasswordHistory, Long> {
    List<PasswordHistory> findTop3ByUserOrderByChangedAtDesc(User user);
    Optional<PasswordHistory> findFirstByUserOrderByChangedAtDesc(User user);
}
