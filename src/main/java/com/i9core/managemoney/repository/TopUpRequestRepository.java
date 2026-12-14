package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.TopUpRequest;
import com.i9core.managemoney.model.TopUpStatus;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface TopUpRequestRepository extends JpaRepository<TopUpRequest, Long> {
    List<TopUpRequest> findByUserOrderByRequestedAtDesc(User user);
    List<TopUpRequest> findByStatusOrderByRequestedAtAsc(TopUpStatus status);
    long countByStatus(TopUpStatus status);

    @Query("select coalesce(sum(t.amount), 0) from TopUpRequest t where t.user = :user and t.requestedAt >= :from and t.status not in :excluded")
    BigDecimal sumRequestedSince(@Param("user") User user, @Param("from") LocalDateTime from,
                                 @Param("excluded") Collection<TopUpStatus> excluded);

    /** Top-up history / report. A null user or status means "any". */
    @Query("select t from TopUpRequest t where (:user is null or t.user = :user) and (:status is null or t.status = :status)"
            + " and t.requestedAt >= :from and t.requestedAt < :to order by t.requestedAt desc")
    List<TopUpRequest> search(@Param("user") User user, @Param("status") TopUpStatus status,
                              @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
