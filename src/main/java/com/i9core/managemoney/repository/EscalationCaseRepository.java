package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.CaseStatus;
import com.i9core.managemoney.model.EscalationCase;
import com.i9core.managemoney.model.WithdrawalRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface EscalationCaseRepository extends JpaRepository<EscalationCase, Long> {
    List<EscalationCase> findAllByOrderByEscalatedAtDesc();
    List<EscalationCase> findByStatusInOrderByEscalatedAtDesc(Collection<CaseStatus> statuses);
    boolean existsByWithdrawalAndStatusIn(WithdrawalRequest withdrawal, Collection<CaseStatus> statuses);
    long countByStatusIn(Collection<CaseStatus> statuses);
    long countByEscalatedAtBetween(LocalDateTime from, LocalDateTime to);
}
