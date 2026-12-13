package com.i9core.managemoney.service;

import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final int maxFailedAttempts;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, AuditService auditService,
                       NotificationService notificationService,
                       @Value("${managemoney.auth.max-failed-attempts}") int maxFailedAttempts) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.maxFailedAttempts = maxFailedAttempts;
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public User authenticate(String username, String rawPassword) {
        User user = userRepository.findByUsername(username == null ? "" : username.trim()).orElse(null);
        if (user == null) {
            auditService.warn(username, "LOGIN_FAILED", AuditService.AUTH, "Unknown username");
            throw new BusinessException("Invalid username or password.");
        }
        if (user.getStatus() == AccountStatus.LOCKED) {
            auditService.warn(username, "LOGIN_BLOCKED", AuditService.AUTH, "Login attempt on locked account");
            throw new BusinessException("Your account is locked. Please contact the system administrator.");
        }
        if (user.getStatus() == AccountStatus.DISABLED) {
            auditService.warn(username, "LOGIN_BLOCKED", AuditService.AUTH, "Login attempt on disabled account");
            throw new BusinessException("Your account has been disabled.");
        }
        if (!passwordEncoder.matches(rawPassword, user.getPassword())) {
            user.setFailedAttempts(user.getFailedAttempts() + 1);
            if (user.getFailedAttempts() >= maxFailedAttempts) {
                user.setStatus(AccountStatus.LOCKED);
                auditService.critical(username, "ACCOUNT_LOCKED", AuditService.AUTH,
                        "Account locked after " + user.getFailedAttempts() + " failed login attempts");
                notificationService.notifyRole(Role.ADMIN, "Account locked",
                        "User " + username + " was locked after repeated failed logins.");
                throw new BusinessException("Too many failed attempts. Your account is now locked.");
            }
            auditService.warn(username, "LOGIN_FAILED", AuditService.AUTH,
                    "Wrong password (attempt " + user.getFailedAttempts() + " of " + maxFailedAttempts + ")");
            throw new BusinessException("Invalid username or password. Attempts left: "
                    + (maxFailedAttempts - user.getFailedAttempts()));
        }
        user.setFailedAttempts(0);
        user.setLastLogin(LocalDateTime.now());
        auditService.info(username, "LOGIN_PASSWORD_OK", AuditService.AUTH, "Password verified, MFA pending");
        return user;
    }

    public List<User> allUsers() {
        return userRepository.findAllByOrderByIdAsc();
    }

    public User get(Long id) {
        return userRepository.findById(id).orElseThrow(() -> new BusinessException("User not found."));
    }

    @Transactional
    public void updateUser(Long id, Role role, AccountStatus status, String admin) {
        User user = get(id);
        if (user.getUsername().equals(admin) && (role != Role.ADMIN || status != AccountStatus.ACTIVE)) {
            throw new BusinessException("You cannot change your own role or status.");
        }
        String before = user.getRole() + "/" + user.getStatus();
        user.setRole(role);
        user.setStatus(status);
        if (status == AccountStatus.ACTIVE) {
            user.setFailedAttempts(0);
        }
        auditService.info(admin, "USER_UPDATED", AuditService.AUTH,
                "User " + user.getUsername() + " changed from " + before + " to " + role + "/" + status);
    }

    @Transactional
    public void unlock(Long id, String admin) {
        User user = get(id);
        user.setStatus(AccountStatus.ACTIVE);
        user.setFailedAttempts(0);
        auditService.info(admin, "USER_UNLOCKED", AuditService.AUTH, "User " + user.getUsername() + " unlocked");
        notificationService.notify(user, "Account unlocked", "Your account has been unlocked by the administrator.");
    }

    @Transactional
    public void resetPassword(Long id, String newPassword, String admin) {
        if (newPassword == null || newPassword.length() < 8) {
            throw new BusinessException("Password must be at least 8 characters.");
        }
        User user = get(id);
        user.setPassword(passwordEncoder.encode(newPassword));
        auditService.info(admin, "PASSWORD_RESET", AuditService.AUTH, "Password reset for " + user.getUsername());
    }
}
