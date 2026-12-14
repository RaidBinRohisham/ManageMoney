package com.i9core.managemoney.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "notification_preferences")
public class NotificationPreference {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false)
    @JoinColumn(unique = true)
    private User user;

    private boolean emailEnabled;

    private boolean smsEnabled;

    private boolean claimAlerts;

    private boolean walletAlerts;

    private boolean withdrawalAlerts;

    private LocalDateTime updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public boolean isEmailEnabled() {
        return emailEnabled;
    }

    public void setEmailEnabled(boolean emailEnabled) {
        this.emailEnabled = emailEnabled;
    }

    public boolean isSmsEnabled() {
        return smsEnabled;
    }

    public void setSmsEnabled(boolean smsEnabled) {
        this.smsEnabled = smsEnabled;
    }

    public boolean isClaimAlerts() {
        return claimAlerts;
    }

    public void setClaimAlerts(boolean claimAlerts) {
        this.claimAlerts = claimAlerts;
    }

    public boolean isWalletAlerts() {
        return walletAlerts;
    }

    public void setWalletAlerts(boolean walletAlerts) {
        this.walletAlerts = walletAlerts;
    }

    public boolean isWithdrawalAlerts() {
        return withdrawalAlerts;
    }

    public void setWithdrawalAlerts(boolean withdrawalAlerts) {
        this.withdrawalAlerts = withdrawalAlerts;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
