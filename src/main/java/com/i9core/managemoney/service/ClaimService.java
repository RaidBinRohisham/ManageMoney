package com.i9core.managemoney.service;

import com.i9core.managemoney.model.Claim;
import com.i9core.managemoney.model.ClaimStatus;
import com.i9core.managemoney.model.ClaimType;
import com.i9core.managemoney.model.PayoutRecord;
import com.i9core.managemoney.model.ReconStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.ClaimRepository;
import com.i9core.managemoney.repository.PayoutRecordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ClaimService {

    private final ClaimRepository claimRepository;
    private final PayoutRecordRepository payoutRecordRepository;
    private final FraudDetectionService fraudDetectionService;
    private final WalletCreditService walletCreditService;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public ClaimService(ClaimRepository claimRepository, PayoutRecordRepository payoutRecordRepository,
                        FraudDetectionService fraudDetectionService, WalletCreditService walletCreditService,
                        AuditService auditService, NotificationService notificationService) {
        this.claimRepository = claimRepository;
        this.payoutRecordRepository = payoutRecordRepository;
        this.fraudDetectionService = fraudDetectionService;
        this.walletCreditService = walletCreditService;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public Claim submit(User customer, String policyNo, ClaimType type, BigDecimal amount, String description) {
        if (policyNo == null || !policyNo.trim().toUpperCase().matches("[A-Z]{2,4}\\d{6,10}")) {
            throw new BusinessException("Policy number format is invalid (example: ETQ12345678).");
        }
        if (type == null) {
            throw new BusinessException("Please choose a payout type.");
        }
        if (amount == null || amount.compareTo(new BigDecimal("1")) < 0) {
            throw new BusinessException("Claim amount must be at least RM 1.00.");
        }
        if (amount.compareTo(new BigDecimal("1000000")) > 0) {
            throw new BusinessException("Claim amount exceeds the maximum of RM 1,000,000.");
        }
        if (description == null || description.trim().length() < 10) {
            throw new BusinessException("Please describe the claim (at least 10 characters).");
        }
        String policy = policyNo.trim().toUpperCase();
        BigDecimal value = amount.setScale(2, RoundingMode.HALF_UP);
        FraudDetectionService.FraudResult fraud = fraudDetectionService.assess(customer, policy, type, value);

        Claim claim = new Claim();
        claim.setClaimNo(RefGenerator.next("CLM"));
        claim.setCustomer(customer);
        claim.setPolicyNo(policy);
        claim.setClaimType(type);
        claim.setAmount(value);
        claim.setDescription(description.trim());
        claim.setSubmittedAt(LocalDateTime.now());
        claim.setFraudScore(fraud.score());
        claim.setFraudFlags(fraud.summary());
        claim.setStatus(fraud.flagged() ? ClaimStatus.FLAGGED : ClaimStatus.SUBMITTED);
        claimRepository.save(claim);

        auditService.info(customer.getUsername(), "CLAIM_SUBMITTED", AuditService.CLAIM,
                claim.getClaimNo() + " RM " + value + " (" + type + "), fraud score " + fraud.score());
        if (fraud.flagged()) {
            auditService.warn("FRAUD_ENGINE", "CLAIM_FLAGGED", AuditService.CLAIM,
                    claim.getClaimNo() + ": " + fraud.summary());
            notificationService.notifyRole(Role.OFFICER, "Claim flagged for fraud review",
                    claim.getClaimNo() + " scored " + fraud.score() + ". " + fraud.summary());
        } else {
            notificationService.notifyRole(Role.OFFICER, "New claim submitted", claim.getClaimNo() + " is waiting for review.");
        }
        notificationService.notify(customer, "Claim submitted", "Your claim " + claim.getClaimNo() + " has been received.");
        return claim;
    }

    public List<Claim> myClaims(User customer) {
        return claimRepository.findByCustomerOrderBySubmittedAtDesc(customer);
    }

    public List<Claim> pendingReview() {
        return claimRepository.findByStatusInOrderBySubmittedAtAsc(List.of(ClaimStatus.FLAGGED, ClaimStatus.SUBMITTED));
    }

    public List<Claim> all() {
        return claimRepository.findAllByOrderBySubmittedAtDesc();
    }

    public long count(ClaimStatus status) {
        return claimRepository.countByStatus(status);
    }

    public Claim get(Long id) {
        return claimRepository.findById(id).orElseThrow(() -> new BusinessException("Claim not found."));
    }

    public Claim getForCustomer(Long id, User customer) {
        Claim claim = get(id);
        if (!claim.getCustomer().getId().equals(customer.getId())) {
            throw new BusinessException("You are not allowed to view this claim.");
        }
        return claim;
    }

    @Transactional
    public Claim approve(Long id, User officer, String remarks) {
        Claim claim = get(id);
        ensurePending(claim);
        if (claim.getStatus() == ClaimStatus.FLAGGED && (remarks == null || remarks.isBlank())) {
            throw new BusinessException("Remarks are required to approve a flagged claim.");
        }
        if (claim.getCustomer().getId().equals(officer.getId())) {
            throw new BusinessException("You cannot approve your own claim.");
        }
        claim.setStatus(ClaimStatus.APPROVED);
        claim.setReviewedBy(officer.getUsername());
        claim.setReviewedAt(LocalDateTime.now());
        claim.setRemarks(remarks);

        PayoutRecord payout = new PayoutRecord();
        payout.setPayoutRef("PO-" + claim.getClaimNo().substring(4));
        payout.setClaim(claim);
        payout.setCustomer(claim.getCustomer());
        payout.setPayoutType(claim.getClaimType());
        payout.setAmount(claim.getAmount());
        payout.setPayoutDate(LocalDateTime.now());
        payout.setReconStatus(ReconStatus.UNRECONCILED);
        payoutRecordRepository.save(payout);

        walletCreditService.credit(claim.getCustomer(), claim.getAmount(), "CLAIM_PAYOUT",
                label(claim.getClaimType()) + " payout for " + claim.getClaimNo(), payout.getPayoutRef(), officer.getUsername());
        auditService.info(officer.getUsername(), "CLAIM_APPROVED", AuditService.CLAIM,
                claim.getClaimNo() + " approved, payout " + payout.getPayoutRef());
        notificationService.notify(claim.getCustomer(), "Claim approved",
                "Your claim " + claim.getClaimNo() + " was approved. RM " + claim.getAmount() + " is now in your eMoney wallet.");
        return claim;
    }

    @Transactional
    public Claim reject(Long id, User officer, String remarks) {
        Claim claim = get(id);
        ensurePending(claim);
        if (remarks == null || remarks.isBlank()) {
            throw new BusinessException("Please give a reason for rejecting the claim.");
        }
        claim.setStatus(ClaimStatus.REJECTED);
        claim.setReviewedBy(officer.getUsername());
        claim.setReviewedAt(LocalDateTime.now());
        claim.setRemarks(remarks);
        auditService.info(officer.getUsername(), "CLAIM_REJECTED", AuditService.CLAIM, claim.getClaimNo() + ": " + remarks);
        notificationService.notify(claim.getCustomer(), "Claim rejected",
                "Your claim " + claim.getClaimNo() + " was rejected. Reason: " + remarks);
        return claim;
    }

    private void ensurePending(Claim claim) {
        if (claim.getStatus() != ClaimStatus.SUBMITTED && claim.getStatus() != ClaimStatus.FLAGGED) {
            throw new BusinessException("This claim has already been " + claim.getStatus().name().toLowerCase() + ".");
        }
    }

    public static String label(ClaimType type) {
        return switch (type) {
            case CLAIM -> "Insurance claim";
            case SURRENDER -> "Policy surrender";
            case SURPLUS_SHARING -> "Surplus sharing";
            case CASHBACK -> "Cashback";
        };
    }
}
