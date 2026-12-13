package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.AccountStatus;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.AuditService;
import com.i9core.managemoney.service.AuthService;
import com.i9core.managemoney.service.BusinessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
public class UserManagementController {

    private final AuthService authService;
    private final AuditService auditService;

    public UserManagementController(AuthService authService, AuditService auditService) {
        this.authService = authService;
        this.auditService = auditService;
    }

    @GetMapping("/users")
    public String users(Model model) {
        model.addAttribute("users", authService.allUsers());
        return "admin/users";
    }

    @GetMapping("/users/{id}")
    public String edit(@PathVariable Long id, Model model) {
        model.addAttribute("user", authService.get(id));
        model.addAttribute("roles", Role.values());
        model.addAttribute("statuses", AccountStatus.values());
        return "admin/user-edit";
    }

    @PostMapping("/users/{id}")
    public String update(@CurrentUser User admin, @PathVariable Long id, @RequestParam Role role,
                         @RequestParam AccountStatus status, RedirectAttributes ra) {
        try {
            authService.updateUser(id, role, status, admin.getUsername());
            ra.addFlashAttribute("success", "User updated.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/users/" + id;
    }

    @PostMapping("/users/{id}/unlock")
    public String unlock(@CurrentUser User admin, @PathVariable Long id, RedirectAttributes ra) {
        authService.unlock(id, admin.getUsername());
        ra.addFlashAttribute("success", "User unlocked.");
        return "redirect:/admin/users";
    }

    @PostMapping("/users/{id}/reset-password")
    public String resetPassword(@CurrentUser User admin, @PathVariable Long id, @RequestParam String newPassword,
                                RedirectAttributes ra) {
        try {
            authService.resetPassword(id, newPassword, admin.getUsername());
            ra.addFlashAttribute("success", "Password has been reset.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/admin/users/" + id;
    }

    @GetMapping("/security")
    public String security(Model model) {
        model.addAttribute("events", auditService.securityEvents());
        return "admin/security";
    }
}
