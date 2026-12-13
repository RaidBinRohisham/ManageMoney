package com.i9core.managemoney.repository;

import com.i9core.managemoney.model.Claim;
import com.i9core.managemoney.model.ClaimStatus;
import com.i9core.managemoney.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface ClaimRepository extends JpaRepository<Claim, Long> {
    List<Claim> findByCustomerOrderBySubmittedAtDesc(User customer);
    List<Claim> findByStatusInOrderBySubmittedAtAsc(Collection<ClaimStatus> statuses);
    List<Claim> findAllByOrderBySubmittedAtDesc();
    long countByCustomerAndSubmittedAtAfter(User customer, LocalDateTime after);
    long countByPolicyNoAndSubmittedAtAfter(String policyNo, LocalDateTime after);
    long countByStatus(ClaimStatus status);
}
