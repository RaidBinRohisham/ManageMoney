package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.BankAccountService;
import com.i9core.managemoney.service.BusinessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/bank-accounts")
public class BankAccountController {

    private final BankAccountService bankAccountService;

    public BankAccountController(BankAccountService bankAccountService) {
        this.bankAccountService = bankAccountService;
    }

    @GetMapping
    public String list(@CurrentUser User user, Model model) {
        model.addAttribute("accounts", bankAccountService.list(user));
        model.addAttribute("banks", BankAccountService.BANKS);
        return "withdrawal/bank-accounts";
    }

    @PostMapping
    public String add(@CurrentUser User user, @RequestParam String bankName, @RequestParam String accountNo,
                      @RequestParam String holderName, RedirectAttributes ra) {
        try {
            bankAccountService.add(user, bankName, accountNo, holderName);
            ra.addFlashAttribute("success", "Bank account added.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/bank-accounts";
    }

    @PostMapping("/{id}/primary")
    public String primary(@CurrentUser User user, @PathVariable Long id, RedirectAttributes ra) {
        try {
            bankAccountService.setPrimary(user, id);
            ra.addFlashAttribute("success", "Primary account updated.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/bank-accounts";
    }

    @PostMapping("/{id}/delete")
    public String delete(@CurrentUser User user, @PathVariable Long id, RedirectAttributes ra) {
        try {
            bankAccountService.remove(user, id);
            ra.addFlashAttribute("success", "Bank account removed.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/bank-accounts";
    }
}
