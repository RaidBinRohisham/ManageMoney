package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.SessionKeys;
import com.i9core.managemoney.model.LoginResult;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.service.AuthService;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.NotificationService;
import com.i9core.managemoney.service.OtpService;
import com.i9core.managemoney.service.UserAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AuthController {

    private static final String MFA_PURPOSE = "login";

    private final AuthService authService;
    private final UserAccessService userAccessService;
    private final OtpService otpService;
    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public AuthController(AuthService authService, UserAccessService userAccessService, OtpService otpService,
                          NotificationService notificationService, UserRepository userRepository) {
        this.authService = authService;
        this.userAccessService = userAccessService;
        this.otpService = otpService;
        this.notificationService = notificationService;
        this.userRepository = userRepository;
    }

    @GetMapping("/")
    public String root(HttpSession session) {
        return Boolean.TRUE.equals(session.getAttribute(SessionKeys.MFA_OK)) ? "redirect:/dashboard" : "redirect:/login";
    }

    @GetMapping("/login")
    public String loginPage(HttpSession session) {
        if (Boolean.TRUE.equals(session.getAttribute(SessionKeys.MFA_OK))) {
            return "redirect:/dashboard";
        }
        return "auth/login";
    }

    @PostMapping("/login")
    public String login(@RequestParam String username, @RequestParam String password, HttpServletRequest request,
                        RedirectAttributes ra) {
        try {
            User user = authService.authenticate(username, password);
            HttpSession old = request.getSession(false);
            if (old != null) {
                old.invalidate();
            }
            HttpSession session = request.getSession(true);
            session.setAttribute(SessionKeys.USER_ID, user.getId());
            session.setAttribute(SessionKeys.MFA_OK, false);
            otpService.generate(session, MFA_PURPOSE);
            return "redirect:/mfa";
        } catch (BusinessException e) {
            userAccessService.recordLogin(username, LoginResult.PASSWORD_FAILED, request, e.getMessage());
            ra.addFlashAttribute("error", e.getMessage());
            ra.addFlashAttribute("username", username);
            return "redirect:/login";
        }
    }

    @GetMapping("/mfa")
    public String mfaPage(HttpSession session, Model model) {
        Long userId = (Long) session.getAttribute(SessionKeys.USER_ID);
        if (userId == null) {
            return "redirect:/login";
        }
        if (Boolean.TRUE.equals(session.getAttribute(SessionKeys.MFA_OK))) {
            return "redirect:/dashboard";
        }
        User user = userRepository.findById(userId).orElseThrow();
        model.addAttribute("pendingUser", user);
        model.addAttribute("simulatedOtp", otpService.current(session, MFA_PURPOSE));
        Integer fails = (Integer) session.getAttribute(SessionKeys.MFA_FAILS);
        model.addAttribute("mfaAttemptsLeft", UserAccessService.MAX_MFA_ATTEMPTS - (fails == null ? 0 : fails));
        return "auth/mfa";
    }

    @PostMapping("/mfa")
    public String verifyMfa(@RequestParam String otp, HttpSession session, HttpServletRequest request, RedirectAttributes ra) {
        Long userId = (Long) session.getAttribute(SessionKeys.USER_ID);
        if (userId == null) {
            return "redirect:/login";
        }
        User user = userRepository.findById(userId).orElseThrow();
        if (!otpService.verify(session, MFA_PURPOSE, otp)) {
            // UC018: increment MFA failure count
            userAccessService.recordMfaFailure(user.getUsername());
            userAccessService.recordLogin(user, LoginResult.MFA_FAILED, request, "Wrong or expired OTP");
            Integer fails = (Integer) session.getAttribute(SessionKeys.MFA_FAILS);
            int count = (fails == null ? 0 : fails) + 1;
            if (count >= UserAccessService.MAX_MFA_ATTEMPTS) {
                // Max attempts reached -> lock user account
                userAccessService.lockAfterMfaFailures(user.getId());
                userAccessService.recordLogin(user, LoginResult.LOCKED, request, "Locked after " + count + " wrong OTPs");
                session.invalidate();
                ra.addFlashAttribute("error", "Too many wrong OTP codes. Your account has been locked for your security. "
                        + "Please contact the administrator.");
                return "redirect:/login";
            }
            // Not yet at the limit -> generate and send a new MFA code
            session.setAttribute(SessionKeys.MFA_FAILS, count);
            otpService.generate(session, MFA_PURPOSE);
            ra.addFlashAttribute("error", "Invalid or expired OTP. A new code has been sent. Attempts left: "
                    + (UserAccessService.MAX_MFA_ATTEMPTS - count));
            return "redirect:/mfa";
        }
        session.setAttribute(SessionKeys.MFA_OK, true);
        session.setAttribute(SessionKeys.SESSION_VERSION, user.getSessionVersion());
        session.removeAttribute(SessionKeys.MFA_FAILS);
        userAccessService.recordMfaSuccess(user);
        userAccessService.alertIfNewDevice(user, request);
        userAccessService.recordLogin(user, LoginResult.SUCCESS, request, null);
        return "redirect:/dashboard";
    }

    @PostMapping("/mfa/resend")
    public String resendOtp(HttpSession session, RedirectAttributes ra) {
        if (session.getAttribute(SessionKeys.USER_ID) == null) {
            return "redirect:/login";
        }
        otpService.generate(session, MFA_PURPOSE);
        ra.addFlashAttribute("success", "A new OTP has been sent.");
        return "redirect:/mfa";
    }

    @GetMapping("/register")
    public String registerPage() {
        return "auth/register";
    }

    @PostMapping("/register")
    public String register(@RequestParam String username, @RequestParam String password, @RequestParam String confirmPassword,
                           @RequestParam String fullName, @RequestParam(required = false) String email,
                           @RequestParam(required = false) String phone, RedirectAttributes ra) {
        try {
            userAccessService.register(username, password, confirmPassword, fullName, email, phone);
            ra.addFlashAttribute("success", "Registration successful. Please log in.");
            return "redirect:/login";
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            ra.addFlashAttribute("form_username", username);
            ra.addFlashAttribute("form_fullName", fullName);
            ra.addFlashAttribute("form_email", email);
            ra.addFlashAttribute("form_phone", phone);
            return "redirect:/register";
        }
    }

    @GetMapping("/logout")
    public String logout(HttpSession session, RedirectAttributes ra) {
        session.invalidate();
        ra.addFlashAttribute("success", "You have been logged out.");
        return "redirect:/login";
    }

    @GetMapping("/access-denied")
    public String accessDenied() {
        return "auth/access-denied";
    }
}
