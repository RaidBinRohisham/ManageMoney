package com.i9core.managemoney.service;

import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.repository.WalletRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Service
public class UserAccessService {

    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final NotificationService notificationService;

    public UserAccessService(UserRepository userRepository, WalletRepository walletRepository,
                             PasswordEncoder passwordEncoder, AuditService auditService,
                             NotificationService notificationService) {
        this.userRepository = userRepository;
        this.walletRepository = walletRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.notificationService = notificationService;
    }

    @Transactional
    public User register(String username, String password, String confirm, String fullName, String email, String phone) {
        if (username == null || !username.matches("[a-zA-Z0-9_.]{4,30}")) {
            throw new BusinessException("Username must be 4-30 characters (letters, numbers, _ or .).");
        }
        if (userRepository.existsByUsername(username)) {
            throw new BusinessException("Username is already taken.");
        }
        if (password == null || password.length() < 8 || !password.matches(".*\\d.*") || !password.matches(".*[A-Za-z].*")) {
            throw new BusinessException("Password must be at least 8 characters and contain letters and numbers.");
        }
        if (!password.equals(confirm)) {
            throw new BusinessException("Passwords do not match.");
        }
        if (fullName == null || fullName.isBlank()) {
            throw new BusinessException("Full name is required.");
        }
        User user = createUser(username, password, fullName.trim(), email, phone, Role.CUSTOMER);
        auditService.info(username, "USER_REGISTERED", AuditService.ACCESS, "New customer registered: " + fullName);
        notificationService.notify(user, "Welcome to ManageMoney",
                "Your eMoney wallet " + walletRepository.findByUser(user).map(Wallet::getWalletNo).orElse("") + " is ready.");
        return user;
    }

    @Transactional
    public User createUser(String username, String password, String fullName, String email, String phone, Role role) {
        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(password));
        user.setFullName(fullName);
        user.setEmail(email);
        user.setPhone(phone);
        user.setRole(role);
        user.setStatus(AccountStatus.ACTIVE);
        user.setCreatedAt(LocalDateTime.now());
        userRepository.save(user);
        if (role == Role.CUSTOMER) {
            Wallet wallet = new Wallet();
            wallet.setUser(user);
            wallet.setWalletNo("EMW" + String.format("%08d", user.getId() * 7919 % 100000000));
            wallet.setBalance(BigDecimal.ZERO.setScale(2));
            wallet.setUpdatedAt(LocalDateTime.now());
            walletRepository.save(wallet);
        }
        return user;
    }

    public void recordMfaSuccess(User user) {
        auditService.info(user.getUsername(), "MFA_VERIFIED", AuditService.ACCESS, "Login completed with OTP");
    }

    public void recordMfaFailure(String username) {
        auditService.warn(username, "MFA_FAILED", AuditService.ACCESS, "Invalid or expired OTP entered");
    }

    public void recordBypassAttempt(String actor, String path, String reason) {
        auditService.warn(actor, "BYPASS_ATTEMPT", AuditService.ACCESS, reason + ": " + path);
    }
}
