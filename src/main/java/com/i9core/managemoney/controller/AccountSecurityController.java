package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.LoginResult;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.UserAccessService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** M7 personalization: each signed-in user manages their own password and sessions. */
@Controller
public class AccountSecurityController {

    private final UserAccessService userAccessService;

    public AccountSecurityController(UserAccessService userAccessService) {
        this.userAccessService = userAccessService;
    }

    @GetMapping("/security/settings")
    public String settings(@CurrentUser User me, Model model) {
        model.addAttribute("lastPasswordChange", userAccessService.lastPasswordChange(me).orElse(null));
        model.addAttribute("deviceCount", userAccessService.knownDeviceCount(me));
        model.addAttribute("failedCount", userAccessService.countLogins(me, LoginResult.PASSWORD_FAILED)
                + userAccessService.countLogins(me, LoginResult.MFA_FAILED));
        model.addAttribute("historySize", UserAccessService.PASSWORD_HISTORY_SIZE);
        return "security/settings";
    }

    @PostMapping("/security/password")
    public String changePassword(@CurrentUser User me, @RequestParam(required = false) String currentPassword,
                                 @RequestParam(required = false) String newPassword,
                                 @RequestParam(required = false) String confirmPassword,
                                 HttpSession session, RedirectAttributes ra) {
        try {
            userAccessService.changePassword(me, currentPassword, newPassword, confirmPassword, session);
            ra.addFlashAttribute("success", "Password changed. Any other sessions of your account were signed out.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/security/settings";
    }

    @PostMapping("/security/sign-out-others")
    public String signOutOthers(@CurrentUser User me, HttpSession session, RedirectAttributes ra) {
        userAccessService.signOutOtherSessions(me, session);
        ra.addFlashAttribute("success", "All other sessions were signed out. This browser stays signed in.");
        return "redirect:/security/settings";
    }
}
