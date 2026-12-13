package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.model.WithdrawalStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface WithdrawalRequestRepository extends JpaRepository<WithdrawalRequest, Long> {
    List<WithdrawalRequest> findByUserOrderByRequestedAtDesc(User user);
    List<WithdrawalRequest> findByStatusInOrderByRequestedAtAsc(Collection<WithdrawalStatus> statuses);
    List<WithdrawalRequest> findAllByOrderByRequestedAtDesc();
    long countByStatus(WithdrawalStatus status);

    @Query("select coalesce(sum(w.amount), 0) from WithdrawalRequest w where w.user = :user and w.requestedAt >= :from and w.status not in :excluded")
    BigDecimal sumRequestedSince(@Param("user") User user, @Param("from") LocalDateTime from, @Param("excluded") Collection<WithdrawalStatus> excluded);
}
