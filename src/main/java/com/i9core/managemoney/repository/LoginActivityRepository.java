package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.LoginActivity;
import com.i9core.managemoney.model.LoginResult;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface LoginActivityRepository extends JpaRepository<LoginActivity, Long> {
    List<LoginActivity> findTop50ByUserOrderByTimestampDesc(User user);
    List<LoginActivity> findByTimestampBetweenOrderByTimestampAsc(LocalDateTime from, LocalDateTime to);
    long countByUserAndResult(User user, LoginResult result);
    List<LoginActivity> findByUserAndResult(User user, LoginResult result);
}
