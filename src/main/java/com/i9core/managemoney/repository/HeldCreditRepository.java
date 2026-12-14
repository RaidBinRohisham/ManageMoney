package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.HeldCredit;
import com.i9core.managemoney.model.HeldCreditStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HeldCreditRepository extends JpaRepository<HeldCredit, Long> {
    List<HeldCredit> findByStatusOrderByRequestedAtAsc(HeldCreditStatus status);
    List<HeldCredit> findTop20ByStatusNotOrderByVerifiedAtDesc(HeldCreditStatus status);
    boolean existsByPayoutRefAndStatus(String payoutRef, HeldCreditStatus status);
}
