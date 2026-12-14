package com.i9core.managemoney.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "held_credits")
public class HeldCredit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    private User customer;

    private String payoutRef;

    @Column(precision = 15, scale = 2)
    private BigDecimal amount;

    private String description;

    private String matchedTxnRef;

    private String matchedSourceRef;

    private LocalDateTime matchedTxnAt;

    @Enumerated(EnumType.STRING)
    private HeldCreditStatus status;

    private String requestedBy;

    private LocalDateTime requestedAt;

    private String verifiedBy;

    private LocalDateTime verifiedAt;

    @Column(length = 1000)
    private String verifierRemarks;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getCustomer() {
        return customer;
    }

    public void setCustomer(User customer) {
        this.customer = customer;
    }

    public String getPayoutRef() {
        return payoutRef;
    }

    public void setPayoutRef(String payoutRef) {
        this.payoutRef = payoutRef;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getMatchedTxnRef() {
        return matchedTxnRef;
    }

    public void setMatchedTxnRef(String matchedTxnRef) {
        this.matchedTxnRef = matchedTxnRef;
    }

    public String getMatchedSourceRef() {
        return matchedSourceRef;
    }

    public void setMatchedSourceRef(String matchedSourceRef) {
        this.matchedSourceRef = matchedSourceRef;
    }

    public LocalDateTime getMatchedTxnAt() {
        return matchedTxnAt;
    }

    public void setMatchedTxnAt(LocalDateTime matchedTxnAt) {
        this.matchedTxnAt = matchedTxnAt;
    }

    public HeldCreditStatus getStatus() {
        return status;
    }

    public void setStatus(HeldCreditStatus status) {
        this.status = status;
    }

    public String getRequestedBy() {
        return requestedBy;
    }

    public void setRequestedBy(String requestedBy) {
        this.requestedBy = requestedBy;
    }

    public LocalDateTime getRequestedAt() {
        return requestedAt;
    }

    public void setRequestedAt(LocalDateTime requestedAt) {
        this.requestedAt = requestedAt;
    }

    public String getVerifiedBy() {
        return verifiedBy;
    }

    public void setVerifiedBy(String verifiedBy) {
        this.verifiedBy = verifiedBy;
    }

    public LocalDateTime getVerifiedAt() {
        return verifiedAt;
    }

    public void setVerifiedAt(LocalDateTime verifiedAt) {
        this.verifiedAt = verifiedAt;
    }

    public String getVerifierRemarks() {
        return verifierRemarks;
    }

    public void setVerifierRemarks(String verifierRemarks) {
        this.verifierRemarks = verifierRemarks;
    }
}
