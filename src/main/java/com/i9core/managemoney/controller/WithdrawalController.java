package com.i9core.managemoney.controller;

import com.i9core.managemoney.config.CurrentUser;
import com.i9core.managemoney.model.BankAccount;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.model.WithdrawalRequest;
import com.i9core.managemoney.service.BankAccountService;
import com.i9core.managemoney.service.BusinessException;
import com.i9core.managemoney.service.OtpService;
import com.i9core.managemoney.service.WalletService;
import com.i9core.managemoney.service.WithdrawalService;
import jakarta.servlet.http.HttpSession;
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

@Controller
@RequestMapping("/withdrawals")
public class WithdrawalController {

    private static final String OTP_PURPOSE = "withdrawal";
    private static final String PENDING_ACCOUNT = "WDR_ACCOUNT";
    private static final String PENDING_AMOUNT = "WDR_AMOUNT";
    private static final String OTP_ATTEMPTS = "WDR_OTP_ATTEMPTS";

    private final WithdrawalService withdrawalService;
    private final BankAccountService bankAccountService;
    private final WalletService walletService;
    private final OtpService otpService;

    public WithdrawalController(WithdrawalService withdrawalService, BankAccountService bankAccountService,
                                WalletService walletService, OtpService otpService) {
        this.withdrawalService = withdrawalService;
        this.bankAccountService = bankAccountService;
        this.walletService = walletService;
        this.otpService = otpService;
    }

    @GetMapping
    public String list(@CurrentUser User user, Model model) {
        model.addAttribute("withdrawals", withdrawalService.myWithdrawals(user));
        return "withdrawal/list";
    }

    @GetMapping("/new")
    public String form(@CurrentUser User user, Model model) {
        List<BankAccount> accounts = bankAccountService.list(user);
        model.addAttribute("accounts", accounts);
        model.addAttribute("wallet", walletService.getWallet(user));
        model.addAttribute("dailyLimit", withdrawalService.getDailyLimit());
        model.addAttribute("remaining", withdrawalService.remainingToday(user));
        model.addAttribute("minAmount", withdrawalService.getMinAmount());
        return "withdrawal/form";
    }

    @PostMapping("/request")
    public String request(@CurrentUser User user, @RequestParam(required = false) Long bankAccountId,
                          @RequestParam(required = false) BigDecimal amount, HttpSession session, RedirectAttributes ra) {
        try {
            BigDecimal value = withdrawalService.validate(user, bankAccountId, amount);
            session.setAttribute(PENDING_ACCOUNT, bankAccountId);
            session.setAttribute(PENDING_AMOUNT, value);
            session.setAttribute(OTP_ATTEMPTS, 0);
            otpService.generate(session, OTP_PURPOSE);
            return "redirect:/withdrawals/confirm";
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/withdrawals/new";
        }
    }

    @GetMapping("/confirm")
    public String confirmPage(@CurrentUser User user, HttpSession session, Model model) {
        Long accountId = (Long) session.getAttribute(PENDING_ACCOUNT);
        BigDecimal amount = (BigDecimal) session.getAttribute(PENDING_AMOUNT);
        if (accountId == null || amount == null) {
            return "redirect:/withdrawals/new";
        }
        model.addAttribute("account", bankAccountService.getOwned(user, accountId));
        model.addAttribute("amount", amount);
        model.addAttribute("simulatedOtp", otpService.current(session, OTP_PURPOSE));
        return "withdrawal/confirm";
    }

    @PostMapping("/confirm")
    public String confirm(@CurrentUser User user, @RequestParam String otp, HttpSession session, RedirectAttributes ra) {
        Long accountId = (Long) session.getAttribute(PENDING_ACCOUNT);
        BigDecimal amount = (BigDecimal) session.getAttribute(PENDING_AMOUNT);
        if (accountId == null || amount == null) {
            return "redirect:/withdrawals/new";
        }
        if (!otpService.verify(session, OTP_PURPOSE, otp)) {
            int attempts = (Integer) session.getAttribute(OTP_ATTEMPTS) + 1;
            session.setAttribute(OTP_ATTEMPTS, attempts);
            withdrawalService.recordOtpFailure(user, attempts);
            if (attempts >= 3) {
                clear(session);
                ra.addFlashAttribute("error", "Withdrawal cancelled after 3 wrong OTP attempts.");
                return "redirect:/withdrawals";
            }
            ra.addFlashAttribute("error", "Wrong OTP. Attempts left: " + (3 - attempts));
            return "redirect:/withdrawals/confirm";
        }
        try {
            WithdrawalRequest w = withdrawalService.submit(user, accountId, amount);
            clear(session);
            ra.addFlashAttribute("success", "Withdrawal " + w.getRefNo() + " submitted. Track its status below.");
            return "redirect:/withdrawals/" + w.getId();
        } catch (BusinessException e) {
            clear(session);
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/withdrawals/new";
        }
    }

    @PostMapping("/cancel")
    public String cancel(HttpSession session) {
        clear(session);
        return "redirect:/withdrawals";
    }

    @GetMapping("/{id}")
    public String detail(@CurrentUser User user, @PathVariable Long id, Model model) {
        model.addAttribute("w", withdrawalService.getForUser(user, id));
        return "withdrawal/detail";
    }

    private void clear(HttpSession session) {
        session.removeAttribute(PENDING_ACCOUNT);
        session.removeAttribute(PENDING_AMOUNT);
        session.removeAttribute(OTP_ATTEMPTS);
    }
}
