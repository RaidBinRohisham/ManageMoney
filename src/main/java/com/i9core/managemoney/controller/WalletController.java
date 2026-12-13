package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.WalletService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.LocalDate;
import java.util.List;

@Controller
@RequestMapping("/wallet")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping
    public String wallet(@CurrentUser User user, Model model) {
        model.addAttribute("wallet", walletService.getWallet(user));
        model.addAttribute("totalIn", walletService.totalCredited(user));
        model.addAttribute("totalOut", walletService.totalDebited(user));
        model.addAttribute("recent", walletService.recent(user, 5));
        return "wallet/balance";
    }

    @GetMapping("/transactions")
    public String history(@CurrentUser User user, @RequestParam(required = false) String type,
                          @RequestParam(required = false) String category,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                          Model model) {
        model.addAttribute("transactions", walletService.history(user, type, category, from, to));
        model.addAttribute("type", type);
        model.addAttribute("category", category);
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("categories", List.of("CLAIM_PAYOUT", "WITHDRAWAL", "REFUND", "MANUAL_CREDIT"));
        return "wallet/transactions";
    }

    @GetMapping("/transactions/{id}")
    public String detail(@CurrentUser User user, @PathVariable Long id, Model model) {
        model.addAttribute("t", walletService.detail(user, id));
        return "wallet/transaction-detail";
    }
}
