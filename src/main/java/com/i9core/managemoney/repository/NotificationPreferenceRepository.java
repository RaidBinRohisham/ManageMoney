package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.NotificationPreference;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, Long> {
    Optional<NotificationPreference> findByUser(User user);
}
