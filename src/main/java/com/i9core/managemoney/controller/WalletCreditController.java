package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WalletTransaction;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.DuplicatePayoutException;
import com.i9core.managemoney.service.DuplicatePayoutService;
import com.i9core.managemoney.service.WalletCreditService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

@Controller
@RequestMapping("/officer/credit")
public class WalletCreditController {

    private final WalletCreditService walletCreditService;
    private final DuplicatePayoutService duplicatePayoutService;
    private final UserRepository userRepository;

    public WalletCreditController(WalletCreditService walletCreditService, DuplicatePayoutService duplicatePayoutService,
                                  UserRepository userRepository) {
        this.walletCreditService = walletCreditService;
        this.duplicatePayoutService = duplicatePayoutService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String form(Model model) {
        model.addAttribute("customers", userRepository.findByRole(Role.CUSTOMER));
        model.addAttribute("held", duplicatePayoutService.pending());
        model.addAttribute("verified", duplicatePayoutService.recentlyVerified());
        model.addAttribute("windowDays", DuplicatePayoutService.WINDOW_DAYS);
        return "officer/credit";
    }

    @PostMapping
    public String credit(@CurrentUser User officer, @RequestParam Long customerId, @RequestParam String payoutRef,
                         @RequestParam(required = false) BigDecimal amount, @RequestParam String description,
                         RedirectAttributes ra) {
        try {
            User customer = userRepository.findById(customerId)
                    .filter(u -> u.getRole() == Role.CUSTOMER)
                    .orElseThrow(() -> new BusinessException("Customer not found."));
            if (payoutRef == null || payoutRef.isBlank()) {
                throw new BusinessException("Payout reference is required.");
            }
            if (amount == null) {
                throw new BusinessException("Amount is required.");
            }
            BigDecimal value = amount.setScale(2, RoundingMode.HALF_UP);
            String ref = payoutRef.trim().toUpperCase();
            String desc = description == null || description.isBlank() ? "Manual eMoney credit" : description.trim();
            // MC004: same amount credited recently under another reference -> hold for verification
            Optional<WalletTransaction> match = walletCreditService.alreadyCredited(ref)
                    ? Optional.empty() : duplicatePayoutService.findPotentialDuplicate(customer, value, ref);
            if (match.isPresent()) {
                duplicatePayoutService.hold(customer, value, ref, desc, match.get(), officer);
                ra.addFlashAttribute("heldMsg", "Potential duplicate: RM " + value + " was already credited to "
                        + customer.getFullName() + " on " + match.get().getCreatedAt().toLocalDate() + " (" + match.get().getSourceRef()
                        + "). The credit is held until another officer verifies it.");
                return "redirect:/officer/credit";
            }
            walletCreditService.credit(customer, value, "MANUAL_CREDIT", desc, ref, officer.getUsername());
            ra.addFlashAttribute("success", "RM " + value + " credited to " + customer.getFullName() + ".");
        } catch (DuplicatePayoutException e) {
            ra.addFlashAttribute("duplicate", e.getMessage());
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/credit";
    }

    @PostMapping("/held/{id}/release")
    public String release(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String remarks,
                          RedirectAttributes ra) {
        try {
            duplicatePayoutService.release(id, officer, remarks);
            ra.addFlashAttribute("success", "Verified as not a duplicate. The credit was released to the wallet.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/credit";
    }

    @PostMapping("/held/{id}/block")
    public String block(@CurrentUser User officer, @PathVariable Long id, @RequestParam(required = false) String remarks,
                        RedirectAttributes ra) {
        try {
            duplicatePayoutService.block(id, officer, remarks);
            ra.addFlashAttribute("success", "Duplicate confirmed. Payout blocked and logged as CRITICAL.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/credit";
    }
}
