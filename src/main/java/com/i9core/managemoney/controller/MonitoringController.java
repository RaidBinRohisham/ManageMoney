package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.AuditService;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.FailureHandlingService;
import com.i9core.managemoney.service.NotificationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
public class MonitoringController {

    private final FailureHandlingService failureHandlingService;
    private final NotificationService notificationService;
    private final AuditService auditService;

    public MonitoringController(FailureHandlingService failureHandlingService, NotificationService notificationService,
                                AuditService auditService) {
        this.failureHandlingService = failureHandlingService;
        this.notificationService = notificationService;
        this.auditService = auditService;
    }

    @GetMapping("/officer/failures")
    public String failures(Model model) {
        model.addAttribute("failed", failureHandlingService.failed());
        model.addAttribute("reversed", failureHandlingService.reversed());
        model.addAttribute("maxRetries", FailureHandlingService.MAX_RETRIES);
        return "monitoring/failures";
    }

    @PostMapping("/officer/failures/{id}/retry")
    public String retry(@CurrentUser User officer, @PathVariable Long id, RedirectAttributes ra) {
        try {
            String msg = failureHandlingService.retry(id, officer);
            ra.addFlashAttribute(msg.startsWith("Retry successful") ? "success" : "error", msg);
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/failures";
    }

    @PostMapping("/officer/failures/{id}/reverse")
    public String reverse(@CurrentUser User officer, @PathVariable Long id, RedirectAttributes ra) {
        try {
            failureHandlingService.manualReverse(id, officer);
            ra.addFlashAttribute("success", "Payout reversed and refunded to customer wallet.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/failures";
    }

    @GetMapping("/notifications")
    public String notifications(@CurrentUser User user, Model model) {
        model.addAttribute("notifications", notificationService.forUser(user));
        return "monitoring/notifications";
    }

    @PostMapping("/notifications/{id}/read")
    public String read(@CurrentUser User user, @PathVariable Long id) {
        notificationService.markRead(user, id);
        return "redirect:/notifications";
    }

    @PostMapping("/notifications/read-all")
    public String readAll(@CurrentUser User user) {
        notificationService.markAllRead(user);
        return "redirect:/notifications";
    }

    @GetMapping("/officer/audit")
    public String audit(@RequestParam(required = false) String module, Model model) {
        model.addAttribute("logs", auditService.recent(module));
        model.addAttribute("module", module);
        model.addAttribute("modules", List.of(AuditService.AUTH, AuditService.ACCESS, AuditService.CLAIM,
                AuditService.WITHDRAWAL, AuditService.VERIFICATION, AuditService.WALLET, AuditService.RECON,
                AuditService.MONITORING));
        return "monitoring/audit";
    }
}
