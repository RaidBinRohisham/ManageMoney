package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.UserRepository;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.DuplicatePayoutException;
import com.i9core.managemoney.service.WalletCreditService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Controller
@RequestMapping("/officer/credit")
public class WalletCreditController {

    private final WalletCreditService walletCreditService;
    private final UserRepository userRepository;

    public WalletCreditController(WalletCreditService walletCreditService, UserRepository userRepository) {
        this.walletCreditService = walletCreditService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public String form(Model model) {
        model.addAttribute("customers", userRepository.findByRole(Role.CUSTOMER));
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
            walletCreditService.credit(customer, amount.setScale(2, RoundingMode.HALF_UP), "MANUAL_CREDIT",
                    description == null || description.isBlank() ? "Manual eMoney credit" : description.trim(),
                    payoutRef.trim().toUpperCase(), officer.getUsername());
            ra.addFlashAttribute("success", "RM " + amount + " credited to " + customer.getFullName() + ".");
        } catch (DuplicatePayoutException e) {
            ra.addFlashAttribute("duplicate", e.getMessage());
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/officer/credit";
    }
}
