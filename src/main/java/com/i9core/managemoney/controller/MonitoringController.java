package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.config.MonitoringScheduler;
import com.i9core.managemoney.model.User;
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

/** M8: UC019 failed payouts and UC020 notifications (inbox and preferences). */
@Controller
public class MonitoringController {

    private final FailureHandlingService failureHandlingService;
    private final NotificationService notificationService;
    private final MonitoringScheduler scheduler;

    public MonitoringController(FailureHandlingService failureHandlingService, NotificationService notificationService,
                                MonitoringScheduler scheduler) {
        this.failureHandlingService = failureHandlingService;
        this.notificationService = notificationService;
        this.scheduler = scheduler;
    }

    // ---------------------------------------------------------------- UC019

    @GetMapping("/officer/failures")
    public String failures(Model model) {
        model.addAttribute("failed", failureHandlingService.failed());
        model.addAttribute("reversed", failureHandlingService.reversed());
        model.addAttribute("escalatedIds", failureHandlingService.escalatedIds());
        model.addAttribute("activeCases", failureHandlingService.activeCaseCount());
        model.addAttribute("maxRetries", FailureHandlingService.MAX_RETRIES);
        return "monitoring/failures";
    }

    @PostMapping("/officer/failures/{id}/retry")
    public String retry(@CurrentUser User officer, @PathVariable Long id, RedirectAttributes ra) {
        try {
            String msg = failureHandlingService.retry(id, officer.getUsername());
            ra.addFlashAttribute(msg.startsWith("Retry successful") ? "success" : "error", msg);
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/failures";
    }

    @PostMapping("/officer/failures/{id}/escalate")
    public String escalate(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String reason,
                           RedirectAttributes ra) {
        try {
            var c = failureHandlingService.escalateNow(id, officer, reason);
            ra.addFlashAttribute("success", "Escalation case " + c.getCaseNo() + " opened.");
            return "redirect:/officer/escalations/" + c.getId();
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/officer/failures";
        }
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

    /** Runs the scheduler once now, so the demo does not have to wait for the timer. */
    @PostMapping("/officer/failures/run-scheduler")
    public String runScheduler(RedirectAttributes ra) {
        MonitoringScheduler.Result r = scheduler.runNow();
        ra.addFlashAttribute("success", "Scheduler run finished: " + r.payoutsRetried() + " payout(s), "
                + r.topUpsRetried() + " wallet top-up(s) and " + r.deliveriesRetried() + " notification delivery(ies) retried.");
        return "redirect:/officer/failures";
    }

    // ---------------------------------------------------------------- UC020 inbox

    @GetMapping("/notifications")
    public String notifications(@CurrentUser User user, Model model) {
        model.addAttribute("notifications", notificationService.forUser(user));
        model.addAttribute("pref", notificationService.preferencesFor(user));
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

    @PostMapping("/notifications/{id}/delete")
    public String delete(@CurrentUser User user, @PathVariable Long id, RedirectAttributes ra) {
        try {
            notificationService.delete(user, id);
            ra.addFlashAttribute("success", "Notification deleted.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/notifications";
    }

    @PostMapping("/notifications/delete-read")
    public String deleteRead(@CurrentUser User user, RedirectAttributes ra) {
        int n = notificationService.deleteRead(user);
        ra.addFlashAttribute("success", n + " read notification(s) deleted.");
        return "redirect:/notifications";
    }

    // ---------------------------------------------------------------- UC020 preferences (personalization)

    @GetMapping("/notifications/preferences")
    public String preferences(@CurrentUser User user, Model model) {
        model.addAttribute("pref", notificationService.preferencesFor(user));
        model.addAttribute("saved", notificationService.hasSavedPreferences(user));
        return "monitoring/preferences";
    }

    @PostMapping("/notifications/preferences")
    public String savePreferences(@CurrentUser User user,
                                  @RequestParam(defaultValue = "false") boolean emailEnabled,
                                  @RequestParam(defaultValue = "false") boolean smsEnabled,
                                  @RequestParam(defaultValue = "false") boolean claimAlerts,
                                  @RequestParam(defaultValue = "false") boolean walletAlerts,
                                  @RequestParam(defaultValue = "false") boolean withdrawalAlerts,
                                  RedirectAttributes ra) {
        try {
            notificationService.savePreferences(user, emailEnabled, smsEnabled, claimAlerts, walletAlerts, withdrawalAlerts);
            ra.addFlashAttribute("success", "Notification preferences saved.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/notifications/preferences";
    }

    @PostMapping("/notifications/preferences/reset")
    public String resetPreferences(@CurrentUser User user, RedirectAttributes ra) {
        notificationService.resetPreferences(user);
        ra.addFlashAttribute("success", "Preferences reset to the default (in-app and e-mail, all alerts).");
        return "redirect:/notifications/preferences";
    }
}
