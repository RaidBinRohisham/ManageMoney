package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.Notification;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    List<Notification> findByUserOrderByCreatedAtDesc(User user);
    List<Notification> findByUserAndReadFlagTrue(User user);
    long countByUserAndReadFlagFalse(User user);
}
