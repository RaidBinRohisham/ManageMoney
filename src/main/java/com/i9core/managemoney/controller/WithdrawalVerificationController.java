package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.BankGatewaySimulator;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.WithdrawalVerificationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/officer/withdrawals")
public class WithdrawalVerificationController {

    private final WithdrawalVerificationService verificationService;

    public WithdrawalVerificationController(WithdrawalVerificationService verificationService) {
        this.verificationService = verificationService;
    }

    @GetMapping
    public String queue(@RequestParam(defaultValue = "queue") String view, Model model) {
        model.addAttribute("view", view);
        model.addAttribute("withdrawals", "all".equals(view) ? verificationService.all() : verificationService.queue());
        return "officer/withdrawals";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        model.addAttribute("w", verificationService.get(id));
        return "officer/withdrawal-detail";
    }

    @PostMapping("/{id}/approve")
    public String approve(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String remarks,
                          RedirectAttributes ra) {
        try {
            verificationService.approve(id, officer, remarks);
            ra.addFlashAttribute("success", "Withdrawal approved. You can now process the payout to the bank.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/withdrawals/" + id;
    }

    @PostMapping("/{id}/reject")
    public String reject(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String remarks,
                         RedirectAttributes ra) {
        try {
            verificationService.reject(id, officer, remarks);
            ra.addFlashAttribute("success", "Withdrawal rejected and amount refunded to the customer wallet.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/withdrawals/" + id;
    }

    @PostMapping("/{id}/process")
    public String process(@CurrentUser User officer, @PathVariable Long id, RedirectAttributes ra) {
        try {
            BankGatewaySimulator.Result result = verificationService.processPayout(id, officer);
            if (result.success()) {
                ra.addFlashAttribute("success", "Payout sent. Bank response: " + result.message());
            } else {
                ra.addFlashAttribute("error", "Payout failed: " + result.message() + ". It has been moved to Failure Handling.");
            }
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/withdrawals/" + id;
    }
}
