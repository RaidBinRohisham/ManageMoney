package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.Claim;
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

import java.util.List;
import java.util.Locale;

@Controller
@RequestMapping("/officer/claims")
public class ClaimReviewController {

    private final ClaimService claimService;

    public ClaimReviewController(ClaimService claimService) {
        this.claimService = claimService;
    }

    @GetMapping
    public String queue(@RequestParam(defaultValue = "pending") String view,
                        @RequestParam(required = false, defaultValue = "") String search,
                        @RequestParam(required = false, defaultValue = "ALL") String risk,
                        Model model) {
        List<com.i9core.managemoney.model.Claim> source =
                "all".equals(view) ? claimService.all() : claimService.pendingReview();
        List<com.i9core.managemoney.model.Claim> claims = source.stream()
                .filter(claim -> matchesQueueSearch(claim, search))
                .filter(claim -> matchesRisk(claim.getFraudScore(), risk))
                .toList();
        model.addAttribute("view", view);
        model.addAttribute("claims", claims);
        model.addAttribute("search", search);
        model.addAttribute("riskFilter", risk.toUpperCase(Locale.ROOT));
        model.addAttribute("pendingCount", claimService.pendingReview().size());
        model.addAttribute("flaggedCount", claimService.pendingReview().stream()
                .filter(claim -> claim.getStatus() == com.i9core.managemoney.model.ClaimStatus.FLAGGED).count());
        model.addAttribute("submittedCount", claimService.pendingReview().stream()
                .filter(claim -> claim.getStatus() == com.i9core.managemoney.model.ClaimStatus.SUBMITTED).count());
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

    private boolean matchesQueueSearch(Claim claim, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ROOT);
        return claim.getClaimNo().toLowerCase(Locale.ROOT).contains(needle)
                || claim.getPolicyNo().toLowerCase(Locale.ROOT).contains(needle)
                || claim.getCustomer().getFullName().toLowerCase(Locale.ROOT).contains(needle)
                || claim.getCustomer().getUsername().toLowerCase(Locale.ROOT).contains(needle);
    }

    private boolean matchesRisk(int score, String risk) {
        return "ALL".equalsIgnoreCase(risk)
                || ("LOW".equalsIgnoreCase(risk) && score < 20)
                || ("MEDIUM".equalsIgnoreCase(risk) && score >= 20 && score < 50)
                || ("HIGH".equalsIgnoreCase(risk) && score >= 50);
    }
}
