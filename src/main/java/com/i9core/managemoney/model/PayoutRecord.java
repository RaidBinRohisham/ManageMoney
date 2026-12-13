package com.i9core.managemoney.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payout_records")
public class PayoutRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true)
    private String payoutRef;

    @ManyToOne
    private Claim claim;

    @ManyToOne(optional = false)
    private User customer;

    @Enumerated(EnumType.STRING)
    private ClaimType payoutType;

    @Column(precision = 15, scale = 2)
    private BigDecimal amount;

    private LocalDateTime payoutDate;

    @Enumerated(EnumType.STRING)
    private ReconStatus reconStatus;

    private LocalDateTime reconciledAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getPayoutRef() {
        return payoutRef;
    }

    public void setPayoutRef(String payoutRef) {
        this.payoutRef = payoutRef;
    }

    public Claim getClaim() {
        return claim;
    }

    public void setClaim(Claim claim) {
        this.claim = claim;
    }

    public User getCustomer() {
        return customer;
    }

    public void setCustomer(User customer) {
        this.customer = customer;
    }

    public ClaimType getPayoutType() {
        return payoutType;
    }

    public void setPayoutType(ClaimType payoutType) {
        this.payoutType = payoutType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public LocalDateTime getPayoutDate() {
        return payoutDate;
    }

    public void setPayoutDate(LocalDateTime payoutDate) {
        this.payoutDate = payoutDate;
    }

    public ReconStatus getReconStatus() {
        return reconStatus;
    }

    public void setReconStatus(ReconStatus reconStatus) {
        this.reconStatus = reconStatus;
    }

    public LocalDateTime getReconciledAt() {
        return reconciledAt;
    }

    public void setReconciledAt(LocalDateTime reconciledAt) {
        this.reconciledAt = reconciledAt;
    }
}
