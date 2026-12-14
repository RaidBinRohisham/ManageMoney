package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.LoginActivity;
import com.i9core.managemoney.model.LoginResult;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.UserAccessService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/** M7: each user sees their own sign-in history (personalization, session-based). */
@Controller
public class SecurityActivityController {

    private final UserAccessService userAccessService;

    public SecurityActivityController(UserAccessService userAccessService) {
        this.userAccessService = userAccessService;
    }

    @GetMapping("/security/activity")
    public String activity(@CurrentUser User me, Model model) {
        List<LoginActivity> history = userAccessService.loginHistory(me);
        model.addAttribute("history", history);
        model.addAttribute("successCount", userAccessService.countLogins(me, LoginResult.SUCCESS));
        model.addAttribute("failedCount", userAccessService.countLogins(me, LoginResult.PASSWORD_FAILED)
                + userAccessService.countLogins(me, LoginResult.MFA_FAILED));
        model.addAttribute("forcedCount", userAccessService.countLogins(me, LoginResult.FORCED_LOGOUT));
        model.addAttribute("lastSuccess", history.stream().filter(a -> a.getResult() == LoginResult.SUCCESS)
                .skip(1).findFirst().orElse(null));
        return "security/activity";
    }
}
