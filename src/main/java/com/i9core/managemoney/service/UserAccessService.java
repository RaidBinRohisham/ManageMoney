package com.i9core.managemoney.service;

import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.LoginActivity;
import com.i9core.managemoney.model.LoginResult;
import com.i9core.managemoney.model.PasswordHistory;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.Wallet;
import com.i9core.managemoney.repository.LoginActivityRepository;
import com.i9core.managemoney.repository.PasswordHistoryRepository;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.repository.WalletRepository;
import com.i9core.managemoney.config.SessionKeys;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class UserAccessService {

    /** UC018: wrong OTPs allowed in one login before the account is locked. */
    public static final int MAX_MFA_ATTEMPTS = 3;
    /** MC003: blocked access attempts allowed in one session before protection is applied. */
    public static final int MAX_BYPASS_ATTEMPTS = 3;

    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final LoginActivityRepository loginActivityRepository;
    private final PasswordHistoryRepository passwordHistoryRepository;

    public UserAccessService(UserRepository userRepository, WalletRepository walletRepository,
                             PasswordEncoder passwordEncoder, AuditService auditService,
                             NotificationService notificationService, LoginActivityRepository loginActivityRepository,
                             PasswordHistoryRepository passwordHistoryRepository) {
        this.loginActivityRepository = loginActivityRepository;
        this.passwordHistoryRepository = passwordHistoryRepository;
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
        savePasswordHistory(user);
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

    /**
     * UC018 "Max attempts reached? -> Lock user account".
     * Called when the OTP was wrong for the {@link #MAX_MFA_ATTEMPTS}th time in a row.
     */
    @Transactional
    public void lockAfterMfaFailures(Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new BusinessException("User not found."));
        user.setStatus(AccountStatus.LOCKED);
        auditService.critical(user.getUsername(), "MFA_LOCKED", AuditService.ACCESS,
                "Account locked after " + MAX_MFA_ATTEMPTS + " wrong OTP codes in one login");
        notificationService.notify(user, "Account locked for your security",
                "We locked your account after " + MAX_MFA_ATTEMPTS + " wrong OTP codes. Please contact Etiqa to unlock it.");
        notificationService.notifyRole(Role.ADMIN, "Account locked (MFA)",
                "User " + user.getUsername() + " was locked after " + MAX_MFA_ATTEMPTS + " wrong OTP codes.");
    }

    public void recordBypassAttempt(String actor, String path, String reason) {
        auditService.warn(actor, "BYPASS_ATTEMPT", AuditService.ACCESS, reason + ": " + path);
    }

    /**
     * MC003 "Apply account protection measures".
     * The session is ended by the caller; here the event is logged and the administrators are alerted.
     */
    public void applyProtection(User user, String lastPath) {
        auditService.critical(user.getUsername(), "ACCOUNT_PROTECTION_APPLIED", AuditService.ACCESS,
                "Session ended after " + MAX_BYPASS_ATTEMPTS + " blocked access attempts (last: " + lastPath + ")");
        notificationService.notifyRole(Role.ADMIN, "Suspicious access attempts",
                "User " + user.getUsername() + " tried to open restricted pages " + MAX_BYPASS_ATTEMPTS
                        + " times. The session was ended automatically.");
        notificationService.notify(user, "Security alert: you were signed out",
                "We signed you out after repeated attempts to open pages your account cannot access. "
                        + "If this was not you, change your password and contact Etiqa.");
    }

    // ---------------------------------------------------------------- login activity (personalization)

    public void recordLogin(User user, LoginResult result, HttpServletRequest request, String note) {
        if (user == null) {
            return;
        }
        LoginActivity a = new LoginActivity();
        a.setUser(user);
        a.setTimestamp(LocalDateTime.now());
        a.setResult(result);
        a.setNote(note);
        if (request != null) {
            a.setIpAddress(clientIp(request));
            a.setUserAgent(userAgent(request));
        }
        loginActivityRepository.save(a);
    }

    public void recordLogin(String username, LoginResult result, HttpServletRequest request, String note) {
        if (username != null) {
            userRepository.findByUsername(username.trim()).ifPresent(u -> recordLogin(u, result, request, note));
        }
    }

    public List<LoginActivity> loginHistory(User user) {
        return loginActivityRepository.findTop50ByUserOrderByTimestampDesc(user);
    }

    public long countLogins(User user, LoginResult result) {
        return loginActivityRepository.countByUserAndResult(user, result);
    }

    /** Turns a browser user-agent string into something short like "Chrome on Windows". */
    public static String device(String agent) {
        if (agent == null) {
            return "Unknown device";
        }
        String a = agent.toLowerCase();
        String browser = a.contains("edg/") ? "Edge" : a.contains("opr/") ? "Opera" : a.contains("chrome") ? "Chrome"
                : a.contains("firefox") ? "Firefox" : a.contains("safari") ? "Safari" : "Browser";
        String os = a.contains("windows") ? "Windows" : a.contains("android") ? "Android"
                : a.contains("iphone") || a.contains("ipad") ? "iOS" : a.contains("mac os") ? "macOS"
                : a.contains("linux") ? "Linux" : "unknown OS";
        return browser + " on " + os;
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        return forwarded != null && !forwarded.isBlank() ? forwarded.split(",")[0].trim() : request.getRemoteAddr();
    }

    private static String userAgent(HttpServletRequest request) {
        String agent = request.getHeader("User-Agent");
        return agent == null ? null : agent.length() > 300 ? agent.substring(0, 300) : agent;
    }

    /**
     * M7 personalization: alert the user when a sign-in comes from a browser/device that was never
     * used for a successful sign-in before. Call it just before recording the SUCCESS login.
     */
    public void alertIfNewDevice(User user, HttpServletRequest request) {
        if (user == null || request == null) {
            return;
        }
        List<LoginActivity> previous = loginActivityRepository.findByUserAndResult(user, LoginResult.SUCCESS);
        if (previous.isEmpty()) {
            return; // first sign-in ever, nothing to compare with
        }
        String device = device(userAgent(request));
        boolean known = previous.stream().anyMatch(a -> device.equals(device(a.getUserAgent())));
        if (!known) {
            String ip = clientIp(request);
            auditService.info(user.getUsername(), "NEW_DEVICE_LOGIN", AuditService.ACCESS, "Sign-in from new device " + device + " (" + ip + ")");
            notificationService.notify(user, "Security alert: sign-in from a new device",
                    "Your account was signed in from " + device + " (IP " + ip + "). If this was not you, change your password "
                            + "and use \"Sign out all other sessions\" in Account Security.");
        }
    }

    // ---------------------------------------------------------------- account security (password, sessions)

    /** Passwords that cannot be reused: the current one and the ones before it. */
    public static final int PASSWORD_HISTORY_SIZE = 3;

    private void savePasswordHistory(User user) {
        PasswordHistory h = new PasswordHistory();
        h.setUser(user);
        h.setPasswordHash(user.getPassword());
        h.setChangedAt(LocalDateTime.now());
        passwordHistoryRepository.save(h);
    }

    public Optional<LocalDateTime> lastPasswordChange(User user) {
        return passwordHistoryRepository.findFirstByUserOrderByChangedAtDesc(user).map(PasswordHistory::getChangedAt);
    }

    /** Returns null when the password is strong enough, otherwise what is missing. */
    public static String passwordProblem(String pw) {
        if (pw == null || pw.length() < 8) {
            return "at least 8 characters";
        }
        if (!pw.matches(".*[A-Z].*")) {
            return "an uppercase letter";
        }
        if (!pw.matches(".*[a-z].*")) {
            return "a lowercase letter";
        }
        if (!pw.matches(".*\\d.*")) {
            return "a number";
        }
        if (!pw.matches(".*[^A-Za-z0-9].*")) {
            return "a symbol (for example @ # !)";
        }
        return null;
    }

    @Transactional
    public void changePassword(User current, String currentPassword, String newPassword, String confirm, HttpSession session) {
        User user = userRepository.findById(current.getId()).orElseThrow(() -> new BusinessException("User not found."));
        if (currentPassword == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            auditService.warn(user.getUsername(), "PASSWORD_CHANGE_FAILED", AuditService.ACCESS, "Wrong current password");
            throw new BusinessException("Your current password is not correct.");
        }
        if (newPassword == null || !newPassword.equals(confirm)) {
            throw new BusinessException("The new passwords do not match.");
        }
        String problem = passwordProblem(newPassword);
        if (problem != null) {
            throw new BusinessException("The new password needs " + problem + ".");
        }
        if (passwordEncoder.matches(newPassword, user.getPassword())) {
            throw new BusinessException("The new password must be different from your current password.");
        }
        boolean reused = passwordHistoryRepository.findTop3ByUserOrderByChangedAtDesc(user).stream()
                .anyMatch(h -> passwordEncoder.matches(newPassword, h.getPasswordHash()));
        if (reused) {
            auditService.warn(user.getUsername(), "PASSWORD_REUSE_BLOCKED", AuditService.ACCESS, "Tried to reuse a recent password");
            throw new BusinessException("You cannot reuse any of your last " + PASSWORD_HISTORY_SIZE + " passwords.");
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setSessionVersion(user.getSessionVersion() + 1);
        userRepository.save(user);
        savePasswordHistory(user);
        session.setAttribute(SessionKeys.SESSION_VERSION, user.getSessionVersion()); // keep this session signed in
        auditService.info(user.getUsername(), "PASSWORD_CHANGED", AuditService.ACCESS, "Password changed, other sessions signed out");
        notificationService.notify(user, "Security alert: password changed",
                "Your password was changed and all other sessions were signed out. If this was not you, contact Etiqa immediately.");
    }

    @Transactional
    public void signOutOtherSessions(User current, HttpSession session) {
        User user = userRepository.findById(current.getId()).orElseThrow(() -> new BusinessException("User not found."));
        user.setSessionVersion(user.getSessionVersion() + 1);
        userRepository.save(user);
        session.setAttribute(SessionKeys.SESSION_VERSION, user.getSessionVersion());
        auditService.info(user.getUsername(), "OTHER_SESSIONS_SIGNED_OUT", AuditService.ACCESS, "User signed out all other sessions");
        notificationService.notify(user, "Security alert: other sessions signed out",
                "All other sessions of your account were signed out.");
    }

    public long knownDeviceCount(User user) {
        return loginActivityRepository.findByUserAndResult(user, LoginResult.SUCCESS).stream()
                .map(a -> device(a.getUserAgent())).distinct().count();
    }
}
