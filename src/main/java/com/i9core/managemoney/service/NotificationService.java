package com.i9core.managemoney.service;

import com.i9core.managemoney.model.DeliveryChannel;
import com.i9core.managemoney.model.DeliveryStatus;
import com.i9core.managemoney.model.Notification;
import com.i9core.managemoney.model.NotificationDelivery;
import com.i9core.managemoney.model.NotificationPreference;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.NotificationDeliveryRepository;
import com.i9core.managemoney.repository.NotificationPreferenceRepository;
import com.i9core.managemoney.repository.NotificationRepository;
import com.i9core.managemoney.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * M8 UC020 Receive Notification.
 * Every notification is stored in-app. Depending on the user's preferences it is also
 * delivered by e-mail and SMS (simulated). Failed deliveries are retried up to
 * {@link #MAX_DELIVERY_ATTEMPTS} times, then logged as a delivery failure.
 */
@Service
public class NotificationService {

    public static final int MAX_DELIVERY_ATTEMPTS = 3;

    public static final String CAT_SECURITY = "SECURITY";
    public static final String CAT_CLAIM = "CLAIM";
    public static final String CAT_WITHDRAWAL = "WITHDRAWAL";
    public static final String CAT_WALLET = "WALLET";
    public static final String CAT_GENERAL = "GENERAL";

    private final NotificationRepository notificationRepository;
    private final NotificationDeliveryRepository deliveryRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public NotificationService(NotificationRepository notificationRepository, NotificationDeliveryRepository deliveryRepository,
                               NotificationPreferenceRepository preferenceRepository, UserRepository userRepository,
                               AuditService auditService) {
        this.notificationRepository = notificationRepository;
        this.deliveryRepository = deliveryRepository;
        this.preferenceRepository = preferenceRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    // ---------------------------------------------------------------- sending

    public void notify(User user, String title, String message) {
        // Generate event -> identify recipient -> prepare message
        Notification n = new Notification();
        n.setUser(user);
        n.setTitle(title);
        n.setMessage(message);
        n.setCategory(categorize(title));
        n.setReadFlag(false);
        n.setCreatedAt(LocalDateTime.now());
        notificationRepository.save(n);

        // Send notification on each channel the user wants
        NotificationPreference pref = preferencesFor(user);
        deliver(n, DeliveryChannel.IN_APP, "In-app inbox");
        if (pref.isEmailEnabled() && wants(pref, n.getCategory())) {
            deliver(n, DeliveryChannel.EMAIL, user.getEmail());
        }
        if (pref.isSmsEnabled() && wants(pref, n.getCategory())) {
            deliver(n, DeliveryChannel.SMS, user.getPhone());
        }
    }

    public void notifyRole(Role role, String title, String message) {
        for (User u : userRepository.findByRole(role)) {
            notify(u, title, message);
        }
    }

    private void deliver(Notification n, DeliveryChannel channel, String destination) {
        NotificationDelivery d = new NotificationDelivery();
        d.setNotification(n);
        d.setChannel(channel);
        d.setDestination(destination);
        attempt(d);
        deliveryRepository.save(d);
        n.getDeliveries().add(d);
    }

    /** One delivery attempt through the simulated gateway. */
    private void attempt(NotificationDelivery d) {
        d.setAttempts(d.getAttempts() + 1);
        d.setLastAttemptAt(LocalDateTime.now());
        String error = simulateGateway(d);
        if (error == null) {
            d.setStatus(DeliveryStatus.SENT);
            d.setLastError(null);
        } else if (d.getAttempts() >= MAX_DELIVERY_ATTEMPTS) {
            d.setStatus(DeliveryStatus.GAVE_UP);
            d.setLastError(error);
            auditService.warn("SYSTEM", "NOTIFICATION_DELIVERY_FAILED", AuditService.MONITORING,
                    d.getChannel() + " to " + d.getNotification().getUser().getUsername() + " failed after "
                            + d.getAttempts() + " attempts: " + error + " (" + d.getNotification().getTitle() + ")");
        } else {
            d.setStatus(DeliveryStatus.FAILED);
            d.setLastError(error);
        }
    }

    /**
     * Demo gateway rules:
     * e-mail fails if the address is missing or ends with ".invalid" (permanent failure);
     * SMS fails if the phone is missing, and numbers ending in 3 fail on the first attempt only
     * (gateway busy, succeeds on retry).
     */
    private String simulateGateway(NotificationDelivery d) {
        String dest = d.getDestination();
        switch (d.getChannel()) {
            case EMAIL:
                if (dest == null || !dest.contains("@")) {
                    return "No valid e-mail address on file";
                }
                if (dest.endsWith(".invalid")) {
                    return "Mailbox unavailable (SMTP 550)";
                }
                return null;
            case SMS:
                if (dest == null || dest.replaceAll("\\D", "").length() < 9) {
                    return "No valid mobile number on file";
                }
                if (dest.endsWith("3") && d.getAttempts() == 1) {
                    return "SMS gateway busy (code 503)";
                }
                return null;
            default:
                return null;
        }
    }

    /** Retry notification delivery (called by the scheduler and the "Retry now" button). */
    @Transactional
    public int retryFailedDeliveries() {
        int retried = 0;
        for (NotificationDelivery d : deliveryRepository.findByStatusOrderByLastAttemptAtAsc(DeliveryStatus.FAILED)) {
            attempt(d);
            retried++;
        }
        return retried;
    }

    public static String categorize(String title) {
        String t = title == null ? "" : title.toLowerCase();
        if (t.contains("lock") || t.contains("login") || t.contains("security") || t.contains("suspicious")
                || t.contains("protection") || t.contains("otp") || t.contains("bypass")) {
            return CAT_SECURITY;
        }
        if (t.contains("claim")) {
            return CAT_CLAIM;
        }
        if (t.contains("withdraw") || t.contains("bank") || t.contains("payout") || t.contains("escalat")) {
            return CAT_WITHDRAWAL;
        }
        if (t.contains("emoney") || t.contains("wallet") || t.contains("credit") || t.contains("refund")) {
            return CAT_WALLET;
        }
        return CAT_GENERAL;
    }

    /** Security and general messages always go out; the other categories can be muted for e-mail/SMS. */
    private static boolean wants(NotificationPreference p, String category) {
        return switch (category) {
            case CAT_CLAIM -> p.isClaimAlerts();
            case CAT_WALLET -> p.isWalletAlerts();
            case CAT_WITHDRAWAL -> p.isWithdrawalAlerts();
            default -> true;
        };
    }

    // ---------------------------------------------------------------- preferences (CRUD, personalization)

    /** The saved preferences, or the defaults (e-mail on, SMS off, all alerts on) if none saved yet. */
    public NotificationPreference preferencesFor(User user) {
        return preferenceRepository.findByUser(user).orElseGet(() -> defaults(user));
    }

    public boolean hasSavedPreferences(User user) {
        return preferenceRepository.findByUser(user).isPresent();
    }

    private static NotificationPreference defaults(User user) {
        NotificationPreference p = new NotificationPreference();
        p.setUser(user);
        p.setEmailEnabled(true);
        p.setSmsEnabled(false);
        p.setClaimAlerts(true);
        p.setWalletAlerts(true);
        p.setWithdrawalAlerts(true);
        return p;
    }

    @Transactional
    public void savePreferences(User user, boolean email, boolean sms, boolean claim, boolean wallet, boolean withdrawal) {
        if (sms && (user.getPhone() == null || user.getPhone().isBlank())) {
            throw new BusinessException("You have no mobile number on file, so SMS alerts cannot be turned on.");
        }
        if (email && (user.getEmail() == null || user.getEmail().isBlank())) {
            throw new BusinessException("You have no e-mail address on file, so e-mail alerts cannot be turned on.");
        }
        NotificationPreference p = preferenceRepository.findByUser(user).orElseGet(() -> defaults(user));
        p.setEmailEnabled(email);
        p.setSmsEnabled(sms);
        p.setClaimAlerts(claim);
        p.setWalletAlerts(wallet);
        p.setWithdrawalAlerts(withdrawal);
        p.setUpdatedAt(LocalDateTime.now());
        preferenceRepository.save(p);
        auditService.info(user.getUsername(), "NOTIFICATION_PREFERENCES_SAVED", AuditService.MONITORING,
                "email=" + email + ", sms=" + sms + ", claim=" + claim + ", wallet=" + wallet + ", withdrawal=" + withdrawal);
    }

    @Transactional
    public void resetPreferences(User user) {
        preferenceRepository.findByUser(user).ifPresent(p -> {
            preferenceRepository.delete(p);
            auditService.info(user.getUsername(), "NOTIFICATION_PREFERENCES_RESET", AuditService.MONITORING,
                    "Preferences reset to default");
        });
    }

    // ---------------------------------------------------------------- inbox

    public List<Notification> forUser(User user) {
        return notificationRepository.findByUserOrderByCreatedAtDesc(user);
    }

    public long unreadCount(User user) {
        return notificationRepository.countByUserAndReadFlagFalse(user);
    }

    @Transactional
    public void markRead(User user, Long id) {
        notificationRepository.findById(id)
                .filter(n -> n.getUser().getId().equals(user.getId()))
                .ifPresent(n -> n.setReadFlag(true));
    }

    @Transactional
    public void markAllRead(User user) {
        notificationRepository.findByUserOrderByCreatedAtDesc(user).forEach(n -> n.setReadFlag(true));
    }

    @Transactional
    public void delete(User user, Long id) {
        Notification n = notificationRepository.findById(id)
                .filter(x -> x.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new BusinessException("Notification not found."));
        notificationRepository.delete(n);
    }

    @Transactional
    public int deleteRead(User user) {
        List<Notification> read = notificationRepository.findByUserAndReadFlagTrue(user);
        notificationRepository.deleteAll(read);
        return read.size();
    }
}
