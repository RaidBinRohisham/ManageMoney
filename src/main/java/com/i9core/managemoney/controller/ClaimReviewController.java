package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.ClaimService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/officer/claims")
public class ClaimReviewController {

    private final ClaimService claimService;

    public ClaimReviewController(ClaimService claimService) {
        this.claimService = claimService;
    }

    @GetMapping
    public String queue(@RequestParam(defaultValue = "pending") String view, Model model) {
        model.addAttribute("view", view);
        model.addAttribute("claims", "all".equals(view) ? claimService.all() : claimService.pendingReview());
        return "officer/claims";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        model.addAttribute("claim", claimService.get(id));
        return "officer/claim-detail";
    }

    @PostMapping("/{id}/approve")
    public String approve(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String remarks,
                          RedirectAttributes ra) {
        try {
            claimService.approve(id, officer, remarks);
            ra.addFlashAttribute("success", "Claim approved and eMoney wallet credited.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/claims/" + id;
    }

    @PostMapping("/{id}/reject")
    public String reject(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String remarks,
                         RedirectAttributes ra) {
        try {
            claimService.reject(id, officer, remarks);
            ra.addFlashAttribute("success", "Claim rejected and customer notified.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/claims/" + id;
    }
}
