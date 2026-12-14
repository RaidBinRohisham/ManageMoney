package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.DeliveryChannel;
import com.i9core.managemoney.model.DeliveryStatus;
import com.i9core.managemoney.model.NotificationDelivery;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, Long> {
    List<NotificationDelivery> findByStatusOrderByLastAttemptAtAsc(DeliveryStatus status);
    long countByStatusAndLastAttemptAtBetween(DeliveryStatus status, LocalDateTime from, LocalDateTime to);
    long countByChannelAndStatusAndLastAttemptAtBetween(DeliveryChannel channel, DeliveryStatus status, LocalDateTime from, LocalDateTime to);
}
