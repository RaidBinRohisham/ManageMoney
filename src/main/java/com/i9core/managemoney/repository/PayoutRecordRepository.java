package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.PayoutRecord;
import com.i9core.managemoney.model.ReconStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PayoutRecordRepository extends JpaRepository<PayoutRecord, Long> {
    List<PayoutRecord> findAllByOrderByPayoutDateDesc();
    List<PayoutRecord> findByReconStatusOrderByPayoutDateDesc(ReconStatus status);
    long countByReconStatus(ReconStatus status);
    boolean existsByPayoutRef(String payoutRef);
}
