package com.i9core.managemoney.service;

import com.i9core.managemoney.model.ClaimType;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.ClaimRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
public class FraudDetectionService {

    public static final int FLAG_THRESHOLD = 50;

    private final ClaimRepository claimRepository;
    private final BigDecimal highAmount;

    public FraudDetectionService(ClaimRepository claimRepository,
                                 @Value("${managemoney.fraud.high-amount-threshold}") BigDecimal highAmount) {
        this.claimRepository = claimRepository;
        this.highAmount = highAmount;
    }

    public FraudResult assess(User customer, String policyNo, ClaimType type, BigDecimal amount) {
        int score = 0;
        List<String> flags = new ArrayList<>();
        LocalDateTime last30 = LocalDateTime.now().minusDays(30);
        if (amount.compareTo(highAmount) > 0) {
            score += 40;
            flags.add("Amount above RM " + highAmount);
        }
        if (claimRepository.countByPolicyNoAndSubmittedAtAfter(policyNo, last30) > 0) {
            score += 30;
            flags.add("Same policy claimed within 30 days");
        }
        if (claimRepository.countByCustomerAndSubmittedAtAfter(customer, last30) >= 3) {
            score += 30;
            flags.add("3 or more claims by customer within 30 days");
        }
        if ((type == ClaimType.CASHBACK || type == ClaimType.SURPLUS_SHARING) && amount.compareTo(new BigDecimal("5000")) > 0) {
            score += 20;
            flags.add("Unusually high " + type.name().toLowerCase().replace('_', ' ') + " amount");
        }
        if (customer.getCreatedAt() != null && customer.getCreatedAt().isAfter(LocalDateTime.now().minusDays(7))) {
            score += 10;
            flags.add("Account created less than 7 days ago");
        }
        return new FraudResult(Math.min(score, 100), flags);
    }

    public record FraudResult(int score, List<String> flags) {
        public boolean flagged() {
            return score >= FLAG_THRESHOLD;
        }

        public String summary() {
            return flags.isEmpty() ? "No risk indicators" : String.join("; ", flags);
        }
    }
}
