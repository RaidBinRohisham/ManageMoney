package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.Claim;
import com.i9core.managemoney.model.ClaimStatus;
import com.i9core.managemoney.model.ClaimType;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

@Controller
@RequestMapping("/claims")
public class ClaimController {

    private final ClaimService claimService;

    public ClaimController(ClaimService claimService) {
        this.claimService = claimService;
    }

    @GetMapping
    public String list(@CurrentUser User user,
                       @RequestParam(required = false, defaultValue = "ALL") String status,
                       @RequestParam(required = false, defaultValue = "") String search,
                       Model model) {
        List<Claim> claims = claimService.myClaims(user).stream()
                .filter(claim -> "ALL".equalsIgnoreCase(status)
                        || ("UNDER_REVIEW".equalsIgnoreCase(status)
                        && (claim.getStatus() == ClaimStatus.SUBMITTED || claim.getStatus() == ClaimStatus.FLAGGED))
                        || claim.getStatus().name().equalsIgnoreCase(status))
                .filter(claim -> matchesClaimSearch(claim, search))
                .toList();
        model.addAttribute("claims", claims);
        model.addAttribute("statusFilter", status.toUpperCase(Locale.ROOT));
        model.addAttribute("search", search);
        model.addAttribute("totalClaims", claimService.myClaims(user).size());
        model.addAttribute("pendingClaims", claimService.myClaims(user).stream()
                .filter(claim -> claim.getStatus() == ClaimStatus.SUBMITTED || claim.getStatus() == ClaimStatus.FLAGGED)
                .count());
        model.addAttribute("approvedClaims", claimService.myClaims(user).stream()
                .filter(claim -> claim.getStatus() == ClaimStatus.APPROVED)
                .count());
        model.addAttribute("rejectedClaims", claimService.myClaims(user).stream()
                .filter(claim -> claim.getStatus() == ClaimStatus.REJECTED)
                .count());
        return "claims/list";
    }

    @GetMapping("/new")
    public String form(Model model) {
        model.addAttribute("types", ClaimType.values());
        return "claims/form";
    }

    @PostMapping
    public String submit(@CurrentUser User user, @RequestParam String policyNo, @RequestParam(required = false) ClaimType claimType,
                         @RequestParam(required = false) BigDecimal amount, @RequestParam String description,
                         RedirectAttributes ra) {
        try {
            Claim claim = claimService.submit(user, policyNo, claimType, amount, description);
            ra.addFlashAttribute("success", "Claim " + claim.getClaimNo() + " submitted successfully.");
            return "redirect:/claims/" + claim.getId();
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            ra.addFlashAttribute("form_policyNo", policyNo);
            ra.addFlashAttribute("form_claimType", claimType);
            ra.addFlashAttribute("form_amount", amount);
            ra.addFlashAttribute("form_description", description);
            return "redirect:/claims/new";
        }
    }

    @GetMapping("/{id}")
    public String detail(@CurrentUser User user, @PathVariable Long id, Model model) {
        model.addAttribute("claim", claimService.getForCustomer(id, user));
        return "claims/detail";
    }

    private boolean matchesClaimSearch(Claim claim, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String needle = search.trim().toLowerCase(Locale.ROOT);
        return claim.getClaimNo().toLowerCase(Locale.ROOT).contains(needle)
                || claim.getPolicyNo().toLowerCase(Locale.ROOT).contains(needle)
                || claim.getClaimType().name().replace('_', ' ').toLowerCase(Locale.ROOT).contains(needle);
    }
}
