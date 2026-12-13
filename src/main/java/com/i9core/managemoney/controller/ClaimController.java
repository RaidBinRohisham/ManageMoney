package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.Claim;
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

@Controller
@RequestMapping("/claims")
public class ClaimController {

    private final ClaimService claimService;

    public ClaimController(ClaimService claimService) {
        this.claimService = claimService;
    }

    @GetMapping
    public String list(@CurrentUser User user, Model model) {
        model.addAttribute("claims", claimService.myClaims(user));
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
}
