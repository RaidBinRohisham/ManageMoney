package com.i9core.managemoney.config;

import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.LoginResult;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.service.UserAccessService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    private static final List<String> CUSTOMER_PATHS = List.of("/wallet", "/claims", "/bank-accounts", "/withdrawals", "/topup");

    private final UserRepository userRepository;
    private final UserAccessService userAccessService;

    public AuthInterceptor(UserRepository userRepository, UserAccessService userAccessService) {
        this.userRepository = userRepository;
        this.userAccessService = userAccessService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        HttpSession session = request.getSession(false);
        Long userId = session == null ? null : (Long) session.getAttribute(SessionKeys.USER_ID);
        boolean mfaOk = session != null && Boolean.TRUE.equals(session.getAttribute(SessionKeys.MFA_OK));

        if (userId == null) {
            userAccessService.recordBypassAttempt("anonymous", path, "Access without login");
            response.sendRedirect(request.getContextPath() + "/login?required");
            return false;
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null || user.getStatus() != AccountStatus.ACTIVE) {
            session.invalidate();
            response.sendRedirect(request.getContextPath() + "/login?locked");
            return false;
        }
        if (mfaOk && !sameSessionVersion(session, user)) {
            // M7: the user changed the password or chose "sign out other sessions" somewhere else
            session.invalidate();
            response.sendRedirect(request.getContextPath() + "/login?signedout");
            return false;
        }
        if (!mfaOk) {
            userAccessService.recordBypassAttempt(user.getUsername(), path, "Tried to skip MFA");
            if (protectionTriggered(session, user, path, request, response)) {
                return false;
            }
            response.sendRedirect(request.getContextPath() + "/mfa");
            return false;
        }
        if (!allowed(user.getRole(), path)) {
            userAccessService.recordBypassAttempt(user.getUsername(), path, "Role " + user.getRole() + " not permitted");
            if (protectionTriggered(session, user, path, request, response)) {
                return false;
            }
            response.sendRedirect(request.getContextPath() + "/access-denied");
            return false;
        }
        request.setAttribute(SessionKeys.CURRENT_USER, user);
        return true;
    }

    /**
     * MC003 "Apply account protection measures": after {@link UserAccessService#MAX_BYPASS_ATTEMPTS}
     * blocked attempts in one session the session is ended and administrators are alerted.
     */
    private boolean protectionTriggered(HttpSession session, User user, String path, HttpServletRequest request,
                                        HttpServletResponse response) throws java.io.IOException {
        Integer previous = (Integer) session.getAttribute(SessionKeys.BYPASS_COUNT);
        int count = (previous == null ? 0 : previous) + 1;
        if (count < UserAccessService.MAX_BYPASS_ATTEMPTS) {
            session.setAttribute(SessionKeys.BYPASS_COUNT, count);
            return false;
        }
        userAccessService.applyProtection(user, path);
        userAccessService.recordLogin(user, LoginResult.FORCED_LOGOUT, request,
                "Signed out after " + count + " blocked access attempts");
        session.invalidate();
        response.sendRedirect(request.getContextPath() + "/login?protected");
        return true;
    }

    private static boolean sameSessionVersion(HttpSession session, User user) {
        Object version = session.getAttribute(SessionKeys.SESSION_VERSION);
        return version instanceof Integer v && v == user.getSessionVersion();
    }

    private boolean allowed(Role role, String path) {
        if (path.startsWith("/admin")) {
            return role == Role.ADMIN;
        }
        if (path.startsWith("/officer")) {
            return role == Role.OFFICER || role == Role.ADMIN;
        }
        for (String p : CUSTOMER_PATHS) {
            if (path.equals(p) || path.startsWith(p + "/")) {
                return role == Role.CUSTOMER;
            }
        }
        return true;
    }
}
