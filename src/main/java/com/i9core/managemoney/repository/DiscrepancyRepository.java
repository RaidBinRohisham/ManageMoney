package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.Discrepancy;
import com.i9core.managemoney.model.DiscrepancyStatus;
import com.i9core.managemoney.model.PayoutRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DiscrepancyRepository extends JpaRepository<Discrepancy, Long> {
    List<Discrepancy> findAllByOrderByDetectedAtDesc();
    List<Discrepancy> findByStatusOrderByDetectedAtDesc(DiscrepancyStatus status);
    boolean existsByPayoutRecordAndStatus(PayoutRecord payoutRecord, DiscrepancyStatus status);
    long countByStatus(DiscrepancyStatus status);
}
