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

import java.util.Locale;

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
    public String users(@RequestParam(required = false, defaultValue = "") String search,
                        @RequestParam(required = false, defaultValue = "ALL") String role,
                        @RequestParam(required = false, defaultValue = "ALL") String status,
                        Model model) {
        java.util.List<User> users = authService.allUsers().stream()
                .filter(user -> "ALL".equalsIgnoreCase(role) || user.getRole().name().equalsIgnoreCase(role))
                .filter(user -> "ALL".equalsIgnoreCase(status) || user.getStatus().name().equalsIgnoreCase(status))
                .filter(user -> matchesUserSearch(user, search))
                .toList();
        model.addAttribute("users", users);
        model.addAttribute("search", search);
        model.addAttribute("roleFilter", role.toUpperCase(Locale.ROOT));
        model.addAttribute("statusFilter", status.toUpperCase(Locale.ROOT));
        model.addAttribute("roles", Role.values());
        model.addAttribute("statuses", AccountStatus.values());
        model.addAttribute("totalUsers", authService.allUsers().size());
        model.addAttribute("lockedUsers", authService.allUsers().stream()
                .filter(user -> user.getStatus() == AccountStatus.LOCKED).count());
        model.addAttribute("disabledUsers", authService.allUsers().stream()
                .filter(user -> user.getStatus() == AccountStatus.DISABLED).count());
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
    public String security(@RequestParam(required = false, defaultValue = "") String search,
                           @RequestParam(required = false, defaultValue = "ALL") String severity,
                           Model model) {
        java.util.List<com.i9core.managemoney.model.AuditLog> events = auditService.securityEvents().stream()
                .filter(event -> "ALL".equalsIgnoreCase(severity) || event.getSeverity().name().equalsIgnoreCase(severity))
                .filter(event -> matchesSecuritySearch(event, search))
                .toList();
        model.addAttribute("events", events);
        model.addAttribute("search", search);
        model.addAttribute("severityFilter", severity.toUpperCase(Locale.ROOT));
        model.addAttribute("warningCount", auditService.securityEvents().stream()
                .filter(event -> event.getSeverity() == com.i9core.managemoney.model.Severity.WARNING).count());
        model.addAttribute("criticalCount", auditService.securityEvents().stream()
                .filter(event -> event.getSeverity() == com.i9core.managemoney.model.Severity.CRITICAL).count());
        return "admin/security";
    }

    private boolean matchesUserSearch(User user, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ROOT);
        return user.getUsername().toLowerCase(Locale.ROOT).contains(needle)
                || (user.getFullName() != null && user.getFullName().toLowerCase(Locale.ROOT).contains(needle));
    }

    private boolean matchesSecuritySearch(com.i9core.managemoney.model.AuditLog event, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ROOT);
        return event.getActor().toLowerCase(Locale.ROOT).contains(needle)
                || event.getAction().toLowerCase(Locale.ROOT).contains(needle)
                || (event.getDetails() != null && event.getDetails().toLowerCase(Locale.ROOT).contains(needle))
                || event.getModule().toLowerCase(Locale.ROOT).contains(needle);
    }
}
