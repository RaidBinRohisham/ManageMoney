package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.Severity;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.FailureHandlingService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** M8 UC019 Finance Officer swimlane: review failed transaction, approve manual resolution. */
@Controller
@RequestMapping("/officer/escalations")
public class EscalationController {

    private final FailureHandlingService failureHandlingService;

    public EscalationController(FailureHandlingService failureHandlingService) {
        this.failureHandlingService = failureHandlingService;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "ACTIVE") String status, Model model) {
        model.addAttribute("cases", failureHandlingService.cases(status));
        model.addAttribute("status", status);
        return "monitoring/escalations";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        model.addAttribute("c", failureHandlingService.getCase(id));
        model.addAttribute("priorities", Severity.values());
        model.addAttribute("maxRetries", FailureHandlingService.MAX_RETRIES);
        return "monitoring/escalation-detail";
    }

    @PostMapping("/{id}/take")
    public String take(@CurrentUser User officer, @PathVariable Long id, RedirectAttributes ra) {
        try {
            failureHandlingService.take(id, officer);
            ra.addFlashAttribute("success", "You are now handling this case.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/escalations/" + id;
    }

    @PostMapping("/{id}/update")
    public String update(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String note,
                         @RequestParam(required = false) Severity priority, RedirectAttributes ra) {
        try {
            failureHandlingService.update(id, officer, note, priority);
            ra.addFlashAttribute("success", "Case updated.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/escalations/" + id;
    }

    @PostMapping("/{id}/resolve")
    public String resolve(@CurrentUser User officer, @PathVariable Long id, @RequestParam String action,
                          @RequestParam(required = false) String note, RedirectAttributes ra) {
        try {
            String msg = failureHandlingService.resolve(id, officer, action, note);
            ra.addFlashAttribute(msg.contains("failed") ? "error" : "success", msg);
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/escalations/" + id;
    }
}
